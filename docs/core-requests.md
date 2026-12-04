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

## Done in the second round (plenty-apps 38297ac, plenty-fdroid c818b16)

| From | Request | Where |
|---|---|---|
| Talk 1 | ConnectRestore: a source is only done when nothing failed; tried again up to 5 syncs | plenty-apps |
| Talk 4 | Test household: a contact, a call and a text for talk, contacts, phone and messages | plenty-apps |
| Talk 5 | Shared household.yml `name` input | plenty-apps |
| Talk 7 | A missing "Disconnect this app" now says whether the app wasn't joined, with a picture | plenty-apps |
| Talk 8 | The Plenty Connect app gets up to 2 minutes to join | plenty-apps |
| Talk 9 (shared part) | `PlentyInbound` and `PlentyZip`; Move your data refuses links into the app's own files | plenty-apps |
| Files (optional) | Inbound and ZipPaths as shared helpers | plenty-apps |
| Calculator 4, Wallet 4, Clock 4, Voice Recorder 6 | Store and website wording (Clock's "next calendar event" taken out: it isn't there yet) | plenty-fdroid, plentysoftware.org |
| Phase 3 | READMEs: already the same in every app; only the four apps' wording changes (their chats regenerate them) | plenty-fdroid |

Checked: To Do's household (debug and release) on the new tools found no problems, with leave and rejoin run for real.

## Handed to the app chats

| App | What |
|---|---|
| Calendar | `provider_paths.xml` has `root-path /storage/` and `external-path .`: keep only the cache folder it shares |
| Maps | `file_paths.xml` has `external-path .` and `files-path .`: keep only what it shares. Its share/open handlers take file:// and its own content:// links: check with `PlentyInbound.allowed`. Own places after a reinstall (ConnectRestore) |
| Wallet | `ReceiveActivity` takes any link: check with `PlentyInbound.allowed` |
| Files | `root-path` stays (a file manager), guarded by its Inbound |
| Calculator, Clock, Voice Recorder, Wallet | Regenerate the README with plenty-fdroid's `tools/make_readmes.py` (new wording) |
| Every app | Shared code to 38297ac or later |
| Notes | The brief's "locked notes" is wrong: Notes has the app lock only (Declan to correct the brief) |

## Still open (Core)

| From | Request |
|---|---|
| Calendar 4 | Check the duplicate "Local calendar" is gone once Declan's phone has run restore (needs his server on 0.12.0) |
| Talk 11 | Later: tidy or merge the per-app copies of contacts on the server |
| Restock | 1.0.1 after Declan pushes 1.0.0 |

## Third round (4 Dec evening)

Done: `ConnectSync.ready` back-off (Maps 1); Maps' decision recorded (full sync between phones on one account, so
Maps 2 is no longer an exception); shared screens workflow `name`, `release` and `seed` (Talk, Recipes 2 and 3); crash
filter (Maps 4); Help sideways (Clock 2); `CI_RESULTS_REMOVE` (Talk); slimmer bars and settings headers sideways (Talk,
Recipes 1); store and README wording for Clock, Wallet and Recipes, and every app's version. Answered: true black is
the default dark (Talk, Calculator); the Cancel button fix (Recipes 4). What each app's next chat starts with is in
`docs/next-round.md`.

Decisions from Declan: Wallet ID cards sync privately, with "on this phone only" (Wallet 0.5.0); no per-note lock in
Notes for now; the Files patch is all in the shared code; Clock's restart-before-unlock and calendar event (Clock
0.4.0); Recipes' tablet layout and kept scans (Recipes 0.3.1); Maps: full sync between phones on one account.

## Waiting on Declan (old list, now done)

- Update the Plenty Connect server and app to 0.12.0.
- Delete the leftover branches (commands in the core chat).
- Tell Maps "app chats can start".
- Wallet: do ID cards sync privately (as now) or never leave the phone?
- Notes: a lock on single notes, or not?
- Files: does he still have the missing Files patch from another chat?
- Clock: go or no for alarms after a restart before unlock (may need shared code that runs before unlock), and "next calendar event at the top".
- Recipes: the 0.3.1 follow-up list; go or no for a tablet layout and keeping a scan going if Android closes the app.
- Restock 1.0.0 (then Core does Restock 1.0.1).
