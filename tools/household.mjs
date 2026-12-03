#!/usr/bin/env node
// A test household for the "Household" screen check (see .github/workflows/household.yml): starts Plenty Connect
// from a checkout of plentysoftware/plenty-connect, sets it up the way a family would have it, and writes the join link
// the emulator's app joins with. Nothing here is real data.
//
//   node household.mjs <plenty-connect checkout> <out dir>
//
// Writes <out>/join.txt (a plentyconnect://join link for Declan, the admin) and leaves the server running on port
// 8787 (the emulator reaches it at 10.0.2.2). Also serves a small .ics on port 8788 for the household's
// calendar link.
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { generateKeyPairSync, sign, randomBytes } from 'node:crypto';
import { mkdtempSync, mkdirSync, writeFileSync, openSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const [connectArg, OUT] = process.argv.slice(2);
const CONNECT = connectArg && resolve(connectArg);
if (!CONNECT || !OUT) {
  console.error('usage: household.mjs <plenty-connect checkout> <out dir>');
  process.exit(2);
}
mkdirSync(OUT, { recursive: true });
const BASE = 'http://127.0.0.1:8787';
const SETUP = 'TEST-HOUS-EHLD';
const PASS = 'bin night kettle reef';
const { signingString } = await import(pathToFileURL(join(CONNECT, 'src', 'auth.mjs')).href);

// ---- a calendar the household's link points at (school terms, say)
const day = (n) => new Date(Date.UTC(2026, 11, 1 + n)).toISOString().slice(0, 10).replace(/-/g, '');
const ics = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Plenty//Household test//EN',
  ...[['Term 4 ends', 15], ['School holidays start', 16], ['Term 1 starts', 40]].flatMap(([t, n], i) =>
    ['BEGIN:VEVENT', `UID:school-${i}@test`, `DTSTART;VALUE=DATE:${day(n)}`, `DTEND;VALUE=DATE:${day(n + 1)}`, `SUMMARY:${t}`, 'END:VEVENT']),
  'END:VCALENDAR'].join('\r\n') + '\r\n';
createServer((req, res) => {
  res.writeHead(200, { 'Content-Type': 'text/calendar' });
  res.end(ics);
}).listen(8788, '0.0.0.0');

// ---- the server
const data = mkdtempSync(join(tmpdir(), 'household-'));
const server = spawn(process.execPath, ['--disable-warning=ExperimentalWarning', join(CONNECT, 'src', 'server.mjs')], {
  env: { ...process.env, PORT: '8787', DATA_DIR: data, PLENTY_SETUP_CODE: SETUP, TZ: 'Australia/Brisbane' },
  // its own log file, so this script's output closes when it's done (the server keeps running)
  stdio: ['ignore', openSync(join(OUT, 'server.log'), 'a'), openSync(join(OUT, 'server.log'), 'a')],
  detached: true,
});
server.unref();
for (let i = 0; i < 60; i++) {
  try {
    if ((await fetch(`${BASE}/api/v1/health`)).ok) break;
  } catch {
    /* not up yet */
  }
  await new Promise((r) => setTimeout(r, 500));
}

let cookie = '';
async function req(method, path, body, headers = {}) {
  const r = await fetch(BASE + path, { method, headers: { Origin: BASE, ...(cookie ? { Cookie: cookie } : {}), ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers }, body: body ? JSON.stringify(body) : undefined });
  const set = r.headers.get('set-cookie');
  if (set) cookie = set.split(';')[0];
  const out = await r.json().catch(() => null);
  if (!r.ok) throw new Error(`${method} ${path}: ${r.status} ${JSON.stringify(out)}`);
  return out;
}

/** Another phone in the house (signed requests, as the apps make them). */
async function phone(name, person) {
  const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const inv = await req('POST', '/api/v1/web/invite', person ? { person } : {});
  const j = await req('POST', '/api/v1/join', { code: inv.code, name, device: { pub: publicKey.export({ type: 'spki', format: 'der' }).toString('base64url'), name: `${name}'s phone`, app: 'talk', version: '0.7.1' } });
  const call = async (method, path, body) => {
    const bytes = body ? Buffer.from(JSON.stringify(body)) : Buffer.alloc(0);
    const t = String(Date.now());
    const n = randomBytes(18).toString('base64url');
    const s = sign('sha256', Buffer.from(signingString(method, path, t, n, bytes)), privateKey).toString('base64url');
    const r = await fetch(BASE + path, { method, headers: { Authorization: `PlentyConnect1 d=${j.deviceId}, t=${t}, n=${n}, s=${s}`, 'Content-Type': 'application/json' }, body: bytes.length ? bytes : undefined });
    return r.json();
  };
  return { person: j.person.id, device: j.deviceId, sync: (changes) => call('POST', '/api/v1/sync', { changes }) };
}

const now = Date.now();
const hour = 3600_000;
const setup = await req('POST', '/api/v1/setup', { setupCode: SETUP, houseName: 'The Testers', yourName: 'Declan', passphrase: PASS });
const declan = setup.person.id;
await req('PUT', '/api/v1/web/addresses', { home: 'http://10.0.2.2:8787' });

// the household's own things, made on the web page
const family = await req('POST', '/api/v1/web/items/calendars', { name: 'Family', color: '#3A8F5C', share: 'household' });
await req('POST', '/api/v1/web/items/todo', { name: 'Groceries', share: 'household' });
await req('POST', '/api/v1/web/items/notes', { title: 'Wi-Fi and alarm codes', text: '# Wi-Fi\n\nTesters-Home / correct-horse\n', share: 'household:view' });
await req('POST', '/api/v1/web/items/contacts', { name: 'Aunty May', phones: ['0400 111 222'], emails: ['may@example.com'] });
await req('POST', '/api/v1/web/links', { name: 'School terms', url: 'http://127.0.0.1:8788/school.ics', refresh: 'daily' });

// Sam, with a phone, sharing some things and keeping others to himself
const sam = await phone('Sam');
const samShare = `people:${declan}=edit`;
await sam.sync([
  { c: 'calendars', id: 'sam.cal1', base: 0, share: samShare, data: { name: "Sam's footy", color: '#F2B53A', kind: 'own' } },
  { c: 'events', id: 'sam.ev1', base: 0, data: { calendar: 'sam.cal1', title: 'Training', start: now + 26 * hour, end: now + 28 * hour, allDay: false } },
  { c: 'events', id: 'fam.ev1', base: 0, data: { calendar: family.id, title: 'Dinner at Nan\'s', start: now + 50 * hour, end: now + 53 * hour, allDay: false } },
  { c: 'notes', id: 'sam.n1', base: 0, share: samShare, data: { title: 'Holiday ideas', path: 'Holiday ideas.md', text: '- Noosa\n- Stradbroke' } },
  { c: 'notes', id: 'sam.n2', base: 0, data: { title: 'Private diary', path: 'Diary.md', text: 'Only Sam should see this.' } },
  { c: 'todo', id: 'sam.l1', base: 0, share: samShare, data: { kind: 'list', name: 'Camping gear', list: 'Camping gear' } },
  { c: 'todo', id: 'sam.t1', base: 0, data: { listId: 'sam.l1', list: 'Camping gear', title: 'Tent pegs', done: false } },
  { c: 'messages', id: 'sam.sms1', base: 0, data: { thread: '1', addresses: ['0400 999 000'], type: 'in', body: 'Only Sam should see this text', date: now - hour, read: true, sim: '1', parts: [] } },
  { c: 'wallet', id: 'sam.w1', base: 0, share: 'household', data: { kind: 'card', name: 'Library card', number: '1234 5678', format: 'CODE_128' } },
]);

// Declan's own join code, for the app on the emulator
const inv = await req('POST', '/api/v1/web/invite', { person: declan });
writeFileSync(join(OUT, 'join.txt'), inv.link.replace(/h=[^&]+/, `h=${encodeURIComponent('http://10.0.2.2:8787')}`));
writeFileSync(join(OUT, 'household.md'), [
  '# The test household',
  '',
  '- Declan (admin): the app on the emulator joins as him.',
  '- Sam: shares a calendar (Sam\'s footy), a note (Holiday ideas) and a list (Camping gear) with Declan, can edit;',
  '  keeps a diary note and a text to himself (Declan must not see them).',
  '- The household: Family calendar (with Dinner at Nan\'s), School terms (a calendar link, from the server),',
  '  Groceries list, a Wi-Fi note (view only), Aunty May (a family contact), a library card in Wallet.',
  '',
].join('\n'));
console.log('household ready:', inv.link);
process.exit(0);
