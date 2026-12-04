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
import { generateKeyPairSync, sign, randomBytes, randomUUID } from 'node:crypto';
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
async function phone(name, person, { app = 'talk', device = `${name}'s phone`, group = null } = {}) {
  const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const inv = await req('POST', '/api/v1/web/invite', person ? { person } : {});
  const dev = { pub: publicKey.export({ type: 'spki', format: 'der' }).toString('base64url'), name: device, app, version: '0.11.0', install: randomBytes(16).toString('base64url') };
  if (group) dev.group = group;
  const j = await req('POST', '/api/v1/join', { code: inv.code, name, device: dev });
  const call = async (method, path, body, raw) => {
    const bytes = raw ?? (body ? Buffer.from(JSON.stringify(body)) : Buffer.alloc(0));
    const t = String(Date.now());
    const n = randomBytes(18).toString('base64url');
    const s = sign('sha256', Buffer.from(signingString(method, path, t, n, bytes)), privateKey).toString('base64url');
    const r = await fetch(BASE + path, { method, headers: { Authorization: `PlentyConnect1 d=${j.deviceId}, t=${t}, n=${n}, s=${s}`, 'Content-Type': raw ? 'audio/mp4' : 'application/json' }, body: bytes.length ? bytes : undefined });
    return r.json();
  };
  return {
    person: j.person.id, device: j.deviceId, prefix: `${j.deviceId.slice(0, 12)}.`,
    sync: (changes) => call('POST', '/api/v1/sync', { changes }),
    // a file (a recording's audio), as the apps send it: { hash, size }
    upload: (bytes) => call('PUT', '/api/v1/files', null, bytes),
  };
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
// a recording Sam shares with Declan, view only (with its audio)
{
  const f = await sam.upload(Buffer.concat([Buffer.from('ftypM4A '), randomBytes(2048)]));
  await sam.sync([{ c: 'recordings', id: randomUUID(), base: 0, share: `people:${declan}=view`, data: { name: "Sam's voice memo", file: f.hash, ext: 'm4a', seconds: 2, made: now - 3 * hour, size: f.size, starred: false, note: '' } }]);
}

// Declan's old phone (taken off the server) and his second phone (still on it), for every app that syncs: what the
// old phone sent must come back when the app on the emulator joins (ConnectRestore), and what the second phone sends
// must stay that phone's (it's a phone of its own). The scenario check (screens.py, with PLENTY_CONNECT_APK) reads
// the server's database to see that it did (tools/household_check.mjs).
const OLD = 'From your old phone';
const OTHER = 'From your other phone';
const seeds = (p, label, n) => {
  const id = (x) => `${p}${x}`;
  return {
    calendar: [
      { c: 'calendars', id: id(`c${n}`), base: 0, data: { name: `${label} (calendar)`, color: '#1565C0', kind: 'own' } },
      { c: 'events', id: id(`e${n}`), base: 0, data: { calendar: id(`c${n}`), title: `${label} (event)`, start: now + 30 * hour, end: now + 31 * hour, allDay: false } },
    ],
    notes: [{ c: 'notes', id: id(`n${n}`), base: 0, data: { title: `${label} (note)`, path: `${label} (note).md`, text: `${label}.` } }],
    todo: [
      { c: 'todo', id: id(`l${n}`), base: 0, data: { kind: 'list', name: `${label} (list)`, list: `${label} (list)` } },
      { c: 'todo', id: id(`t${n}`), base: 0, data: { listId: id(`l${n}`), list: `${label} (list)`, title: `${label} (to-do)`, done: false } },
    ],
    maps: [{ c: 'places', id: id(`p${n}`), base: 0, data: { name: `${label} (place)`, lat: -35.3, lon: 149.1, note: label } }],
    clock: [{ c: 'alarms', id: id(`a${n}`), base: 0, data: { kind: 'alarm', hour: 6, minute: 30, days: [1, 2, 3, 4, 5], label: `${label} (alarm)`, on: false } }],
    wallet: [{ c: 'wallet', id: id(`w${n}`), base: 0, data: { kind: 'card', name: `${label} (card)`, number: '9999 0000', format: 'CODE_128', made: now } }],
    recipes: [
      { c: 'recipes', id: id(`r${n}`), base: 0, data: { name: `${label} (recipe)`, ingredients: ['1 cup of rice'], steps: ['Cook it.'], created: now, modified: now } },
      { c: 'mealplan', id: id(`m${n}`), base: 0, data: { day: new Date(now + 24 * hour).toISOString().slice(0, 10), slot: 'dinner', recipe: id(`r${n}`), name: `${label} (meal)` } },
    ],
  };
};
// Talk, Phone, Messages and Contacts: a contact, a call and a text (ids as they send them: numbers, and "sms<number>")
const talkSeeds = (p, label, n) => {
  const contact = { c: 'contacts', id: `${p}9${n}`, base: 0, data: { name: { display: `${label} (contact)` }, phones: [{ type: 'mobile', number: `0400 000 11${n}` }] } };
  const call = { c: 'calls', id: `${p}8${n}`, base: 0, data: { number: `0400 000 22${n}`, name: '', type: 'in', start: now - (3 + n) * hour, duration: 65, sim: '' } };
  const text = { c: 'messages', id: `${p}sms7${n}`, base: 0, data: { thread: `7${n}`, addresses: [`0400 000 33${n}`], type: 'in', body: `${label} (text)`, date: now - (4 + n) * hour, read: true, sim: '', parts: [] } };
  return { talk: [contact, call, text], contacts: [contact], phone: [call], messages: [text] };
};
const extra = { old: {}, other: {} };
// Voice Recorder names recordings with a random id (the same on every phone), and each has an uploaded audio file
const recording = async (ph, label) => {
  const audio = Buffer.concat([Buffer.from('ftypM4A '), randomBytes(4096)]);
  const f = await ph.upload(audio);
  return [{ c: 'recordings', id: randomUUID(), base: 0, data: { name: `${label} (recording)`, file: f.hash, ext: 'm4a', seconds: 4, made: now - 2 * hour, size: f.size, starred: false, note: '' } }];
};
// Files keeps one settings record per person: its clouds
const filesSettings = (person, label) => [{ c: 'settings', id: `files-${person}`, base: 0, data: { app: 'files', values: { clouds: [{ name: `${label} (WebDAV)`, url: 'https://dav.example.invalid/' }, { name: 'Home NAS', url: 'smb://10.0.2.2/share' }] } } }];
const TALK = ['talk', 'contacts', 'phone', 'messages'];
for (const app of ['calendar', 'notes', 'todo', 'maps', 'clock', 'wallet', 'recipes', 'recorder', 'files', ...TALK]) {
  const old = await phone('Declan', declan, { app, device: 'Old Pixel', group: 'household-old-phone-of-declan' });
  if (app === 'recorder') await old.sync(await recording(old, OLD));
  else if (app === 'files') await old.sync(filesSettings(declan, OLD));
  else if (TALK.includes(app)) await old.sync(talkSeeds(old.prefix, OLD, 1)[app]);
  else await old.sync(seeds(old.prefix, OLD, 1)[app]);
  await req('DELETE', `/api/v1/web/phones/${old.device}`);
  const other = await phone('Declan', declan, { app, device: 'Work phone', group: 'household-work-phone-of-declan' });
  if (app === 'recorder') await other.sync(await recording(other, OTHER));
  else if (TALK.includes(app)) await other.sync(talkSeeds(other.prefix, OTHER, 2)[app]);
  else if (app !== 'files') await other.sync(seeds(other.prefix, OTHER, 2)[app]);
  extra.old[app] = old.prefix;
  extra.other[app] = other.prefix;
}

// Declan's own join code, for the app on the emulator
const inv = await req('POST', '/api/v1/web/invite', { person: declan });
writeFileSync(join(OUT, 'join.txt'), inv.link.replace(/h=[^&]+/, `h=${encodeURIComponent('http://10.0.2.2:8787')}`));
writeFileSync(join(OUT, 'household.json'), JSON.stringify({ data, base: BASE, pass: PASS, declan, oldPhone: extra.old, otherPhone: extra.other, markers: { old: OLD, other: OTHER } }, null, 2));
writeFileSync(join(OUT, 'household.md'), [
  '# The test household',
  '',
  '- Declan (admin): the app on the emulator joins as him.',
  '- Sam: shares a calendar (Sam\'s footy), a note (Holiday ideas) and a list (Camping gear) with Declan, can edit;',
  '  keeps a diary note and a text to himself (Declan must not see them).',
  '- The household: Family calendar (with Dinner at Nan\'s), School terms (a calendar link, from the server),',
  '  Groceries list, a Wi-Fi note (view only), Aunty May (a family contact), a library card in Wallet.',
  `- Declan's old phone (removed from the server): one of each thing for every app, "${OLD} (…)". They must come back.`,
  `- Declan's work phone (still on the server): one of each, "${OTHER} (…)". They stay that phone's.`,
  '- Recordings (with their audio): one from the old phone, one from the work phone, and "Sam\'s voice memo" shared with Declan, view only.',
  '- Recipes: a meal on the plan with each recipe. Files: Declan\'s settings with two clouds, from the old phone.',
  '- Talk: a contact, a call and a text from each phone (and the same for Contacts, Phone and Messages on their own).',
  '',
].join('\n'));
console.log('household ready:', inv.link);
process.exit(0);
