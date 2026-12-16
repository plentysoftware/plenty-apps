# Plenty Apps shared code: status

## Where it is

- **aacd31a (17 Dec):** the Household check allows screenshots before each first start (the app, its reinstall, the Plenty Connect app): `tools/screens.py` writes `shared_prefs/Prefs.xml` with `plenty_screenshots_asked` true and `plenty_secure_screen` false through /data/local/tmp (run-as for debug, su for release), reads it back, and the workflow fails if one didn't take (`PLENTY_ALLOW_SCREENSHOTS=1`, set by `household.yml`). Until that's answered the apps hide themselves, so its pictures were black. Plenty Recipes `rust` (run 49920661523): debug and release both allowed, the pictures show the app.
- **Main**, 10 December 2026: **Restock in the family** (Plenty Connect 0.22.0 is on it). The 0.20.4 apps are moving to 3c7eaa8, and next to this.
- **Restock in the family:** `PlentyApps.RESTOCK` (in `SYNCING` and `<queries>`); `ConnectTrust`: the door lets in apps signed with this app's key, or Restock with its own key, pinned (the door has no manifest permission now, since Restock can't hold the signature one); the door's `status` adds `lastSync`, `problem`, `can` and `group`; new door methods `sync` and `resync` (`ConnectFamily.syncThrough`, `ConnectPull.resetAll`, `ConnectPush.resendAll`); `joinThroughDoor` and joins hand over the phone's group.
- **3c7eaa8:** `PlentyBackups`, shared scheduled backups (daily or weekly to a folder, locked with the backup password, the newest 8 kept, an optional locked copy on Plenty Connect at 8 MB or less).
- **5f724da:** big files stream over 8 MB (`PlentyFiles.BIG`); every app's settings kept on Plenty Connect (`ConnectSettingsCopy`, needs server 0.21.3); Sync now says how it went; one Privacy row on every About page (`AboutInfo.privacyUrl`); the tablet screens check lifts rows from under the taskbar.
- **3257678:** Price Tracker in the family; plain words for `app-off`.
- **Docs:** the standard is now **the Plenty Software Standard** (`docs/PLENTY-SOFTWARE-STANDARD.md`), with a public version (`docs/PLENTY-SOFTWARE-STANDARD-PUBLIC.md`, on plentysoftware.org/about/). `docs/PLENTY-STANDARD.md` points to it, with a map of the old section numbers.

## Held (waiting for Declan's go)

- Nothing.

## Known issues

- None known.

## Next

- Every app: move to this main for Sync now and Resync on the Plenty Connect app's page for it, and to talk to Restock through the door.
- Little Joey (`org.plentysoftware.littlejoey`): add it to `PlentyApps.kt` and `SYNCING` once its chat sends the list.
- Mail: move to the newest main, set `systemProp.plenty.commons.prebuiltRoom=true`, and turn isolated projects on again.

## Open questions

- None.
