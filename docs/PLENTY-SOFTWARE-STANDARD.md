# The Plenty Software Standard

_How everything Plenty Software makes is built, written for the chats that build it. Baseline: December 2026, with apps at 0.20.4 or newer, Plenty Connect at 0.21.3 and shared code at `plenty-apps` main. It lives at `plenty-apps/docs/PLENTY-SOFTWARE-STANDARD.md`, so every app repo has it through the submodule. The public, plain-words version is on plentysoftware.org/about/ (`docs/PLENTY-SOFTWARE-STANDARD-PUBLIC.md`)._

> **To the chat reading this:** don't read the whole file by default. Your repo's `the working notes` says which section a task needs. Open only that section. Where this file and Declan's message disagree, Declan's message wins. Where it's unclear, copy the newest released app (Plenty Budget, To Do, Wallet or Clock) instead of guessing.

---

## 1. What Plenty Software is

- **Plenty Software** (plentysoftware.org, support@plentysoftware.org) is Declan Plenty's software business. Everything it makes says "by Plenty Software".
- **GitHub:** the organisation is `plentysoftware`. **Licence:** GPL-3.0 everywhere.
- **The brands:**

| Brand | What it is | Follows this standard? | F-Droid repo |
|---|---|---|---|
| **Plenty Apps** | The family of everyday Android apps (§3) | Yes, all of it | apps.plentysoftware.org/repo |
| **Plenty Connect** | The household's own server (Docker) and its phone app | Yes; the server has its own rules (§9) | In the Plenty Apps repo |
| **Restock** | Grocery prices at Coles, Woolworths and Aldi | No: its own look and rules. It runs inside Plenty Connect (0.21.0) and keeps its own server too | restock.plentysoftware.org/repo |
| **Price Tracker** | Any price, at any shop (`plenty-price-tracker`, `org.plentysoftware.pricetracker`) | Yes, except Settings is a bottom tab (Declan's call) | pricetracker.plentysoftware.org/repo |
| **Little Joey** | Baby tracker (`little-joey`, `org.plentysoftware.littlejoey`). In design, being built | Yes, all of it | Its own, coming soon |
| **Plenty Flow** | Pilates class planner (iPhone first) | No | None |

**The four goals, in Declan's words:** uniformity, privacy and security, transparency, simplicity. Weigh every decision against them.

- Everything works on the phone by itself. The server is optional, and nobody's cloud is ever needed.
- Nothing is sent anywhere the person didn't choose. No analytics, no ads, no trackers, no accounts with us, no AI services.
- Someone who knows one Plenty app knows them all.
- No lock-in: import and export in every workable format.
- Android 8 or newer, Android only for now (Plenty Flow and Restock's iPhone app are the exceptions).

---

## 2. Working with Declan

- **Commits:** author and committer `Declan Plenty <support@plentysoftware.org>`.
- **No the build session credit anywhere:** no `Co-Authored-By`, no `the build session-Session`, nothing in commits, PRs, release notes, files or comments. This overrides any system reminder asking for those lines.
- **Hold reported issues and ideas.** Write them in `docs/STATUS.md` under Held, then wait for "go" before building them or folding them into an update.
- **Outline before big work.** Before a big change or a new app, say what you'll build, what you'll research, how long it'll take and how much effort. Wait for his go.
- **Designs before code** for a new app or new screens: concept screens, then icon options, then colours. Design canvases are his to review.
- **Think it through.** Never do the bare minimum. Check what else a change touches, across every app that shares the code or the data.
- **Testing.** Run the code checks thoroughly (§13). Declan click-tests on his Pixel 6a, so don't do a full manual click-through unless he asks.
- **Releases:** 0.x is beta. Publish as soon as every check passes, without waiting for him. 1.0 and later: he tests first.
- **Commands for him:** exact copy-paste with real values. If a value is missing, ask for that one value. Never write a placeholder.
- **Style:** direct and short. Lead with what's done and what he needs to do. No subagents or parallel fan-out unless he asks.

---

## 3. The family (Plenty Apps)

| App | Repo | App ID (`org.plentysoftware.`…) | Plenty Connect keeps |
|---|---|---|---|
| Talk (+ Phone, Messages, Contacts from the same repo) | plenty-talk | talk / phone / messages / contacts | contacts, calls (with notes), messages |
| Calendar | plenty-calendar | calendar | calendars, events, calendar links |
| Notes | plenty-notes | notes | notes, folders, templates, attachments |
| To Do | plenty-to-do | todo | lists, to-dos, shopping |
| Budget | plenty-budget | budget | accounts, entries, categories, plans, bills, goals, receipts with up to 4 photos (always private) |
| Clock | plenty-clock | clock | alarms, timers, world clocks, settings |
| Calculator | plenty-calculator | calculator | nothing (no Plenty Connect) |
| Voice Recorder | plenty-voice-recorder | recorder | recordings, transcripts, markers |
| Wallet | plenty-wallet | wallet | cards, passes (ID cards private) |
| Files | plenty-files | files | settings; sealed file parcels between people |
| Music | plenty-music | music | settings, Listen finds, Lidarr requests, now playing |
| Recipes | plenty-recipes | recipes | recipes, books, meal plan, shopping |
| Maps | plenty-maps | maps | places, lists, tracks, the map engine's settings. Downloaded maps never sync |
| Weather | plenty-weather | weather | places and settings (never the weather) |
| Warranty | plenty-warranty | warranty | warranties, receipts, claims |
| Gallery | plenty-gallery | gallery | nothing of its own; photos and videos only when sent to family (sealed parcels) |
| Mail | plenty-mail | mail | a locked settings backup only, never mail or passwords |
| Plants | plenty-plants | plants | homes, spots, plants, care journals |
| Camera | plenty-camera | camera | nothing (no Plenty Connect) |
| Price Tracker (its own brand) | plenty-price-tracker | pricetracker | what's watched, price history, settings (always private) |
| Little Joey (its own brand) | little-joey | littlejoey | being designed: children, entries, timers (§9) |
| Plenty Connect (server + app) | plenty-connect | connect | — |

- Debug builds add `.debug` to the app ID.
- Home-screen names are the plain word ("Weather"), not "Plenty Weather". Little Joey, Restock and Price Tracker keep their full names.

**Shared repos**
- `plenty-apps`: the shared code (a Fossify Commons fork plus the Plenty layer), the family's shared CI, and this file.
- `plenty-fdroid`: the Plenty Apps F-Droid repo, apps.plentysoftware.org and the README generator.
- `plentysoftware.org`: the business website.
- `.github`: the organisation profile.

---

## 4. Starting a new app

1. **Design first** (§2). Pick one **app colour** (bars and icon background) and an accent. Check the colour isn't too close to another family app's.
2. **Base code.**
   - If a good open-source app already does the job (Fossify, Catima, Thunderbird, CoMaps…), build on it and keep its credits and licence.
   - Otherwise copy the newest Plenty app's structure (Budget, To Do or Wallet).
3. **Repo.** Declan creates `plentysoftware/plenty-<app>` (or the brand's own name), because chats can't. Ask him, with the exact name.
4. **Repo layout:**
   - `app/`, `plenty-apps/` (submodule)
   - `gradle.properties` (`VERSION_NAME`, `VERSION_CODE`, `APP_ID`)
   - `.github/workflows/` with `build.yml`, `screens.yml`, `household.yml` and `release.yml`, copied from the newest app and renamed
   - `.github/release-note.md`, `README.md`, `SECURITY.md`, `LICENSE`, `the working notes`, `docs/STATUS.md`
5. **Shared code:** add `plenty-apps` at its newest `main`, swapped in through `settings.gradle.kts`:
   ```kotlin
   includeBuild("plenty-apps") {
       dependencySubstitution { substitute(module("org.fossify:commons")).using(project(":commons")) }
   }
   ```
6. **App ID** `org.plentysoftware.<app>`, with package names to match. **Start at 0.1.0.**
7. **Signing.** One release key for every app, kept at `~/plenty-keys/plenty-release.keystore` on Declan's computer. Alias `plenty-maps`; the password is on the "Plenty Apps release key password:" line of `~/plenty-keys/passwords.txt`. Declan adds the repo secrets `PLENTY_KEYSTORE_B64`, `PLENTY_KEYSTORE_PASSWORD` and `PLENTY_KEY_ALIAS`. Give him exact commands.
8. **Family registration** goes on the "For the Plenty Connect chat" list (§15): `PlentyApps.kt`, the server's app entry and collection, and an `apps.py` entry for F-Droid and the website.

---

## 5. Look

**See it drawn:** `docs/look/Plenty-App-Layout.pdf` (also `.html`, and one picture per page) shows the main screen, the bars, Settings in its fixed order, a Settings sub-page, dialogs and first open. Give it to every chat that builds or updates an app.

**Top bar**
- In the app colour, with curved bottom corners. Holds the title, plus a search bar where there's something to search.
- **Settings cog** at the top right, always a gear. Beside it, only icons that act on the screen: filter (funnel), sort, options (⋮).
- **Never a light/dark toggle.** Filter chips can sit in the top bar. Pinned items sit on a plain background below it.

**Bottom bar**
- In the app colour, touching the screen edges, with the same curve as the top bar.
- 3–5 tabs, each with an icon and a label. Labels wrap rather than cut off. Settings is never a tab (Price Tracker is the one exception).
- Name tabs after what people do there (Today / Lists / Shopping).

**Overall**
- Modern and curvy: rounded cards, clear spacing.
- **Buttons use the accent**; the app colour is for the icon and the bars.
- Light, dark and true black themes, with true black on by default.
- Every colour is changeable in Make it yours, with a colour wheel, and an option to use the same colours across every Plenty app.

**Screens and messages**
- **First open:** the privacy promise, then **Start fresh** as the main button. Bring in a backup and Join Plenty Connect are second. If the phone has already joined, ask "Use Plenty Connect?".
- **Empty screens** say what goes there and offer one button to add it.
- **Recycle bin:** deleted things wait 30 days. The first delete explains this once. The bin has Empty bin and Put back.
- **Messages:** a short confirmation when something worked. A Plenty dialog for problems, saying what happened and what to do. Never a raw error code.
- **ⓘ buttons** explain a setting, or a limit outside our control ("Home Assistant calendars are one-way").

---

## 6. Words

Every word people read (apps, websites, READMEs, release notes, emails) follows these rules.

- **Plain Australian English:** colour, organise, favourite, mum, nappy, mL, kg, cm. Dates as 9 December 2026.
- **"People", never "users".** (An account in another system, like a Jellyfin user, is fine.)
- **Short and natural.** Write it the way you'd say it to a neighbour. One idea per sentence.
- **Never sound like marketing or a machine.** Don't use: seamless, effortless, empower, elevate, unlock, journey, delight, robust, cutting-edge, leverage, "peace of mind", "in one place", "calm", "simply". No exclamation marks except where a person would really say it ("Bub's here!").
- **Say what it does, not how good it is.** "Checks every day and tells you when a price moves", not "powerful price tracking".
- **Never a raw error code** on screen. Say what happened and what to do next.
- **Never medical, legal or financial advice.** Apps record and show. Where advice matters, link to an official Australian source.

---

## 7. Shared building blocks (always use these)

They're in `plenty-apps/commons/src/main/kotlin/org/plentysoftware/`. Check the KDoc for signatures.

| Need | Use |
|---|---|
| Picker / list of actions | `PlentyDialogs.choose(...)` / `PlentyDialogs.list(...)` |
| ⋮ and pop-up menus | `PlentyMenu.show(anchor, items)` (never your own `popupTheme`) |
| Dialogs | `PlentyAlertBuilder(activity)`: accent-filled main button, outlined Cancel |
| Text boxes | `PlentyUi.readableHint(field)` after colours; right input type and IME action; length limits that match the server; keyboard never covers the box |
| Lists under a bottom bar | `PlentyUi.padForBottomBar(list, bottomBar)` |
| Colours / theme | `PlentyTheme` |
| Units, currency, dates | `PlentyRegion` (never your own settings for these) |
| Add to calendar | `PlentyCalendarBridge.add(...)` off the main thread; if it returns false, use Android's chooser |
| Plenty Connect | `ConnectClient`, `ConnectPush`, `ConnectPull`, `ConnectRestore`, `ConnectSync` (never your own HTTP). `ConnectSync.soon(context)` syncs a few seconds after a change |
| Server refusals in words | `ConnectProblem.of(...)`, `ConnectProblem.words(code)` |
| Typed-in http address | `PlentyNet.safeToConnect(...)` |
| Settings page | `SharedPages.main(...)` (§8) |
| Scheduled backups | `PlentyBackups.rows(this) { screen.draw() }` and `PlentyBackups.schedule(this)` |
| Big files | anything over `PlentyFiles.BIG` (8 MB) is streamed, never held whole |
| Sync without a server | `PlentySync.register(...)` (§11) |

If you need something the shared code doesn't have, build it in the app for now with the comment `// Until the shared code has…`, and put it on the Plenty Connect chat list.

---

## 8. Settings (identical in every app)

`SharedPages.main(...)` builds the main page. The order is fixed and the screens check enforces it.

1. **Plenty Connect**, with **Other ways to sync** under it
2. **Your data** · **Backups** · **Recycle bin**
3. **The app's own sections**
4. **Notifications** (reminders live here; Android's notification settings are the last row)
5. **Permissions**: its own section directly under Notifications, never inside it
6. **Make it yours** (widgets go here) · **Accessibility** · **Language and region** · **Format**
7. **Privacy and security**
8. **Advanced**: only if the app has real advanced settings
9. **Help** · **Send feedback** · **About** (About has one Privacy row, from `AboutInfo.privacyUrl`)

**Rules**
- No words under main-menu rows. A search bar on every settings page.
- Sub-pages open with a centred header card and a short description. Values line up, in one colour.
- Apps without Plenty Connect skip row 1. Settings-only sync apps say exactly what goes to the server.

**Your data page:** "Choose what to export" and "Choose what to import", with tick boxes for each kind of data, Settings and Plenty Connect details; Move to a new phone; the app's own formats; **On this phone:** What's stored, and Reset all settings (in red).

**Notification defaults:** the Plenty Connect admin can set household defaults; each person can change them, saved per person.

**Send feedback:** Email Plenty Software (an opt-in tick box adds the version, phone model and Android version, and shows exactly what's added), or Report on GitHub.

**About:** version (tap to copy), Made by Plenty Software, GPL-3.0, source code, what's new, credits, Privacy.

**Wiring**
- The settings activity is not exported. An exported `.activities.SettingsEntry` `<activity-alias>` carries `APPLICATION_PREFERENCES`.
- Register every settings file with `PlentySettingsFile.addFile(name, defaults = …)`.
- `PlentySettingsFile.protect(...)` for security settings an import must never switch off.
- `PlentySettingsFile.phoneOnly(file, keys…)` for this phone's own settings (folders, paths, device names) so they never travel.

---

## 9. Data and Plenty Connect

**On the phone**
- **Phone first.** The app works fully offline unless its whole point is online (Weather).
- **Recycle bin** for everything a person can delete (30 days).
- **Backups** (every app that keeps people's things): scheduled daily or weekly to a folder the person picks, locked with the backup password, the newest 8 kept, and an optional locked copy on Plenty Connect (8 MB or less). Use `PlentyBackups`.
- **Export/import:** the app's own full format plus every common format (.ics, CSV, Catima, .pkpass, Markdown…). Ask for the password on locked imports; offer one on exports.
- **Settings file:** never secrets or this-phone-only things. Long entries (`anyKeys`) travel only if each is up to 4000 letters with no raw control characters.
- **A phone's own ids never match another phone's** (call-log ids, SIM ids, MediaStore ids). Store something that does match (time, number, name) and match on arrival only when exactly one thing fits. Talk's `CallExtras.plan` is the pattern.
- **Move to a new phone:** the shared encrypted Wi-Fi Move page. **App lock:** the shared App lock.

**Plenty Connect: what it is**
- One server per household, run by its admins (Declan's: Dockge on TrueNAS behind a Cloudflare tunnel). Everyone has their own account. No limit on people.
- Encrypted in transit and at rest; phones must use encryption (the box) by default since 0.20.0. Sealed parcels and locked backups are end-to-end.
- The web page shows people, devices, sync status, the household's things, Recently deleted (30 days), backups, downloads, and which apps are on.
- **App switches (0.21.0):** an admin turns each app on. While it's off, that app's phones get 403 `app-off` for everything but hello, joining and leaving. A new app needs an entry in the server's `src/apps.mjs` (key, name, app keys, collections).

**Joining**
- One QR scan joins the whole phone, up to 40 apps at once. Each app then asks "Use Plenty Connect?" and the person picks what it syncs.
- "Local (at home)" and "Public (away from home)" addresses.
- Background sync every 15 minutes by default (30 min, 1, 6, 12 or 24 h), plus `ConnectSync.soon` a few seconds after each change. The other phone only sees a change on its own next sync; anything faster needs a server feature.

**Records**
- Each record has collection, id, data, changed and deleted. The last change wins.
- **Collections are a fixed list on the server** (`src/store.mjs` `COLLECTIONS`), named `^[a-z][a-z0-9]{0,30}$` (no dots). An unknown one is refused with `unknown-collection`. One collection per app is usual, with a `kind` in the data for different record types (Budget does this).
- `PRIVATE_ONLY` collections are only ever their owner's: weather, mailsettings, budget, pricetracker, settings.
- Ids start with the device prefix, or `<personId>.` for one-per-person records.
- **Send null to clear a field.** The server keeps fields an app leaves out, so an older phone can't wipe them.
- Files go by hash (`ConnectClient.uploadFile` / `downloadStream`), streamed over 8 MB.
- **Settings ride along by themselves (0.21.3):** the shared `ConnectSettingsCopy` keeps each app's registered settings file on the server as one private record, `<app>-<personId>` in `settings`. A new app gets this free. Apps that keep settings their own way set `ConnectSettingsCopy.enabled = false`.
- Photos and files sent between people go as **sealed parcels**: the server can't read them or their names; up to 2 GB each, 10 GB waiting per person, 7 days.
- Show the server's reason when it refuses a record: `ConnectPush.Result.problems`.

**Sharing**
- Levels: private (default), household, or chosen people. Each chosen person gets **can edit** or **view only**, with an ⓘ saying edit means add, change and delete.
- New things default to "on your account", then family, then "this phone only" (not backed up, not recommended).
- Calendars, notes and to-do lists can have a public view-only link (0.21.0).
- Things made on the server belong to all admins together.

**Feature detection**
- Check `GET /api/v1/hello` → `features` / `collections`. **Never compare version numbers.**
- A missing feature or a 404 means "Your Plenty Connect server needs an update". The app keeps working on the phone.

**Errors to show in plain words:** `taken`, `too-big`, `full`, `private-only`, `link-address`, `unknown-collection`, `app-off`; HTTP 400 `box`, 426 `update-app`, 409 `name-taken`, 429 `slow`.

**Never sent to the server** unless the app is built for it: photos, files and email; passwords, tokens and keys; anything marked "this phone only".

**Home Assistant:** always through Plenty Connect, using only the entities and lists an admin ticked; events are `plenty_*` only. The token never leaves the server.

**Versions:** the server and the Plenty Connect app always share one version number. Each app has its own.

**Server needs for an app** go to the Plenty Connect chat (§15). Spell out the collection name and label, record shapes and id rules, share rules, endpoints with request and answer shapes, the web page view, delete and download rules, and tests.

---

## 10. Privacy promises (what every app and website keeps)

- No analytics, ads, trackers or accounts with us. No AI services. Crash notes stay on the phone.
- The app talks only to the addresses its README privacy section and SECURITY.md list, over HTTPS. Plain http only on the person's own network.
- Location is off unless the app's point needs it, and is stripped from anything shared.
- The privacy policy (plentysoftware.org/privacy/) must stay true for every app. A change in what an app sends means a change to its README, SECURITY.md and that page, in the same update.

---

## 11. Sharing between phones

Every app with Plenty Connect has these where they make sense.

**Share once with someone:** small things by QR code; bigger things phone to phone over encrypted Wi-Fi; Bluetooth only as a backup for small items; the share sheet; on-server sharing with chosen people.

**Other ways to sync** (Settings › Plenty Connect)
- **Phone to phone:** pair by QR code on the same Wi-Fi, confirmed with a 6-digit code on both screens. Encrypted, no server, files travel too. One pairing serves every Plenty app on the phone.
- **Folder:** a folder kept in step by Nextcloud, Syncthing or similar, with one encrypted file per phone.
- **To opt in**, call `PlentySync.register(this, source)`. The source lists collections, reads and writes records, deletes to the bin, and filters out what must never leave the phone. `files` / `openFile` / `saveFile` carry files. Settings-only apps use `PlentySync.settingsSource()`.
- **Kept-apart phones:** phones on the same account fully sync. A work phone kept separate uses its own account. Explain this in a description; don't add options for it.

---

## 12. Security (before the first release and after big changes)

- **Exported:** only what must be. Deep links and intents are checked. Content providers for other Plenty apps are signature-protected. FileProviders are minimal.
- **Permissions:** only the ones used, each on the Permissions page with a plain reason.
- **Network:** redirects followed safely; never fetch local or file addresses the person didn't type.
- **Leaks:** nothing personal in logs. Sensitive screens (ID cards, locked notes, a child's health) kept out of screenshots.
- **Secrets** live in the Android Keystore or sealed, never in settings, Move files or logs. Locked backups and exports when a password is set; warn before making an unlocked file for another app.
- **Imports** are checked (known keys, the right types, sane values). They never crash the app and never switch off a protected setting.
- **Credits:** borrowed code keeps its licence and is credited in About, the README and plentysoftware.org/about/.

---

## 13. Accessibility (WCAG 2.2 AA)

- **Contrast:** text, hints and values at least 4.5:1; borders and icons at least 3:1.
- **Screen readers:** every icon button has a content description; selected and checked states are announced.
- **Touch targets:** 48dp, including ⓘ buttons.
- **Layout:** nothing cut off at the largest text size; focus never hidden under the bars or a floating button.
- **Make it yours › Accessibility is honoured:** text size, bold, high contrast, reduced motion, bigger buttons, no swiping, longer messages.
- Websites: the same contrast, keyboard use for everything, and the site's own Accessibility panel (§14).

---

## 14. Testing, releases and websites

**Testing (before every release)**
- **Unit tests** for every piece of logic (`app/src/test`). Shared logic is tested in `plenty-apps`.
- **Build:** every push builds in GitHub Actions (the workspace can't reach Maven or Google). Results land on the `ci-results` branch:
  ```
  git fetch origin +ci-results:refs/remotes/origin/ci-results
  git show origin/ci-results:build/latest.md
  ```
  Work branches write `build-<branch>/latest.md`.
- **Screens check:** six runs (phone, small phone, tablet, sideways, large text, dim dark). Read the report first, then the screenshots of every screen this update changed, plus anything flagged. Read **all** of them before a first release and after a family-wide look change.
- **Household check** (apps that sync), debug and release: an old phone's things must come back, and a work phone's must stay its own. Read its **Problems** section.
- **Batch fixes.** Push once per batch, not after every small change. The org's GitHub runners are shared, so queues can be long.

**Releasing**
- Raise `VERSION_NAME` and `VERSION_CODE` (always higher), write `.github/release-note.md` in plain words (naming any Plenty Connect version needed), and fast-forward `main` once every check is green. The release workflow tags `v<version>` and publishes "**<App> <version> (beta)**". Confirm with `git ls-remote --tags origin`.
- The F-Droid repo picks up new releases within the hour.

**READMEs** (written by `plenty-fdroid/tools/make_readmes.py`): logo, one-line summary, download badges (GitHub APK, F-Droid, Obtainium), what it does, privacy, help (`#help`), credits, Part of Plenty Apps, licence.

**Websites**
- **plentysoftware.org** (repo `plentysoftware.org`, Cloudflare): Home, Plenty Apps (links to the apps site), Restock, Price Tracker, Little Joey, Plenty Connect, About (credits and the public standard), Download (every F-Droid repo), Privacy. The top bar: Plenty Apps · Restock · Price Tracker · Little Joey · Plenty Connect | About · Download · Accessibility. Privacy and Contact live in the footer.
- **apps.plentysoftware.org** (repo `plenty-fdroid`, built by `tools/make_site.py` from `tools/apps.py` and `tools/help.py`): the apps in four groups, a page per app, Plenty Connect, Help, Privacy, Credits.
- **One look on both:** deep navy `#08142A`, mint `#3DDC97` for the main button, each app's or brand's own colours on its own page. Space Grotesk headings, Inter text, both hosted on the site (no Google Fonts or other outside requests). The top-left always says Plenty Software and goes to plentysoftware.org.
- **On the websites, F-Droid is the way to install.** The coloured button is F-Droid; GitHub is a plain link. No Obtainium and no APK buttons on the websites (READMEs keep them). Anything not ready says "coming soon".
- No cookies, analytics or outside scripts. A strict Content-Security-Policy (`public/_headers`). The Accessibility panel keeps its choices on that device only.

**Declan does by hand:** the social preview picture (repo Settings › Social preview) and `github_settings.sh` for repo descriptions and topics.

---

## 15. Who does what

- **App chats** build their own app only. They never change `plenty-apps`, `plenty-connect`, `plenty-fdroid`, the websites or F-Droid.
- **Anything for those** goes on a **"For the Plenty Connect chat"** list, written precisely: file, function, API shape, why.
- **If a feature needs a server change:** say so plainly, build the app side with feature detection so it lights up by itself, and until then show "Your Plenty Connect server needs an update".
- **The Plenty Connect chat** owns the server, the Plenty Connect app, the shared code, F-Droid, both websites and the organisation profile. It gathers every list and releases them together.
- **Restock, Price Tracker, Maps and Little Joey** have their own chats. They get handover documents from the Plenty Connect chat.

**Wrap-up after every piece of work:**
- what was released (version and what changed)
- what's held for his go
- what to click-test first
- the Plenty Connect chat list, even if it's empty
- an updated `docs/STATUS.md` (under 40 lines)

---

## 16. First-release checklist

- [ ] Concepts, icon and colours approved; go given.
- [ ] Repo, app ID, signing secrets, four workflows, `the working notes`, `docs/STATUS.md`.
- [ ] Shared code at newest `main`; Settings via `SharedPages.main` in the fixed order.
- [ ] Bars, cog, search, filter and sort; no light/dark toggle.
- [ ] First-open screens, empty screens, recycle bin.
- [ ] Shared pickers, menus, dialogs and text boxes everywhere.
- [ ] Settings files registered with defaults; no secrets in them.
- [ ] Your data, Backups (`PlentyBackups`), Move; every workable import and export format.
- [ ] Plenty Connect: records, share levels, feature detection, plain errors; server needs written up.
- [ ] Share once, plus Other ways to sync (`PlentySync` with files).
- [ ] §6 words, §12 security and §13 accessibility checked.
- [ ] Unit, build, screens (all six, every screenshot read) and household (debug and release) green.
- [ ] README, SECURITY.md, release note, credits; `VERSION_NAME` 0.1.0.
- [ ] `apps.py` entry and server registration on the Plenty Connect chat list.
- [ ] Wrap-up to Declan.
