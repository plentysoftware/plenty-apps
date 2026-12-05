#!/usr/bin/env node
// What the test household's server holds for Declan, for the scenario check (screens.py with PLENTY_CONNECT_APK).
// Reads the server's database directly (record ids, owners and devices are kept in the clear; only the data is
// sealed), so it sees exactly what's there, whatever the app shows.
//
//   node household_check.mjs <household out dir> state <app key>   -> JSON: devices and records for that app
//   node household_check.mjs <household out dir> code               -> a new join link for Declan (for rejoining)
import { DatabaseSync } from 'node:sqlite';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const [OUT, what, app] = process.argv.slice(2);
const h = JSON.parse(readFileSync(join(OUT, 'household.json'), 'utf8'));

/** The collections each app's own things are in (Connect.appKey: the app's id after "org.plentysoftware."). */
const COLLECTIONS = {
  calendar: ['calendars', 'events'], notes: ['notes'], todo: ['todo'], maps: ['places', 'tracks'], clock: ['alarms'],
  recorder: ['recordings'], wallet: ['wallet'], files: ['settings'], recipes: ['recipes', 'mealplan'], warranty: ['warranties'], plants: ['planthomes', 'plants'], talk: ['contacts', 'calls', 'messages'],
  contacts: ['contacts'], phone: ['calls'], messages: ['messages'],
};

if (what === 'code') {
  const base = h.base;
  const r = await fetch(`${base}/api/v1/web/login`, { method: 'POST', headers: { Origin: base, 'Content-Type': 'application/json' }, body: JSON.stringify({ name: 'Declan', passphrase: h.pass }) });
  const cookie = r.headers.get('set-cookie').split(';')[0];
  const inv = await (await fetch(`${base}/api/v1/web/invite`, { method: 'POST', headers: { Origin: base, Cookie: cookie, 'Content-Type': 'application/json' }, body: JSON.stringify({ person: h.declan }) })).json();
  console.log(inv.link.replace(/h=[^&]+/, `h=${encodeURIComponent('http://10.0.2.2:8787')}`));
  process.exit(0);
}

const db = new DatabaseSync(join(h.data, 'plenty.db'), { readOnly: true });
const colls = COLLECTIONS[app] ?? [];
const devices = db.prepare('SELECT id, app, name, removed, replaced_by AS replacedBy, install IS NOT NULL AS hasInstall, added FROM devices WHERE person = ? AND app = ? ORDER BY added').all(h.declan, app)
  .map((d) => ({ ...d, prefix: `${d.id.slice(0, 12)}.` }));
const records = {};
for (const c of colls) {
  const rows = db.prepare('SELECT id FROM records WHERE coll = ? AND owner = ? AND deleted = 0').all(c, h.declan);
  const byPrefix = {};
  for (const r of rows) {
    const p = r.id[12] === '.' ? r.id.slice(0, 13) : '(other)';
    byPrefix[p] = (byPrefix[p] ?? 0) + 1;
  }
  records[c] = { total: rows.length, byPrefix };
}
// the household's own phones (Declan's old phone and work phone, for every app): not the emulator's installs
const seeded = [...Object.values(h.oldPhone ?? {}), ...Object.values(h.otherPhone ?? {})];
console.log(JSON.stringify({ app, collections: colls, oldPhone: h.oldPhone[app] ?? null, otherPhone: h.otherPhone[app] ?? null, seeded, devices, records }));
