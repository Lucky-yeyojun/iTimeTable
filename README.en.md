<p align="center"><img src="docs/icon.png" width="112" alt="iTimeTable"></p>
<h1 align="center">iTimeTable</h1>
<p align="center"><strong>A lighter interface. A clearer week.</strong></p>
<p align="center">No ads · No app account · Local storage · Offline core</p>
<p align="center"><a href="README.md">简体中文</a> · English</p>

iTimeTable is an open-source Android timetable built with Kotlin, Jetpack Compose and Android Views. Manage courses, rooms, teachers, notes and teaching weeks without creating an iTimeTable account.

**[Download the Android APK](https://github.com/Lucky-yeyojun/iTimeTable/releases/latest)** · [Screenshots](docs/screenshots/) · [Build](docs/BUILDING.md) · [Contribute](CONTRIBUTING.md)

This branch develops **2.0.0**: optional DeepSeek import from images, text, webpages and spreadsheets, timetable questions, free-time lookup and event drafts. Bring your own API Key. Missing facts are retained for editing, and the first teaching Monday needs explicit confirmation. Existing offline imports remain available. See [scope and privacy](docs/INTELLIGENCE.txt); Releases still provides the latest stable download.

<img src="docs/social-preview.png" alt="iTimeTable app previews">

## Features

- Weekly timetable with horizontal paging and date selection.
- Tap an empty cell, resize the selection, and add a prefilled course.
- Multiple sessions, odd/even/custom weeks, linked period wheels, and custom times.
- Custom colors and backgrounds, light/dark themes, and accessible display options.
- Recommended card defaults: height 63, radius 6, opacity 75%, text size 13. The upgrade keeps existing backgrounds and other options, and offers undo.
- Solid white background is enabled by default; turning it off reveals a soft light blue-to-lavender gradient. The built-in empty-timetable calendar illustration is removed, and custom backgrounds remain available.
- Import school webpages, CSV, HTML, spreadsheets and compatible backup files.
- Local reminders, home-screen widgets, backup export and ICS calendar export.
- Glass surfaces on Android 13+, with a translucent fallback on older versions.

Android 6.0+ is supported. No iOS or desktop build is currently available. Agenda supports local events, repeats, colored tags, notes, independent alarms and notification countdowns. Version 1.6.3 adds compact completed-event sections, per-occurrence completion, retention settings, and daily time planning with lunch, afternoon rest and different short/long breaks. Weekly widget previews use the real timetable renderer; widget pinning and date refresh have been improved. The school browser can switch between desktop and mobile mode; the entire import flow follows 1.4.0-rc4, and orientation changes preserve the live browser page. See [agenda details](docs/AGENDA.txt).

## Local first

Courses are stored in Room / SQLite; preferences are stored in DataStore. Viewing and editing courses, local imports, widgets and reminders work offline. No advertising or analytics SDK is bundled.

School webpages and the optional legacy online sharing protocol require a network connection when explicitly used. Online sharing uploads the chosen timetable after confirmation. Android system backups depend on device settings. See [Privacy](docs/PRIVACY.md).

The optional 2.0 assistant sends selected content and required schedule facts to DeepSeek after opt-in. Its API Key is encrypted using Android Keystore and excluded from backups. No developer-owned shared Key is bundled.

## Build

Use JDK 17, Android SDK Platform 35 and Build Tools 36.0.0:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

No signing private key is included. See [Building](docs/BUILDING.md).

## License

Project-authored code and assets are licensed under [Apache-2.0](LICENSE). Dependencies retain their own licenses; see [Third-party notices](docs/THIRD_PARTY.md).

Apple Tri-Tone reminder audio is excluded from Apache-2.0. See [audio provenance](docs/APPLE_AUDIO.txt).
