# Plenty Apps shared code: status

## Where it is

- **Main**, December 2026. (The 0.20.3 round is on `p3-shared-0203` until its build is green.) The 0.20.1 apps are on **807f0c0** (the standard on top of 9a9e494).
- On main after that (no app has moved to it yet):
  - Server reasons this phone doesn't know show as plain words, never the code ("Your Plenty Connect server didn't keep this.").
  - `plenty.commons.prebuiltRoom` is also read as a system property, for apps that bring plenty-apps in with includeBuild (Mail: `systemProp.plenty.commons.prebuiltRoom=true`).
  - `the working notes` and this file.
  - **0.20.3 round:** Plenty Budget is in the app list (`PlentyApps.BUDGET`, in `SYNCING` after To Do, its join-screen line, and the `<queries>` entries). Plenty Camera is out of it (Camera 0.3.1 has no Plenty Connect).
  - `ConnectProblem.words(code)` (more codes: name-taken, too-long, note-too-long, bad, no-data); `FamilyContacts.problems(context)` (why the server refused a Family change); `remember_sim_*` is this-phone-only.
  - Standard: long `anyKeys` entries are dropped (§8), a phone's own ids never match another phone's (§8), refusals are told in words (§8); Budget, Camera and Gallery rows in §3.

  - **0.21.0 round:** Price Tracker is in the app list (`PlentyApps.PRICE_TRACKER`, last in `SYNCING`), the `<queries>`, its join-screen line and the Household check. `app-off` (an admin turned this app off on the server, Plenty Connect 0.21.0) has plain words in `ConnectProblem`.

## What 9a9e494 / 807f0c0 brought

- `PlentySettingsFile.phoneOnly`, `ConnectPush.Result.problems` and `ConnectProblem`, `downloadStream` over the encrypted link, sync paging by size, `PlentyRegion` separators, `SharedPages.main(hidePermissionsWhenNone)`, `PlentyDialogs.ask(inputType, onField)`, `ConnectPage.page(waitingFor)`, rows that wrap, readable hints in Fossify fields, the shared picker for Fossify's radio dialogs, and a better `tools/screens.py`.
- `docs/PLENTY-STANDARD.md`.

## Held (waiting for Declan's go)

- Nothing.

## Known issues

- None known. (Fixed on main: sideways said "the screen size didn't take" in every app, a false alarm: 420 is the Pixel 6's own density, so there's no override line to read. Each screens variant now has 150 minutes.)

- Screens, tablet: Android's taskbar sits over the bottom of the screen, and `tools/screens.py` can tap a row under it (it then opens Chrome or Phone from the taskbar, and the taps after it "do nothing"). Seen on Calculator, Calendar and Talk at the Make it yours › Spacing row. Fix: leave out rows whose middle is under the taskbar (its frame from `dumpsys window`) until the page is scrolled. Not done blind: it needs a trial run on one app first.

## Next

- Mail: move to the newest main, set `systemProp.plenty.commons.prebuiltRoom=true`, and turn isolated projects on again (its build still fails with KSP, see plenty-mail gradle.properties).
- Every app picks up the plain-words fallback the next time it moves.

## Open questions

- None.
