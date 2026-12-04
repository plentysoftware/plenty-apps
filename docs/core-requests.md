# Core requests from the app chats (round of 4 Dec 2026)

Every request the app chats sent to Core, and where it stands. Done means it's in plenty-apps main (shared code and
tools) or in a released Plenty Connect.

## Decisions from Declan

- **Contacts (Talk 11):** every app that has contacts (Talk, Phone, Contacts) keeps sending them, so nobody misses
  a feature whichever apps they use. The server and web page may hold a contact once per app for now; tidying or
  merging the copies comes later.
- **Releases that touch data (Talk, shared-0.11.md section 5):** they don't wait for Declan. They go out straight away
  as testing releases, after the household check passes in debug and release.

## Done

| From | Request | Where |
|---|---|---|
| Voice Recorder 1 | Big files up to 4 GB, in pieces, resumable; `413 too-big` instead of a dropped connection | Connect 0.12.0, plenty-apps `uploadFile`/`downloadFile` |
| Voice Recorder 2, Recipes 5 | Move your data, Export everything, Import and Send nearby at any size | plenty-apps f57ddd0 |
| Voice Recorder 3, Recipes 2, Music 7, Clock 2 | screens.py: swipes and areas from the real screen size; Back again only if needed; Wait on "isn't responding" | plenty-apps |
| Voice Recorder 4, Recipes 4, Files 2 | Test household: recordings with a real file, meal plan, Files settings; `files: ['settings']` | plenty-apps |
| Voice Recorder 5 | Notification settings row icon | plenty-apps |
| Voice Recorder (ids) | shared-0.11.md section 1 no longer lists recordings to move | plenty-apps |
| All chats | "Reinstall: 2 devices" false alarm (seeded phones left out, sorted by added) | plenty-apps |
| All chats | "No Plenty Connect page" (scrolls to the clickable row) | plenty-apps |
| Calculator 1 | Nearby and scan rows hidden without INTERNET | plenty-apps |
| Calculator 2 | Import never reads a picked file whole | plenty-apps |
| Calculator 3, Notes 2, Files 3, Recipes 3, Music 6, Talk 6 | Screen variants (large text, small phone, tablet, sideways, dim dark) in the shared screens.yml; clickable-only find | plenty-apps |
| Files 3 | All files access and a screen-lock PIN in the check (`PLENTY_SCREEN_PIN`) | plenty-apps |
| Notes 3 | Help in an already-open browser counts as opened | plenty-apps |
| Wallet 3 | `placeFab` handles insets | plenty-apps |
| Files 1, Recipes 6 | Dialog Cancel buttons: clear with a ripple | plenty-apps |
| Files 4 | Shared "this phone only" settings filter | plenty-apps |
| Maps 1 | `ConnectSync.ready` | plenty-apps |
| Maps 2 | Household and screens with the Plenty Connect app joined first | plenty-apps |
| To Do 3, Talk 10 | Welcome pages: dark status bar icons on light pages | plenty-apps |
| Music 1–4 | Song finds: get, remove, cover, deleted with the person, in the download | Connect 0.12.0 |
| Calendar 3 | All-day days read in the record's time zone | Connect 0.12.0 |
| Clock 3 | tidy-duplicates: Clock's timers and cities by content | Connect tools |
| To Do 4 | Pushes don't start Actions: a false alarm (runs were queued) | — |

## In progress (Core)

| From | Request |
|---|---|
| Talk 1 | ConnectRestore: a source is only done when nothing failed; failed records are tried again |
| Talk 4 | Test household: a call and a text for Talk; seeds for the phone, messages and contacts app keys |
| Talk 5 | Shared household.yml: a `name` input for repos with several apps |
| Talk 7 | Phone: "Disconnect this app" not found on the Plenty Connect page |
| Talk 8 | The Plenty Connect app's Join sometimes takes over 30 s in the check |
| Talk 9 | Security sweep of every app: exported activities taking file paths, root-path or external-path in FileProvider paths, ACTION_CALL without CALL_PHONE, SEND taking the app's own content:// |
| Files (optional) | `Inbound.kt` and `ZipPaths.kt` as shared helpers |
| Calculator 4, Wallet 4, Clock 4, Voice Recorder 6 | Store, README and website wording (plenty-fdroid `tools/apps.py`) |
| Notes 4 | Brief correction: Notes has no per-note lock |
| Calendar 4 | Check the duplicate "Local calendar" is gone once Declan's phone has run restore |
| Phase 3 | Same-style READMEs and release pages; consistency check across the apps |

## Waiting on Declan

- Update the Plenty Connect server and app to 0.12.0.
- Delete the leftover branches (commands in the core chat).
- Tell Maps "app chats can start".
- Wallet: do ID cards sync privately (as now) or never leave the phone?
- Notes: a lock on single notes, or not?
- Files: does he still have the missing Files patch from another chat?
- Clock: go or no for alarms after a restart before unlock (may need shared code that runs before unlock), and "next calendar event at the top".
- Recipes: the 0.3.1 follow-up list; go or no for a tablet layout and keeping a scan going if Android closes the app.
- Restock 1.0.0 (then Core does Restock 1.0.1).
