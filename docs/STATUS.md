# Plenty Apps shared code: status

## Where it is

- **Main**, December 2026. The 0.20.1 apps are on **807f0c0** (the standard on top of 9a9e494).
- On main after that (no app has moved to it yet):
  - Server reasons this phone doesn't know show as plain words, never the code ("Your Plenty Connect server didn't keep this.").
  - `plenty.commons.prebuiltRoom` is also read as a system property, for apps that bring plenty-apps in with includeBuild (Mail: `systemProp.plenty.commons.prebuiltRoom=true`).
  - `the working notes` and this file.

## What 9a9e494 / 807f0c0 brought

- `PlentySettingsFile.phoneOnly`, `ConnectPush.Result.problems` and `ConnectProblem`, `downloadStream` over the encrypted link, sync paging by size, `PlentyRegion` separators, `SharedPages.main(hidePermissionsWhenNone)`, `PlentyDialogs.ask(inputType, onField)`, `ConnectPage.page(waitingFor)`, rows that wrap, readable hints in Fossify fields, the shared picker for Fossify's radio dialogs, and a better `tools/screens.py`.
- `docs/PLENTY-STANDARD.md`.

## Held (waiting for Declan's go)

- Nothing.

## Known issues

- None known. (Fixed on main: sideways said "the screen size didn't take" in every app, a false alarm: 420 is the Pixel 6's own density, so there's no override line to read. Each screens variant now has 150 minutes.)

## Next

- Mail: move to the newest main, set `systemProp.plenty.commons.prebuiltRoom=true`, and turn isolated projects on again (its build still fails with KSP, see plenty-mail gradle.properties).
- Every app picks up the plain-words fallback the next time it moves.

## Open questions

- None.
