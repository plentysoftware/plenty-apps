<p align="center"><img src="docs/icon.svg" width="112" height="112" alt="Plenty Apps logo"></p>
<h1 align="center">plenty-apps</h1>
<p align="center"><b>The shared code every Plenty app is built on.</b></p>
<p align="center"><img alt="Licence GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-0F1F3A"> <img alt="Android 8 and newer" src="https://img.shields.io/badge/Android-8%2B-0F1F3A"></p>

---

This library gives every [Plenty app](https://apps.plentysoftware.org/) one look, the same settings and the same sync. If you just want the
apps, see **[apps.plentysoftware.org](https://apps.plentysoftware.org/)**.

## What's in it

- **The Plenty look**: the top bar and bottom bar, pinned items, and Make it yours (top bar, accent and app icon
  colours with a colour wheel; light, dark or true black).
- **Settings the same in every app**: one fixed order (Search, the app's own, Make it yours, Notifications, Plenty
  Connect, Backups and moving, Privacy and security, Help and About), checked by the screens check.
- **First-time setup**: the welcome, **Use Plenty Connect?** when the phone is already joined, or bring in a backup.
- **Your data**: Move your data, Export everything, Send to a phone nearby (any size, a piece at a time), the recycle
  bin, automatic backups with a password, and the app lock.
- **A crash note**: after a crash, the next launch offers Copy details. Saved on the phone only, never sent.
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
Fossify's code keeps its own package names (`org.fossify.commons`) and credits; the Plenty parts are in `org.plentysoftware`.
Thank you to the Fossify team and everyone who worked on Simple Mobile Tools before them.

## Part of Plenty Apps

<p align="center"><a href="https://apps.plentysoftware.org/"><img src="https://apps.plentysoftware.org/brand/plenty-apps-logo.svg" width="300" alt="Plenty Apps"></a></p>

<p align="center">A family of free, open-source, local-first Android apps. Private by design, open for anyone to
check, and built to keep working for years without anyone's cloud.</p>

<p align="center"><a href="https://apps.plentysoftware.org/talk/"><img src="https://apps.plentysoftware.org/brand/icons/talk.svg" width="52" alt="Plenty Talk" title="Plenty Talk"></a> <a href="https://apps.plentysoftware.org/phone/"><img src="https://apps.plentysoftware.org/brand/icons/phone.svg" width="52" alt="Plenty Phone" title="Plenty Phone"></a> <a href="https://apps.plentysoftware.org/messages/"><img src="https://apps.plentysoftware.org/brand/icons/messages.svg" width="52" alt="Plenty Messages" title="Plenty Messages"></a> <a href="https://apps.plentysoftware.org/contacts/"><img src="https://apps.plentysoftware.org/brand/icons/contacts.svg" width="52" alt="Plenty Contacts" title="Plenty Contacts"></a> <a href="https://apps.plentysoftware.org/calendar/"><img src="https://apps.plentysoftware.org/brand/icons/calendar.svg" width="52" alt="Plenty Calendar" title="Plenty Calendar"></a> <a href="https://apps.plentysoftware.org/notes/"><img src="https://apps.plentysoftware.org/brand/icons/notes.svg" width="52" alt="Plenty Notes" title="Plenty Notes"></a> <a href="https://apps.plentysoftware.org/to-do/"><img src="https://apps.plentysoftware.org/brand/icons/to-do.svg" width="52" alt="Plenty To Do" title="Plenty To Do"></a> <a href="https://apps.plentysoftware.org/clock/"><img src="https://apps.plentysoftware.org/brand/icons/clock.svg" width="52" alt="Plenty Clock" title="Plenty Clock"></a> <a href="https://apps.plentysoftware.org/calculator/"><img src="https://apps.plentysoftware.org/brand/icons/calculator.svg" width="52" alt="Plenty Calculator" title="Plenty Calculator"></a> <a href="https://apps.plentysoftware.org/voice-recorder/"><img src="https://apps.plentysoftware.org/brand/icons/voice-recorder.svg" width="52" alt="Plenty Voice Recorder" title="Plenty Voice Recorder"></a> <a href="https://apps.plentysoftware.org/wallet/"><img src="https://apps.plentysoftware.org/brand/icons/wallet.svg" width="52" alt="Plenty Wallet" title="Plenty Wallet"></a> <a href="https://apps.plentysoftware.org/music/"><img src="https://apps.plentysoftware.org/brand/icons/music.svg" width="52" alt="Plenty Music" title="Plenty Music"></a> <a href="https://apps.plentysoftware.org/recipes/"><img src="https://apps.plentysoftware.org/brand/icons/recipes.svg" width="52" alt="Plenty Recipes" title="Plenty Recipes"></a> <a href="https://apps.plentysoftware.org/files/"><img src="https://apps.plentysoftware.org/brand/icons/files.svg" width="52" alt="Plenty Files" title="Plenty Files"></a> <a href="https://apps.plentysoftware.org/weather/"><img src="https://apps.plentysoftware.org/brand/icons/weather.svg" width="52" alt="Plenty Weather" title="Plenty Weather"></a> <a href="https://apps.plentysoftware.org/warranty/"><img src="https://apps.plentysoftware.org/brand/icons/warranty.svg" width="52" alt="Plenty Warranty" title="Plenty Warranty"></a> <a href="https://apps.plentysoftware.org/gallery/"><img src="https://apps.plentysoftware.org/brand/icons/gallery.svg" width="52" alt="Plenty Gallery" title="Plenty Gallery"></a> <a href="https://apps.plentysoftware.org/mail/"><img src="https://apps.plentysoftware.org/brand/icons/mail.svg" width="52" alt="Plenty Mail" title="Plenty Mail"></a> <a href="https://apps.plentysoftware.org/maps/"><img src="https://apps.plentysoftware.org/brand/icons/maps.svg" width="52" alt="Plenty Maps" title="Plenty Maps"></a> <a href="https://apps.plentysoftware.org/plants/"><img src="https://apps.plentysoftware.org/brand/icons/plants.svg" width="52" alt="Plenty Plants" title="Plenty Plants"></a> <a href="https://apps.plentysoftware.org/connect/"><img src="https://apps.plentysoftware.org/brand/icons/connect.svg" width="52" alt="Plenty Connect" title="Plenty Connect"></a></p>

<p align="center"><a href="https://apps.plentysoftware.org/">See all the apps</a> · <a href="https://github.com/plentysoftware/plenty-apps">The shared code</a></p>

## Licence

GPL-3.0. See [LICENSE](LICENSE).
