#!/usr/bin/env node
// A test household for the "Household" screen check (see .github/workflows/household.yml): starts Plenty Connect
// from a checkout of plentysoftware/plenty-connect, sets it up the way a family would have it, and writes the join link
// the emulator's app joins with. Nothing here is real data.
//
//   node household.mjs <plenty-connect checkout> <out dir>
//
// PLENTY_SHOWCASE=1 sets up a lived-in household instead, for the pictures on the website and in F-Droid
// (tools/showcase.py): realistic names and things, all from Alex's old phone so they come back as Alex's own.
//
// Writes <out>/join.txt (a plentyconnect://join link for Declan, the admin) and leaves the server running on port
// 8787 (the emulator reaches it at 10.0.2.2). Also serves a small .ics on port 8788 for the household's
// calendar link.
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { generateKeyPairSync, sign, randomBytes, randomUUID, createHash } from 'node:crypto';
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
  const call = async (method, path, body, raw, type = 'audio/mp4') => {
    const bytes = raw ?? (body ? Buffer.from(JSON.stringify(body)) : Buffer.alloc(0));
    const t = String(Date.now());
    const n = randomBytes(18).toString('base64url');
    const s = sign('sha256', Buffer.from(signingString(method, path, t, n, bytes)), privateKey).toString('base64url');
    const r = await fetch(BASE + path, { method, headers: { Authorization: `PlentyConnect1 d=${j.deviceId}, t=${t}, n=${n}, s=${s}`, 'Content-Type': raw ? type : 'application/json' }, body: bytes.length ? bytes : undefined });
    return r.json();
  };
  // every change this phone sent, exactly ({ c, id }), so the check can follow each one (see household_check.mjs)
  const sent = [];
  return {
    person: j.person.id, device: j.deviceId, prefix: `${j.deviceId.slice(0, 12)}.`, sent,
    sync: (changes) => {
      sent.push(...changes.map((x) => ({ c: x.c, id: x.id })));
      return call('POST', '/api/v1/sync', { changes });
    },
    // a file (a recording's audio), as the apps send it: { hash, size }
    upload: (bytes, type) => call('PUT', '/api/v1/files', null, bytes, type),
    // a big file in pieces (Plenty Connect 0.12, as the apps send files over 8 MiB): { hash, size }
    uploadBig: async (bytes, type = 'audio/wav') => {
      const sha = createHash('sha256').update(bytes).digest('base64url');
      let st = await call('POST', '/api/v1/uploads', { size: bytes.length, sha, type });
      if (st.error) throw new Error(`upload: ${JSON.stringify(st)}`);
      let offset = st.offset ?? 0;
      while (!st.done) {
        const piece = bytes.subarray(offset, Math.min(bytes.length, offset + st.piece));
        const a = await call('PUT', `/api/v1/uploads/${st.id}?offset=${offset}`, null, Buffer.from(piece), 'application/octet-stream');
        if (a.error) throw new Error(`upload piece: ${JSON.stringify(a)}`);
        if (a.done) return { hash: a.hash, size: bytes.length };
        offset = a.offset;
      }
      return { hash: sha, size: bytes.length };
    },
  };
}

const now = Date.now();
const hour = 3600_000;
const SHOWCASE = process.env.PLENTY_SHOWCASE === '1';
if (SHOWCASE) {
  await showcase();
  process.exit(0);
}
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
    maps: [{ c: 'places', id: id(`p${n}`), base: 0, data: { name: `${label} (place)`, lat: -19.3, lon: 146.7, note: label } }],
    clock: [{ c: 'alarms', id: id(`a${n}`), base: 0, data: { kind: 'alarm', hour: 6, minute: 30, days: [1, 2, 3, 4, 5], label: `${label} (alarm)`, on: false } }],
    wallet: [{ c: 'wallet', id: id(`w${n}`), base: 0, data: { kind: 'card', name: `${label} (card)`, number: '9999 0000', format: 'CODE_128', made: now } }],
    warranty: [{ c: 'warranties', id: id(`wr${n}`), base: 0, data: { kind: 'warranty', name: `${label} (warranty)`, brand: 'Bosch', vendor: 'The Good Guys', purchaseDate: new Date(now - 100 * 24 * hour).toISOString().slice(0, 10), years: 2, months: 0, days: 0, lifetime: false, price: 499, currency: 'AUD', serials: [], tags: [], files: [], claims: [], archived: false, created: now, updated: now } }],
    plants: [
      { c: 'planthomes', id: id(`ph${n}`), base: 0, data: { name: `${label} (home)`, place: 'Bohle Plains, Queensland', lat: -19.31, lon: 146.69, climate: 'tropical', spots: [{ id: 's1', name: 'Lounge', light: 'medium', outdoors: false }], created: now } },
      { c: 'plants', id: id(`pl${n}`), base: 0, data: { name: `${label} (plant)`, scientific: 'Monstera deliciosa', family: 'Araceae', homeId: id(`ph${n}`), spotId: 's1', status: 'growing', careKey: '', every: { water: 7 }, last: { water: now - 3 * 24 * hour }, snoozed: {}, photos: [], log: [], created: now, changed: now } },
    ],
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
// exactly what each seeded phone sent, per app
const ids = { old: {}, other: {} };
// Voice Recorder names recordings with a random id (the same on every phone), and each has an uploaded audio file
const wav = (seconds, rate = 16000) => {
  // a real WAV header (16-bit mono), then noise
  const data = randomBytes(seconds * rate * 2);
  const h = Buffer.alloc(44);
  h.write('RIFF', 0); h.writeUInt32LE(36 + data.length, 4); h.write('WAVE', 8); h.write('fmt ', 12);
  h.writeUInt32LE(16, 16); h.writeUInt16LE(1, 20); h.writeUInt16LE(1, 22); h.writeUInt32LE(rate, 24);
  h.writeUInt32LE(rate * 2, 28); h.writeUInt16LE(2, 32); h.writeUInt16LE(16, 34); h.write('data', 36); h.writeUInt32LE(data.length, 40);
  return Buffer.concat([h, data]);
};
const recording = async (ph, label) => {
  const audio = Buffer.concat([Buffer.from('ftypM4A '), randomBytes(4096)]);
  const f = await ph.upload(audio);
  return [{ c: 'recordings', id: randomUUID(), base: 0, data: { name: `${label} (recording)`, file: f.hash, ext: 'm4a', format: 'm4a', seconds: 4, made: now - 2 * hour, size: f.size, starred: false, note: '' } }];
};
// Voice Recorder 0.5.0's details: a description, a transcript, markers, WAV and FLAC, and one over 40 MB (piece
// uploads up, part downloads back), so restoring and rejoining have real things to lose
const richRecordings = async (ph, label) => {
  const out = [];
  {
    const a = wav(6);
    const f = await ph.upload(a, 'audio/wav');
    out.push({ c: 'recordings', id: randomUUID(), base: 0, data: {
      name: `${label} (meeting, WAV)`, file: f.hash, ext: 'wav', format: 'wav', rate: 16000, channels: 1, bitrate: 256000, seconds: 6,
      made: now - 5 * hour, size: f.size, starred: true, note: `${label}: the description of a meeting.`, description: `${label}: the description of a meeting.`,
      transcript: [[0, 2500, 'Thanks for coming, everyone.'], [2600, 5800, 'First item: the school holidays.']], markers: [1200, 4100],
      author: 'Declan', device: 'Old Pixel',
    } });
  }
  {
    const a = Buffer.concat([Buffer.from('fLaC'), randomBytes(64 * 1024)]);
    const f = await ph.upload(a, 'audio/flac');
    out.push({ c: 'recordings', id: randomUUID(), base: 0, data: {
      name: `${label} (song idea, FLAC)`, file: f.hash, ext: 'flac', format: 'flac', rate: 44100, channels: 2, seconds: 3,
      made: now - 6 * hour, size: f.size, starred: false, note: '', transcript: [], markers: [500],
    } });
  }
  {
    // a long lecture: 41 MiB of 16-bit mono at 16 kHz (about 22 minutes)
    const a = wav(1345);
    const f = await ph.uploadBig(a, 'audio/wav');
    out.push({ c: 'recordings', id: randomUUID(), base: 0, data: {
      name: `${label} (long lecture, WAV)`, file: f.hash, ext: 'wav', format: 'wav', rate: 16000, channels: 1, bitrate: 256000, seconds: 1345,
      made: now - 30 * hour, size: f.size, starred: false, note: 'Over 40 MB: sent and fetched in pieces.', transcript: [[0, 4000, 'Welcome to the lecture.']], markers: [60000, 600000],
    } });
  }
  return out;
};
/** Apps whose record ids aren't "<device prefix>.<id>": their things can only be followed by the exact ids sent. */
const PER_DEVICE_IDS = { recorder: false, files: false };
// Files keeps one settings record per person: its clouds
const filesSettings = (person, label) => [{ c: 'settings', id: `files-${person}`, base: 0, data: { app: 'files', values: { clouds: [{ name: `${label} (WebDAV)`, url: 'https://dav.example.invalid/' }, { name: 'Home NAS', url: 'smb://10.0.2.2/share' }] } } }];
const TALK = ['talk', 'contacts', 'phone', 'messages'];
for (const app of ['calendar', 'notes', 'todo', 'maps', 'clock', 'wallet', 'recipes', 'warranty', 'plants', 'recorder', 'files', ...TALK]) {
  const old = await phone('Declan', declan, { app, device: 'Old Pixel', group: 'household-old-phone-of-declan' });
  if (app === 'recorder') await old.sync([...(await recording(old, OLD)), ...(await richRecordings(old, OLD))]);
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
  ids.old[app] = old.sent;
  ids.other[app] = other.sent;
}

// Declan's own join code, for the app on the emulator
const inv = await req('POST', '/api/v1/web/invite', { person: declan });
writeFileSync(join(OUT, 'join.txt'), inv.link.replace(/h=[^&]+/, `h=${encodeURIComponent('http://10.0.2.2:8787')}`));
writeFileSync(join(OUT, 'household.json'), JSON.stringify({
  data, base: BASE, pass: PASS, declan, oldPhone: extra.old, otherPhone: extra.other, markers: { old: OLD, other: OTHER },
  oldPhoneIds: ids.old, otherPhoneIds: ids.other, perDevice: PER_DEVICE_IDS,
}, null, 2));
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
  '- Recordings (with their audio): from the old phone, a plain one, a WAV meeting with a description, transcript and markers, a FLAC',
  '  song idea and a 41 MB WAV lecture (sent in pieces); one from the work phone; and "Sam\'s voice memo" shared with Declan, view only.',
  '- Recipes: a meal on the plan with each recipe. Warranty: a warranty. Plants: a home with a plant in it. Files: Declan\'s settings with two clouds, from the old phone.',
  '- Talk: a contact, a call and a text from each phone (and the same for Contacts, Phone and Messages on their own).',
  '',
].join('\n'));
console.log('household ready:', inv.link);
process.exit(0);

// ---- the showcase household: what the pictures show. Alex (the admin, on the emulator) and Sam. Everything of Alex's
// comes from Alex's old phone, so each app brings it back as Alex's own when it joins.
async function showcase() {
  const setup = await req('POST', '/api/v1/setup', { setupCode: SETUP, houseName: 'The Parkers', yourName: 'Alex', passphrase: PASS });
  const alex = setup.person.id;
  await req('PUT', '/api/v1/web/addresses', { home: 'http://10.0.2.2:8787' });
  // times: today at a given hour (Brisbane), n days on
  const at = (days, h, m = 0) => {
    const d = new Date(now + days * 24 * hour);
    const ymd = new Intl.DateTimeFormat('en-CA', { timeZone: 'Australia/Brisbane' }).format(d);
    return Date.parse(`${ymd}T${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:00+10:00`);
  };
  const ymd = (days) => new Intl.DateTimeFormat('en-CA', { timeZone: 'Australia/Brisbane' }).format(new Date(now + days * 24 * hour));
  const family = await req('POST', '/api/v1/web/items/calendars', { name: 'Family', color: '#2E7D32', share: 'household' });
  const groceries = await req('POST', '/api/v1/web/items/todo', { name: 'Groceries', share: 'household' });
  await req('POST', '/api/v1/web/items/notes', { title: 'House info', text: '# House info\n\n- Bins: Tuesday night\n- Wi-Fi: Parkers-Home\n- Plumber: Coastal Plumbing\n', share: 'household:view' });
  await req('POST', '/api/v1/web/items/contacts', { name: 'Nan Parker', phones: ['0412 555 018'], emails: ['nan.parker@example.com'] });
  const sam = await phone('Sam');
  await sam.sync([
    { c: 'events', id: 'sam.e1', base: 0, data: { calendar: family.id, title: "Dinner at Nan's", start: at(2, 18), end: at(2, 20, 30), allDay: false } },
    { c: 'events', id: 'sam.e2', base: 0, data: { calendar: family.id, title: 'Bin night', start: Date.parse(`${ymd(1)}T00:00:00Z`), end: Date.parse(`${ymd(2)}T00:00:00Z`), allDay: true } },
    { c: 'todo', id: 'sam.t1', base: 0, data: { listId: groceries.id, title: 'Milk', done: false } },
    { c: 'todo', id: 'sam.t2', base: 0, data: { listId: groceries.id, title: 'Sourdough loaf', done: false } },
    { c: 'todo', id: 'sam.t3', base: 0, data: { listId: groceries.id, title: 'Bananas', done: true } },
  ]);
  const C = (n, name, num, email) => ({ c: 'contacts', id: `PFX9${n}`, base: 0, data: { name: { display: name }, phones: [{ type: 'mobile', number: num }], ...(email ? { emails: [{ type: 'home', address: email }] } : {}) } });
  const contacts = [C(1, 'Sam Parker', '0412 555 101', 'sam@example.com'), C(2, 'Mum', '0412 555 102'), C(3, 'Jordan Lee', '0412 555 103', 'jordan.lee@example.com'),
    C(4, 'Priya Shah', '0412 555 104'), C(5, 'Coastal Plumbing', '07 5555 0105'), C(6, 'Dr Nguyen (GP)', '07 5555 0106'), C(7, 'Ella Thompson', '0412 555 107'), C(8, 'Ben Walker', '0412 555 108')];
  const calls = [['0412 555 101', 'in', 0.5, 312], ['0412 555 102', 'out', 3, 845], ['07 5555 0105', 'missed', 5, 0], ['0412 555 103', 'in', 26, 120], ['0412 555 104', 'out', 30, 64]]
    .map(([number, type, ago, duration], i) => ({ c: 'calls', id: `PFX8${i}`, base: 0, data: { number, name: '', type, start: now - ago * hour, duration, sim: '' } }));
  const texts = [['0412 555 101', 'in', 0.3, "Grabbing milk on the way home. Anything else?"], ['0412 555 101', 'out', 0.25, 'Bread too please!'], ['0412 555 102', 'in', 4, 'Lunch on Sunday? 12:30 at ours'],
    ['0412 555 103', 'in', 22, 'Footy kicks off at 3, see you there'], ['0412 555 104', 'out', 28, 'Thanks for the recipe, it was a hit']]
    .map(([a, type, ago, body], i) => ({ c: 'messages', id: `PFXsms7${i}`, base: 0, data: { thread: `7${a.slice(-1)}`, addresses: [a], type, body, date: now - ago * hour, read: true, sim: '', parts: [] } }));
  const P = (seeds, pre) => JSON.parse(JSON.stringify(seeds).replaceAll('PFX', pre));
  const per = {
    calendar: (p) => [
      { c: 'calendars', id: `${p}c1`, base: 0, data: { name: 'Work', color: '#1565C0', kind: 'own' } },
      { c: 'calendars', id: `${p}c2`, base: 0, data: { name: 'Home', color: '#EF6C00', kind: 'own' } },
      ...[['c1', 'Team catch-up', 1, 9, 30, 10, 15], ['c1', 'Quarterly review', 3, 14, 0, 15, 30], ['c2', 'Swimming lessons', 1, 16, 0, 17, 0], ['c2', 'Dentist', 2, 8, 30, 9, 15],
        ['c2', 'Date night', 4, 19, 0, 22, 0], ['c1', 'Flight to Sydney', 6, 7, 10, 8, 45]].map(([cal, title, d, h1, m1, h2, m2], i) =>
        ({ c: 'events', id: `${p}e${i}`, base: 0, data: { calendar: `${p}${cal}`, title, start: at(d, h1, m1), end: at(d, h2, m2), allDay: false } })),
    ],
    notes: (p) => [['Shopping list.md', '# Shopping list\n\n- [ ] Coffee beans\n- [ ] Dishwasher tablets\n- [x] Batteries (AA)\n'],
      ['Holiday packing.md', '# Holiday packing\n\n- Swimmers and towels\n- Chargers\n- Snorkels\n- Sunscreen\n'],
      ['Garden plans.md', '# Garden plans\n\nTomatoes along the back fence, herbs by the kitchen door. Mulch before summer.\n'],
      ['Book club.md', '# Book club\n\nNext pick: something set in Tasmania. Meet at Priya\'s, first Thursday.\n'],
      ['Gift ideas.md', '# Gift ideas\n\n- Mum: a new teapot\n- Sam: hiking boots\n']]
      .map(([path, text], i) => ({ c: 'notes', id: `${p}n${i}`, base: 0, data: { title: path.replace('.md', ''), path, text } })),
    todo: (p) => [
      { c: 'todo', id: `${p}l1`, base: 0, data: { kind: 'list', name: 'Weekend jobs', list: 'Weekend jobs' } },
      ...[['Mow the lawn', false], ['Fix the side gate', false], ['Clean the gutters', false], ['Wash the car', true]].map(([title, done], i) =>
        ({ c: 'todo', id: `${p}t${i}`, base: 0, data: { listId: `${p}l1`, list: 'Weekend jobs', title, done } })),
      { c: 'todo', id: `${p}l2`, base: 0, data: { kind: 'list', name: 'Work', list: 'Work' } },
      ...[['Send the budget to Jordan', false], ['Book the Sydney hotel', false]].map(([title, done], i) =>
        ({ c: 'todo', id: `${p}w${i}`, base: 0, data: { listId: `${p}l2`, list: 'Work', title, done } })),
    ],
    clock: (p) => [[6, 15, [1, 2, 3, 4, 5], 'Gym', true], [7, 0, [1, 2, 3, 4, 5], 'Work', true], [8, 30, [6, 7], 'Sleep in', false]]
      .map(([hour, minute, days, label, on], i) => ({ c: 'alarms', id: `${p}a${i}`, base: 0, data: { kind: 'alarm', hour, minute, days, label, on } })),
    wallet: (p) => [['Everyday Rewards', '9355 0012 3456 7890', 'CODE_128'], ['Flybuys', '6014 3552 0918 4410', 'CODE_128'], ['City Library', 'LIB 204 118', 'CODE_39'], ['Gym membership', 'PKR-77812', 'QR_CODE']]
      .map(([name, number, format], i) => ({ c: 'wallet', id: `${p}w${i}`, base: 0, data: { kind: 'card', name, number, format, made: now - i * hour } })),
    recipes: (p) => [
      ['Spaghetti bolognese', ['500 g beef mince', '1 onion, diced', '2 cloves garlic', '700 g passata', '400 g spaghetti'], ['Brown the mince with the onion and garlic.', 'Add the passata and simmer for 30 minutes.', 'Cook the spaghetti and serve with parmesan.']],
      ['Chicken stir-fry', ['500 g chicken thigh', '1 head broccoli', '1 red capsicum', '3 tbsp soy sauce', 'Rice to serve'], ['Slice the chicken and vegetables.', 'Stir-fry the chicken for 5 minutes, then the vegetables for 3.', 'Add the soy sauce and serve with rice.']],
      ['Banana bread', ['3 ripe bananas', '75 g melted butter', '150 g sugar', '1 egg', '190 g flour', '1 tsp bicarb soda'], ['Mash the bananas and mix in the butter, sugar and egg.', 'Fold in the flour and bicarb soda.', 'Bake at 175 °C for 60 minutes.']],
      ['Greek salad', ['2 tomatoes', '1 cucumber', '1/2 red onion', '200 g feta', 'Kalamata olives'], ['Chop everything into chunks.', 'Top with the feta and olives, and dress with olive oil.']],
    ].flatMap(([name, ingredients, steps], i) => [
      { c: 'recipes', id: `${p}r${i}`, base: 0, data: { name, ingredients, steps, created: now - i * 24 * hour, modified: now - i * hour } },
      { c: 'mealplan', id: `${p}m${i}`, base: 0, data: { day: ymd(i), slot: 'dinner', recipe: `${p}r${i}`, name } },
    ]),
    maps: (p) => [['South Bank Parklands', -27.4778, 153.0228], ['Mt Coot-tha lookout', -27.4848, 152.9573], ['Noosa Main Beach', -26.3867, 153.0912]]
      .map(([name, lat, lon], i) => ({ c: 'places', id: `${p}p${i}`, base: 0, data: { name, lat, lon, note: '' } })),
    plants: (p) => {
      const home = `${p}ph1`;
      const day = 24 * hour;
      const plant = (i, name, scientific, family, spot, water, wateredDaysAgo, extra = {}) => ({
        c: 'plants', id: `${p}pl${i}`, base: 0, data: {
          name, scientific, family, homeId: home, spotId: spot, status: 'growing', careKey: '', every: { water, fertilise: 28 },
          last: { water: now - wateredDaysAgo * day, fertilise: now - 10 * day }, snoozed: {}, toxicity: '', toxicNote: '', lightNeed: '',
          potCm: 20, notes: '', photos: [], log: [{ id: `${p}lg${i}`, kind: 'water', at: now - wateredDaysAgo * day, by: 'Alex', text: '', photo: '' }],
          parentId: '', sensor: '', dryBelow: 25, checkAt: 0, checkWhy: '', created: now - 60 * day, changed: now - wateredDaysAgo * day, ...extra,
        },
      });
      return [
        { c: 'planthomes', id: home, base: 0, data: { name: 'Home', place: 'Bohle Plains, Queensland', lat: -19.31, lon: 146.69, climate: 'tropical', created: now - 90 * day,
          spots: [{ id: 's1', name: 'Lounge', light: 'medium', outdoors: false }, { id: 's2', name: 'Kitchen window', light: 'bright', outdoors: false }, { id: 's3', name: 'Back patio', light: 'bright', outdoors: true }] } },
        plant(1, 'Monstera', 'Monstera deliciosa', 'Araceae', 's1', 7, 8, { toxicity: 'toxic' }),
        plant(2, 'Peace lily', 'Spathiphyllum wallisii', 'Araceae', 's1', 5, 6, { toxicity: 'toxic' }),
        plant(3, 'Basil', 'Ocimum basilicum', 'Lamiaceae', 's2', 2, 1),
        plant(4, 'Devil\'s ivy', 'Epipremnum aureum', 'Araceae', 's2', 7, 2, { toxicity: 'toxic' }),
        plant(5, 'Frangipani', 'Plumeria rubra', 'Apocynaceae', 's3', 10, 12),
        plant(6, 'Bird of paradise', 'Strelitzia reginae', 'Strelitziaceae', 's3', 7, 3),
      ];
    },
    warranty: (p) => [
      ['Dishwasher', 'Bosch', 'Series 6', 'Kitchen', 'The Good Guys', -420, 1299, 2, 0, false],
      ['Laptop', 'Lenovo', 'ThinkPad T14', 'Computers', 'JB Hi-Fi', -340, 1849, 1, 0, false],
      ['Cordless drill', 'Makita', 'DHP485', 'Tools', 'Bunnings', -700, 249, 0, 0, true],
      ['Television', 'Sony', 'Bravia 55"', 'Home theatre', 'Harvey Norman', -1080, 1595, 3, 0, false],
      ['Air fryer', 'Philips', 'Essential XL', 'Kitchen', 'Big W', -900, 179, 2, 0, false],
      ['Washing machine', 'LG', 'WV9-1412W', 'Laundry', 'The Good Guys', -60, 1099, 5, 0, false],
    ].map(([name, brand, model, category, vendor, bought, price, years, months, lifetime], i) => ({
      c: 'warranties', id: `${p}wr${i}`, base: 0, data: {
        kind: 'warranty', name, brand, model, serials: [], category, tags: [], vendor, type: '', purchaseDate: ymd(bought), price,
        currency: 'AUD', lifetime, years, months, days: 0, expiresOn: '', url: '', notes: '', archived: false, cover: '', files: [],
        claims: i === 3 ? [{ id: `${p}cl1`, date: ymd(-20), status: 'in_progress', number: 'HN-448120', description: 'Picture flickers after warming up.', resolution: '', resolvedDate: '', updated: now - 2 * 24 * hour, files: [] }] : [],
        created: now - i * hour, updated: now - i * hour,
      },
    })),
    talk: (p) => P([...contacts, ...calls, ...texts], p),
    contacts: (p) => P(contacts, p),
    phone: (p) => P([...calls, ...contacts], p),
    messages: (p) => P([...texts, ...contacts], p),
  };
  for (const app of Object.keys(per)) {
    const old = await phone('Alex', alex, { app, device: 'Old Pixel', group: 'showcase-old-phone-of-alex' });
    await old.sync(per[app](old.prefix));
    await req('DELETE', `/api/v1/web/phones/${old.device}`);
  }
  {
    const old = await phone('Alex', alex, { app: 'recorder', device: 'Old Pixel', group: 'showcase-old-phone-of-alex' });
    const rec = [];
    for (const [name, seconds, ago, starred] of [['Kitchen renovation ideas', 192, 2, true], ['Lecture: the history of Brisbane', 2730, 26, false], ['Song idea', 47, 50, false], ['Notes from the plumber', 95, 75, false]]) {
      const f = await old.upload(Buffer.concat([Buffer.from('ftypM4A '), randomBytes(4096)]));
      rec.push({ c: 'recordings', id: randomUUID(), base: 0, data: { name, file: f.hash, ext: 'm4a', seconds, made: now - ago * hour, size: f.size, starred, note: '' } });
    }
    await old.sync(rec);
    await req('DELETE', `/api/v1/web/phones/${old.device}`);
  }
  const inv = await req('POST', '/api/v1/web/invite', { person: alex });
  writeFileSync(join(OUT, 'join.txt'), inv.link.replace(/h=[^&]+/, `h=${encodeURIComponent('http://10.0.2.2:8787')}`));
  writeFileSync(join(OUT, 'household.json'), JSON.stringify({ data, base: BASE, pass: PASS, declan: alex, oldPhone: {}, otherPhone: {}, showcase: true }, null, 2));
  console.log('showcase household ready:', inv.link);
}
