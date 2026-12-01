# Plenty Apps

The shared code every Plenty app is built on: Plenty Talk, Plenty Phone, Plenty Messages, Plenty Contacts,
Plenty Calendar, Plenty Notes, Plenty To Do and Plenty Maps.

> **Status: being built.** Nothing here is released yet.

## What's in it

- **The Plenty look**: navy top bar and green accent by default, true black dark mode, and Make it yours
  (top bar colour, accent colour, app icon colour, with a colour wheel for any colour).
- **Settings the same in every app**: Restock-style pages, each with a header card, and ⓘ cards for the details.
- **Accessibility done properly**: text size, bold text, high contrast, reduced motion, big touch targets and
  labels for screen readers.
- **Accounts and sync**: Plenty Connect (recommended), this phone's own folder, DAVx⁵ accounts, and other
  accounts, each with its own switches for what it syncs.
- **Backups**: to Plenty Connect, a folder on the phone, or a cloud folder.
- **Send once**: send something to one person nearby by QR code, over Wi-Fi or Bluetooth, or to LocalSend.
- **Home Assistant**: through Plenty Connect or straight from the phone.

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

Built on [Fossify Commons](https://github.com/FossifyOrg/Commons) (GPL-3.0), the shared library of the
Fossify apps. Fossify's code keeps its own package names (`org.fossify.commons`) and credits; the Plenty
parts are in `family.plenty`.

## Licence

GPL-3.0. See [LICENSE](LICENSE).
