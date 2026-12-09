# Plenty Apps shared code: status

## Where it is

- **Main**, 9 December 2026. The 0.20.4 apps are moving to **3c7eaa8**.
- **3c7eaa8:** `PlentyBackups`, shared scheduled backups (daily or weekly to a folder, locked with the backup password, the newest 8 kept, an optional locked copy on Plenty Connect at 8 MB or less).
- **5f724da:** big files stream over 8 MB (`PlentyFiles.BIG`); every app's settings kept on Plenty Connect (`ConnectSettingsCopy`, needs server 0.21.3); Sync now says how it went; one Privacy row on every About page (`AboutInfo.privacyUrl`); the tablet screens check lifts rows from under the taskbar.
- **3257678:** Price Tracker in the family; plain words for `app-off`.
- **Docs:** the standard is now **the Plenty Software Standard** (`docs/PLENTY-SOFTWARE-STANDARD.md`), with a public version (`docs/PLENTY-SOFTWARE-STANDARD-PUBLIC.md`, on plentysoftware.org/about/). `docs/PLENTY-STANDARD.md` points to it, with a map of the old section numbers.

## Held (waiting for Declan's go)

- Nothing.

## Known issues

- None known.

## Next

- Little Joey (`org.plentysoftware.littlejoey`): add it to `PlentyApps.kt` and `SYNCING` once its chat sends the list.
- Mail: move to the newest main, set `systemProp.plenty.commons.prebuiltRoom=true`, and turn isolated projects on again.

## Open questions

- None.
