<p align="center"><img src="docs/icon.svg" width="112" height="112" alt="Plenty Apps logo"></p>
<h1 align="center">plenty-apps</h1>
<p align="center"><b>The shared Kotlin code of Plenty Mail and Plenty Maps.</b></p>
<p align="center"><img alt="Licence GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-0F1F3A"> <img alt="Android 8 and newer" src="https://img.shields.io/badge/Android-8%2B-0F1F3A"></p>

---

This library gives the Plenty apps still written in Kotlin, [Plenty Mail](https://plentysoftware.org/apps/mail/) and
[Plenty Maps](https://plentysoftware.org/apps/maps/), the Plenty look, settings and sync, and holds the shared Household check workflow some
apps' checks still use. Every other Plenty app is rebuilt in Rust on [Plenty Core](https://github.com/plentysoftware/plenty-core). This repo is
archived once Mail and Maps are rewritten. If you just want the apps, see **[plentysoftware.org/apps](https://plentysoftware.org/apps/)**.

## What's in it

- **The Plenty look**: the top bar and bottom bar, pinned items, and Make it yours (top bar, accent and app icon
  colours with a colour wheel; light, dark or true black).
- **Settings the same in every app**: one fixed order (Plenty Connect with Other ways to sync, Your data, Backups,
  Recycle bin, the app's own, Notifications, Permissions, Make it yours, Accessibility, Language and region, Format,
  Privacy and security, Help, Send feedback and About), built once in `SharedPages.main` and checked by the screens
  check.
- **First-time setup**: the welcome, **Use Plenty Connect?** when the phone is already joined, or bring in a backup.
- **Your data**: Choose what to export and Choose what to import with a tick box for each part, Move to a new phone
  (any size, a piece at a time), the recycle bin, automatic backups with a password, and the app lock.
- **Sync with your other phone**: two phones paired once by QR code stay in step over Wi-Fi, encrypted, or through a
  folder, with no server; and Share with someone, once, by QR code or any app.
- **Send feedback**: email Plenty Software (the app and phone details only if ticked) or report on GitHub.
- **A crash note**: after a crash, the next launch offers Copy details. Saved on the phone only, never sent.
- **Accessibility done properly**: text size, bold text, high contrast, reduced motion, bigger touch targets, no swiping,
  longer messages and labels for screen readers.
- **Plenty Connect**: joining by QR code, signed requests, and the encrypted link (P-256 key agreement, HKDF-SHA256,
  AES-256-GCM) to the household server. See plenty-connect's `docs/protocol.md`.
- **Default app guide**: walks people through Android's restricted settings when it won't make an app the phone or
  texting app.

## How the apps use it

Each Kotlin app has this repo as a Git submodule in `plenty-apps/`, and its `settings.gradle.kts` swaps it in:

```kotlin
includeBuild("plenty-apps") {
    dependencySubstitution {
        substitute(module("org.fossify:commons")).using(project(":commons"))
    }
}
```

## Credits

Built on [Fossify Commons](https://github.com/FossifyOrg/Commons) (GPL-3.0), the shared library of the Fossify apps.
Fossify's code keeps its own package names (`org.fossify.commons`) and credits; the Plenty parts are in `org.plentysoftware`.
Thank you to the Fossify team and everyone who worked on Simple Mobile Tools before them.

## Part of Plenty Apps

<p align="center"><a href="https://plentysoftware.org/apps/"><img src="https://plentysoftware.org/apps/brand/plenty-apps-logo.svg" width="300" alt="Plenty Apps"></a></p>

<p align="center">A family of free, open-source, local-first Android apps. Private by design, open for anyone to
check, and built to keep working for years without anyone's cloud.</p>

<p align="center"><a href="https://plentysoftware.org/apps/talk/"><img src="https://plentysoftware.org/apps/brand/icons/talk.svg" width="52" alt="Plenty Talk" title="Plenty Talk"></a> <a href="https://plentysoftware.org/apps/phone/"><img src="https://plentysoftware.org/apps/brand/icons/phone.svg" width="52" alt="Plenty Phone" title="Plenty Phone"></a> <a href="https://plentysoftware.org/apps/messages/"><img src="https://plentysoftware.org/apps/brand/icons/messages.svg" width="52" alt="Plenty Messages" title="Plenty Messages"></a> <a href="https://plentysoftware.org/apps/contacts/"><img src="https://plentysoftware.org/apps/brand/icons/contacts.svg" width="52" alt="Plenty Contacts" title="Plenty Contacts"></a> <a href="https://plentysoftware.org/apps/calendar/"><img src="https://plentysoftware.org/apps/brand/icons/calendar.svg" width="52" alt="Plenty Calendar" title="Plenty Calendar"></a> <a href="https://plentysoftware.org/apps/notes/"><img src="https://plentysoftware.org/apps/brand/icons/notes.svg" width="52" alt="Plenty Notes" title="Plenty Notes"></a> <a href="https://plentysoftware.org/apps/to-do/"><img src="https://plentysoftware.org/apps/brand/icons/to-do.svg" width="52" alt="Plenty To Do" title="Plenty To Do"></a> <a href="https://plentysoftware.org/apps/clock/"><img src="https://plentysoftware.org/apps/brand/icons/clock.svg" width="52" alt="Plenty Clock" title="Plenty Clock"></a> <a href="https://plentysoftware.org/apps/calculator/"><img src="https://plentysoftware.org/apps/brand/icons/calculator.svg" width="52" alt="Plenty Calculator" title="Plenty Calculator"></a> <a href="https://plentysoftware.org/apps/voice-recorder/"><img src="https://plentysoftware.org/apps/brand/icons/voice-recorder.svg" width="52" alt="Plenty Voice Recorder" title="Plenty Voice Recorder"></a> <a href="https://plentysoftware.org/apps/wallet/"><img src="https://plentysoftware.org/apps/brand/icons/wallet.svg" width="52" alt="Plenty Wallet" title="Plenty Wallet"></a> <a href="https://plentysoftware.org/apps/music/"><img src="https://plentysoftware.org/apps/brand/icons/music.svg" width="52" alt="Plenty Music" title="Plenty Music"></a> <a href="https://plentysoftware.org/apps/recipes/"><img src="https://plentysoftware.org/apps/brand/icons/recipes.svg" width="52" alt="Plenty Recipes" title="Plenty Recipes"></a> <a href="https://plentysoftware.org/apps/files/"><img src="https://plentysoftware.org/apps/brand/icons/files.svg" width="52" alt="Plenty Files" title="Plenty Files"></a> <a href="https://plentysoftware.org/apps/weather/"><img src="https://plentysoftware.org/apps/brand/icons/weather.svg" width="52" alt="Plenty Weather" title="Plenty Weather"></a> <a href="https://plentysoftware.org/apps/warranty/"><img src="https://plentysoftware.org/apps/brand/icons/warranty.svg" width="52" alt="Plenty Warranty" title="Plenty Warranty"></a> <a href="https://plentysoftware.org/apps/gallery/"><img src="https://plentysoftware.org/apps/brand/icons/gallery.svg" width="52" alt="Plenty Gallery" title="Plenty Gallery"></a> <a href="https://plentysoftware.org/apps/mail/"><img src="https://plentysoftware.org/apps/brand/icons/mail.svg" width="52" alt="Plenty Mail" title="Plenty Mail"></a> <a href="https://plentysoftware.org/apps/maps/"><img src="https://plentysoftware.org/apps/brand/icons/maps.svg" width="52" alt="Plenty Maps" title="Plenty Maps"></a> <a href="https://plentysoftware.org/apps/plants/"><img src="https://plentysoftware.org/apps/brand/icons/plants.svg" width="52" alt="Plenty Plants" title="Plenty Plants"></a> <a href="https://plentysoftware.org/apps/camera/"><img src="https://plentysoftware.org/apps/brand/icons/camera.svg" width="52" alt="Plenty Camera" title="Plenty Camera"></a> <a href="https://plentysoftware.org/apps/budget/"><img src="https://plentysoftware.org/apps/brand/icons/budget.svg" width="52" alt="Plenty Budget" title="Plenty Budget"></a> <a href="https://plentysoftware.org/apps/bookmarks/"><img src="https://plentysoftware.org/apps/brand/icons/bookmarks.svg" width="52" alt="Plenty Bookmarks" title="Plenty Bookmarks"></a> <a href="https://plentysoftware.org/apps/price-tracker/"><img src="https://plentysoftware.org/apps/brand/icons/price-tracker.svg" width="52" alt="Plenty Price Tracker" title="Plenty Price Tracker"></a> <a href="https://plentysoftware.org/apps/health/"><img src="https://plentysoftware.org/apps/brand/icons/health.svg" width="52" alt="Plenty Health" title="Plenty Health"></a> <a href="https://plentysoftware.org/apps/code-scanner/"><img src="https://plentysoftware.org/apps/brand/icons/code-scanner.svg" width="52" alt="Plenty Code Scanner" title="Plenty Code Scanner"></a> <a href="https://plentysoftware.org/apps/news/"><img src="https://plentysoftware.org/apps/brand/icons/news.svg" width="52" alt="Plenty News" title="Plenty News"></a> <a href="https://plentysoftware.org/apps/find/"><img src="https://plentysoftware.org/apps/brand/icons/find.svg" width="52" alt="Plenty Find" title="Plenty Find"></a> <a href="https://plentysoftware.org/apps/connect/"><img src="https://plentysoftware.org/apps/brand/icons/connect.svg" width="52" alt="Plenty Connect" title="Plenty Connect"></a></p>

<p align="center"><a href="https://plentysoftware.org/apps/">See all the apps</a> · <a href="https://github.com/plentysoftware/plenty-core">The shared code</a></p>

## Licence

GPL-3.0. See [LICENSE](LICENSE).
