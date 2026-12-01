<p align="center"><img src="docs/icon.svg" width="112" height="112" alt="Plenty Apps logo"></p>
<h1 align="center">plenty-apps</h1>
<p align="center"><b>The shared code every Plenty app is built on.</b></p>
<p align="center"><img alt="Licence GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-0F1F3A"> <img alt="Android 8 and newer" src="https://img.shields.io/badge/Android-8%2B-0F1F3A"></p>

---

This library gives every [Plenty app](https://d-plenty.github.io/plenty-fdroid/) one look, the same settings and the same sync. If you just want the
apps, see **[d-plenty.github.io/plenty-fdroid](https://d-plenty.github.io/plenty-fdroid/)**.

## What's in it

- **The Plenty look**: the top bar and bottom bar, pinned items, and Make it yours (top bar, accent and app icon
  colours with a colour wheel; light, dark or true black).
- **Settings the same in every app**: Restock-style pages, Accounts and sync, Backups and About.
- **Accessibility done properly**: text size, bold text, high contrast, reduced motion, bigger touch targets, no swiping,
  longer messages and labels for screen readers.
- **Plenty Connect**: joining by QR code, signed requests, and the encrypted link (P-256 key agreement, HKDF-SHA256,
  AES-256-GCM) to the household server. See plenty-connect's `docs/protocol.md`.
- **Move your data**: export and import for every app, to a folder, a share button, or another phone by QR code over
  encrypted local Wi-Fi.
- **Default app guide**: walks people through Android's restricted settings when it won't make an app the phone or
  texting app.

## How the apps use it

Each app has this repo as a Git submodule in `plenty-apps/`, and its `settings.gradle.kts` swaps it in:

```kotlin
includeBuild("plenty-apps") {
    dependencySubstitution {
        substitute(module("org.fossify:commons")).using(project(":commons"))
    }
}
```

## Credits

Built on [Fossify Commons](https://github.com/FossifyOrg/Commons) (GPL-3.0), the shared library of the Fossify apps.
Fossify's code keeps its own package names (`org.fossify.commons`) and credits; the Plenty parts are in `family.plenty`.
Thank you to the Fossify team and everyone who worked on Simple Mobile Tools before them.

## Part of Plenty Apps

<img src="https://d-plenty.github.io/plenty-fdroid/brand/plenty-apps-icon.svg" width="56" align="left" alt="Plenty Apps logo">

**[Plenty Apps](https://d-plenty.github.io/plenty-fdroid/)** is a family of free, open-source, local-first Android apps. Private by design, open for
anyone to check, and built to keep working for years without anyone's cloud.
<br clear="left">

| | App | |
|---|---|---|
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/talk.svg" width="40" alt=""> | [**Plenty Talk**](https://d-plenty.github.io/plenty-fdroid/talk/) | Calls, texts and contacts in one app. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/phone.svg" width="40" alt=""> | [**Plenty Phone**](https://d-plenty.github.io/plenty-fdroid/phone/) | Your calls and contacts, simply. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/messages.svg" width="40" alt=""> | [**Plenty Messages**](https://d-plenty.github.io/plenty-fdroid/messages/) | Texts and picture messages, kept private. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/contacts.svg" width="40" alt=""> | [**Plenty Contacts**](https://d-plenty.github.io/plenty-fdroid/contacts/) | Everyone you know, in one place. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/calendar.svg" width="40" alt=""> | [**Plenty Calendar**](https://d-plenty.github.io/plenty-fdroid/calendar/) | All your calendars, in one place. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/notes.svg" width="40" alt=""> | [**Plenty Notes**](https://d-plenty.github.io/plenty-fdroid/notes/) | Notes that are just files. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/to-do.svg" width="40" alt=""> | [**Plenty To Do**](https://d-plenty.github.io/plenty-fdroid/to-do/) | To-do lists that stay on your phone. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/maps.svg" width="40" alt=""> | [**Plenty Maps**](https://d-plenty.github.io/plenty-fdroid/maps/) | Plenty to explore. |
| <img src="https://d-plenty.github.io/plenty-fdroid/brand/icons/connect.svg" width="40" alt=""> | [**Plenty Connect**](https://d-plenty.github.io/plenty-fdroid/connect/) | The household server they can all sync with (optional). |

All built on [plenty-apps](https://github.com/d-plenty/plenty-apps), the shared code that gives them one look, the same settings and
Plenty Connect sync.

## Licence

GPL-3.0. See [LICENSE](LICENSE).
