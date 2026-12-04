# Next round for each app chat

What each app's next chat starts with, from the 4 Dec outcome letters and Core's answers. First step for every app:
move the shared code to the newest plenty-apps main and read `docs/shared-0.11.md` sections 8 to 10. Testing releases
go out as soon as the household check passes in debug and release. Every app: regenerate the README with plenty-fdroid's `tools/make_readmes.py` (new versions and wording).

| App | Carry over |
|---|---|
| **Calendar** | **Two data bugs found on Declan's server (4 Dec), fix first:** (1) `sendEvents` deletes an event from the server when it moves to another calendar: the old calendar's target sees its rid missing and sends a delete, while the new calendar's target skips it as already known; and the phone then pulls its own delete and removes the event locally. Collect every target's present rids first, never delete a rid present in any calendar, and resend an event whose calendar changed. (2) Restore put events from calendars that only existed under the old install's numbering into the wrong calendars (adventure training landed in Medical, work events in Money out): when an event's calendar can't be found, put it in a calendar named after the old one (or Local calendar), never one picked by number. Add both to the household check (move an event between calendars; restore events whose calendar is gone). Declan cleared his calendars on the server with `tools/clear-calendars.mjs` and re-imported his backup. |
| **Calculator** | Drop the CAMERA permission (nearby rows are hidden without INTERNET since d90fff6). Replace or delete `.github/release-note.md` before the next release. The old `screens-sideways` results folder can go (`CI_RESULTS_REMOVE`). |
| **Clock** | Nothing open. Help sideways false alarm fixed in the shared check. Old doubled starter timers on Declan's server: Core tidies them. |
| **Files** | Nothing open from Core. Consider moving `security/Inbound.kt` and `ZipPaths.kt` to the shared `PlentyInbound` and `PlentyZip` (Files keeps its fuller Inbound if it needs it). |
| **Maps** | **Declan's decision: full sync between phones on the same account.** Show your other phones' places (they stay that phone's records, shown and editable, not taken over), and drop the skip of other prefixes. Use `ConnectSync.ready` now it backs off. A line in the Plenty Connect help: "want a phone kept separate? Join it as its own person". The test household's Maps seed stays `{name, lat, lon, note}`. |
| **Music** | Held list from its letter (squashed "?" avatar, letter avatars in Library, a Jam left running, speakers and sign-in keys). The follow-up list from the earlier Music chat, if Declan finds it. |
| **Notes** | Nothing open. Per-note lock stays on the ideas list. |
| **Recipes** | The follow-up list from the earlier Recipes chat, if Declan finds it. Use the screens `seed` input to draw the tablet tiles with real recipes, and `release: true`. |
| **Talk** | Switch its own screens and household copies to the shared workflows (`name` input, `release: true`). Remove the old results folders with `CI_RESULTS_REMOVE`. Contacts: keep sending from all three apps (Core tidies copies later). |
| **To Do** | Shared code to the newest. Leave and rejoin now runs in the household check: confirm it on the next run. |
| **Voice Recorder** | Use `ConnectClient.uploadFile` for recordings over 8 MB (needs server 0.12.0, which Declan runs) and take away the "too long for your server" limit; `PlentyExport(name, type, file)` for Export everything past 150 MB; `PlentyLan` now sends any size. |
| **Wallet** | Remove Wallet's own insets code for the Add button (`placeFab` handles it). `PlentyInbound.allowed` in `ReceiveActivity`. Regenerate the README. Rethink one thing: turning on "Keep ID cards on this phone only" on one phone makes the other phones move their copy to the recycle bin; a phone with the setting off should keep its own copy. |
