# Shared code for Plenty Connect 0.11: what each app does

Everything here is in `plenty-apps` from commit `922a7a9` on. Point your app at it with `tools/bump_shared.sh` (or
`git -C plenty-apps checkout <commit>` and commit the submodule). Plenty Connect 0.11.0 (server and app) is needed for
restoring; older servers ignore it.

## 1. Your own things come back: ConnectRestore (every app that syncs its own things)

A reinstall, the new app ID or a new phone used to lose your own things: records are named
`<device id, 12 characters>.<the phone's own id>`, a reinstall numbers its things from 1 again, and the server gave a
reinstall the old install's device. Now each install has its own id (`Connect.install`, kept out of Android backups),
the server gives a new install its own device and marks the old one replaced, and `ConnectRestore` takes the old
install's (or an old phone's) things back.

What your app does:

1. Implement `ConnectRestore.App`:
   - `collections`: your collections, parents first (`listOf("calendars", "events")`).
   - `isHere(change, localId)`: is the record named with this install's own prefix on the phone already? (Only asked
     for those: a reinstall that joined a 0.10 server got the old install's device.)
   - `restore(change)`: make the thing again on the phone and return its local id (what `ConnectPush.push` is given as
     the map key). Return an existing local id for the same thing made at first start (the default "Local calendar")
     and the two merge. A child's parent reference (`calendar`, `listId`, `folder`, `group`, `recipe`) already names
     the parent's **new** record id: `ConnectRestore.localIdOf(client, id)` gives its local id. Return null to skip.
   - `discard(change, localId)`: the move was refused (another phone took it first): delete what `restore` made.
   - **Never make a duplicate.** A reinstall usually sends everything again before it restores (contacts and
     calendars live in Android's own storage and survive an uninstall). So `restore` must first look for the same
     thing already on the phone and return *its* local id: a contact by name and phone numbers, a calendar by name,
     a place by name and position, a note by its path, an alarm by time and label. Only make a new one when nothing
     matches. Declan's server today: 321 contacts from the old Talk that are exact copies of the new Talk's.
   - **Never delete or overwrite on the phone or the server** in `restore`. It only adds or merges.
2. Call `ConnectRestore.run(context, client, yourApp)` at the start of every sync, before sending anything. It does
   nothing unless there's something to take back, and runs once per old install or phone.
3. Stop skipping your own records from other prefixes in your pull (Maps: `if (!lid.startsWith(prefix)) continue`;
   Calendar: `if (mine && ch.id.startsWith(pre)) continue` with `ownLocal`). Records from an old install are moved by
   `ConnectRestore`; records from a phone of yours that's still on the server are that phone's, shown as now.
4. Leaving: nothing to do (`ConnectFamilyProvider.forget` resets it).

Collections: Calendar `calendars, events`; Notes `notes`; Maps `places, tracks`; Wallet `wallet`; Recipes
`recipes, mealplan`; Talk `contacts, calls, messages` (Talk already restores calls and texts its own way: use
ConnectRestore for contacts at least).

Apps whose record ids are random (the same on every phone and install, not `<device>.<local id>`) get everything
back through the normal pull, and ConnectRestore only moves what an old install named with a device prefix:
- **Voice Recorder** (`recordings`): nothing to move. Its `isHere` is always true and `restore` returns null.
  Making a recording again under a prefixed id would make a second copy.
- **Clock** (`alarms`) and **To Do** (`todo`): random ids; ConnectRestore only moves old prefixed records.

## 2. "Use Plenty Connect?" in first-time setup (every app: nothing to do)

When another Plenty app (or the Plenty Connect app) on the phone is joined, the first question after the privacy
promise is "Use Plenty Connect?". Yes joins, runs your registered sync (`ConnectSync.register`) and opens the app.
Make sure `ConnectSync.register` runs before `PlentyWelcome.maybeShow` (in `Application.onCreate` or before it in your
main screen's `onCreate`), and that your sync calls `ConnectRestore.run`, so everything comes down then.
`PlentyWelcome.connectKinds` shows as tick boxes on that page.

## 3. One settings order (every app)

`SharedPages.main` now makes the main page in a fixed order: search, your sections, Look and feel, Notifications,
Plenty Connect, Backups and moving, Privacy and security, Help and About. A debug build whose main page isn't made by
`SharedPages.main` stops with an error. New parameters:

- `notificationRows`: your notification settings (reminders, sounds). Android's notification settings for the app are
  added after them; `notifications = false` if the app has none.
- `connectRows`: rows for the Plenty Connect section after the Plenty Connect page (accounts that sync through other
  apps, like DAVx⁵).
- `backupRows`: your backups (automatic backups, backup folder), after Your data.
- `privacyRows`: extra rows on the main page's Privacy and security section.
- `syncRows` still works (it goes in the Plenty Connect section) but split it into `connectRows` and `backupRows`.

Move notification rows out of your own sections into `notificationRows`, and backup rows into `backupRows`.

## 4. Crash note (every app: nothing to do)

After a crash, the next start says "<App> closed unexpectedly" and offers Copy details (stack trace, app and Android
version, phone). Stored on the phone only. It starts by itself (androidx Startup).

## 5. Before releasing anything that touches your data

After the move on 4 Dec: any release that changes how an app sends, pulls, restores or deletes data is tested on
data shaped like Declan's first (old installs, duplicates, a reinstall that kept its device), and its household
check (debug and release) must show no scenario problems. It still goes out straight away when it's ready. Say in
the release note what it does to data already on the phone and the server.

**It doesn't wait for Declan's OK** (he confirmed on 4 Dec): testing releases go out as soon as they're ready and
the checks above pass. A household-check problem that is the test tool's fault (a false alarm Core has confirmed)
doesn't hold a release.

## 6. Testing

- `household.yml` now installs and joins the **Plenty Connect app first**, the app joins through "Use Plenty
  Connect?", and it runs for **debug and release** (R8 on). Release builds are signed with a throwaway key in CI.
  If your release task or folder differs, pass `release-build` and `release-apk`; to run one only, `variants: '["debug"]'`.
  Maps: its build takes an hour, so pass `variants: '["release"]'` (the release build is what crashed).
- After the screens it runs the **scenarios** and checks them on the server: Declan's old phone's things came back,
  uninstall and install again (nothing lost or doubled, the old install replaced), leave and join again (same
  device), and Declan's work phone's things stay its own. Problems are listed at the top of
  `household/latest.md` and `household-release/latest.md` on your repo's `ci-results` branch.
- Until your app calls `ConnectRestore`, the "didn't come back" problems are expected.

## 7. Big files: uploads in pieces (shared code from fdc6e1c on, Plenty Connect 0.12)

- `ConnectClient.uploadFile(file, type, onProgress)`: any size. Up to 8 MiB it's one request; bigger goes in 4 MiB
  pieces (`POST /api/v1/uploads`, `PUT /api/v1/uploads/<id>?offset=`, `GET` to ask how far it got). A dropped
  connection loses at most one piece; calling it again with the same file carries on (the server keeps an
  unfinished upload for a week). Returns the hash for the record. Throws `ConnectException("old-server")` for a
  file over 8 MiB on a server older than 0.12: say "update your server to send this one".
- `ConnectClient.downloadFile(hash, dest, onProgress)`: any size, in parts, carrying on from `dest.part`, checked
  against the hash before it becomes `dest`.
- Over its limit the server now answers `413 too-big` (ConnectException code "too-big", status 413), never a dropped
  connection, so a sync can tell "too big" from "can't reach the server".
- Call both from a background thread (a sync, a worker).

## 8. Move your data and Export everything, any size (shared code from this commit on)

Nothing in Move your data, Export everything, Import or Send to a phone nearby holds a whole file in memory any more:
files are copied in and out a piece at a time through the app's cache (`PlentyFiles.temp`, swept after a day).

- **Exporting something big** (recordings): make the file in `PlentyFiles.temp(context)` and return
  `PlentyExport(name, type, file)`. Small apps keep returning `PlentyExport(name, type, bytes)`: nothing to change.
- **Importing something big:** override `importFile(context, file, name)` and read the file a piece at a time.
  Without it, `importFile` reads the file whole (up to 200 MB) and calls your `import(context, bytes, name)` as before.
  The file is the shared code's own copy: read it, don't keep it.
- **Password-locked files** over 64 MB use a new kind ("PLNTYLK2", locked a piece at a time). Smaller ones stay the
  old kind, so older app versions can still open them. Every version from this commit opens both.
- **Send to a phone nearby** sends files over 64 MB a piece at a time too. Both phones need this shared code for those;
  smaller files work with older versions.
- `PlentyProtect.openOutput` (apps that write their own export) now works from a file too, so any size is fine.

## 9. Another round of shared fixes (4 Dec, after Talk's handover)

- **ConnectRestore tries again.** A source (an old install or phone) is only marked done when everything from it came
  back. If the app's `restore` threw, or the server refused a move, or the server couldn't be reached part way, that
  source is looked at again at the next sync (up to 5 times). Nothing to change in apps: keep `restore` matching what's
  already on the phone, so a second try never doubles anything.
- **Links from other apps:** `org.plentysoftware.security.PlentyInbound.allowed(context, uri)` refuses file:// links
  into the app's own storage and content:// links to its own providers; `allowedPath(context, path)` for paths in
  extras. Use it in every exported door that takes a link or a path (Share, Open with, VIEW). `PlentyZip.target(folder,
  name)` gives where a zip entry may go, or null for a "zip slip". (Files keeps its own fuller `Inbound`.)
- **FileProvider paths:** only the folders the app really shares (cache folders). No `root-path`, `external-path` or
  `files-path path="."` unless the app is a file manager.
- **Contacts (Declan's decision):** Talk, Phone and Contacts each keep sending the phone's contacts, so nobody misses a
  feature whichever of the apps they use. The server may hold a contact once per app for now; Core will tidy or merge
  those later. Don't stop sending to work around it.
- **Household check:**
  - The shared `household.yml` takes a `name` input (results go to ci-results `<name>/` and `<name>-release/`): repos with
    several apps call it once per app.
  - The test household has a contact, a call and a text from Declan's old phone and work phone, for `talk` and for
    `contacts`, `phone` and `messages` on their own.
  - Apps that can be the phone's texting or calling app are made it after installing, so text restore runs.
  - The Plenty Connect app gets up to 2 minutes to join; a missing "Disconnect this app" now says whether the app
    wasn't joined, with a picture of the page.

## 10. Third round (4 Dec, evening)

- **`ConnectSync.ready` backs off.** While an app isn't ready, the sync tries again after 30 s, 1, 2, 4, 8 and 16 minutes,
  then leaves it to the next background sync. An app that is only ready while it's open (Maps) calls
  `ConnectSync.soon(context)` once its data is up. Safe to use in every app now.
- **Your other phones (Declan's decision):** two phones on the same account sync everything between them, Maps
  included: each phone shows the other's places, lists, notes and so on, and edits on either reach both. The thing stays
  the other phone's record (its id doesn't change hands); it's shown and edited, not taken over. Someone who wants a
  phone kept apart (a work phone) joins it as a separate person. Say so in the app's Plenty Connect help text.
- **Shared screens workflow:** new inputs `name` (results folder, for repos with several apps), `release: true` (a
  release build with R8, signed with a throwaway key) and `seed` (a script in your repo that adds test data after
  first open, with adb on hand and `PLENTY_PKG` set, so grids and detail screens are drawn with something in them).
- **Screen check:** only crashes of the app's own process count (not uiautomator's); a browser already open counts as
  opened when sideways too.
- **Old results folders:** set `CI_RESULTS_REMOVE: "old-folder other-folder"` on the publish step once to remove them.
- **Sideways phones:** on a short screen (under 480 dp tall) the shared top bar is slimmer, the bottom bar shows icons
  only (names still read out), and settings pages get a slim header row instead of the big card. Check your own
  screens on the sideways variant: anything of your own that's tall (big headers, cards) should shrink the same way;
  `PlentyUi.isShort(context)` tells you.
- **True black** is the default dark, so the normal dark pass is true black; `dim-dark` checks dark without it (through
  the check switch, which works in release builds too).
- **Dialogs:** Cancel and Not now are clear buttons with a ripple since d90fff6 (not a black pill).
