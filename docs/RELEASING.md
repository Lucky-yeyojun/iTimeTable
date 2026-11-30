# Release policy

## Public releases

Use an English ASCII title, such as `iTimeTable 2.1.0`. Keep tags and filenames in ASCII too. Advance the displayed semantic version for delivered changes: patches for fixes, minor versions for compatible features, and major versions for substantial changes. Increment the internal versionCode as well; do not distinguish new deliveries only by appending Build to an unchanged version name. Keep pre-release markers only for actual pre-releases.

Write concise Chinese release notes for people using the app. Review every statement against the version being published. Use short **新增**, **优化** and **修复** sections describing visible changes and their benefits. Mention a limitation or upgrade action only when the user needs it. Do not paste development history, test transcripts, workflow steps, internal identifiers or maintainer handoff text into the release description.

For a single-profile release, upload exactly two manual assets:

- The signed Android APK, named for its version.
- `SHA256SUMS.txt`, containing the hash and current filename of that APK only.

For an explicitly requested Classic/Current comparison release, upload both signed profile APKs and one checksum file listing those APKs only.

GitHub already supplies source archives from the tag. Do not upload a duplicate source ZIP or attach internal release guides, verification JSON, validation reports or update text files. Keep these records locally or in the relevant repository documentation.

The latest stable release is `v2.2.0`, with both Classic and Current APKs. The retained 2.0.0, 2.0.0 Build 25, 2.1.0 and 2.1.1 deliveries are published too. The eight earlier descriptions now use Chinese. Downloaded checksums were verified for the five newly published versions. Do not create duplicate releases, move existing tags or replace already published APK bytes. Changes to published Git history remain outside routine publication.

## Review before publishing

1. Confirm the APK version, matching source revision and maintainer signature.
2. Run the relevant logic and static checks. For app changes, install the actual candidate without clearing data on the existing MuMu instance; preserve its resolution and record the scope of device checks.
3. Run `python scripts/check-publication.py`. This checks current tracked and unignored files plus the current commit message. Use `--history` with a full clone for a separate audit of reachable historical revisions. A clean current tree does not prove clean history.
4. Review notes for accuracy, ASCII version naming, Chinese notes, clarity and user relevance. Verify preview images and download links.
5. Create the release draft with a new tag on the reviewed revision. Upload only the APK and its checksum file.
6. Verify the download, then publish. Preserve the stable latest selection when publishing an earlier or pre-release version.

Already published APK bytes are not replaced during a presentation cleanup. If the app changes, use a new versionCode and a new release. Back up release metadata and any asset before removing it from the public download page.

## Local delivery and signing

A complete local delivery may still include a source archive, validation record, verification JSON and release guide. It supports auditing and recovery; it is not the set of files to upload to Releases. Preserve signing keys, signing configuration and prior signed APKs. Never commit signing credentials, downloaded local tools or build caches.

Use JDK 17, Android SDK Platform 35, Build Tools 36.0.0 and Gradle 8.9. Standard app checks are `testDebugUnitTest lintDebug assembleRelease`. For release instrumentation, build with `-PtestBuildType=release assembleReleaseAndroidTest`, prepare only the test APK using `scripts/prepare-device-tests.py`, sign it with the maintainer certificate and install it separately. Do not modify the candidate app APK to prepare tests.

Real AI checks require the user to enter their Key on the device. Select `com.itimetable.lab.DeepSeekLiveTest` with `-e allowLiveDeepSeek true` explicitly; it sends synthetic data only. Record live API checks separately from simulated protocol checks, and never publish Key summaries or private inputs in screenshots.

## Current publication cleanup

The eight earlier release pages have English titles, Chinese user-facing notes and one APK plus one checksum file. Their attachment bytes and existing tags were preserved. Previous extra assets and metadata were backed up locally. Historical naming findings are recorded separately and have not been rewritten.

Reference for reader-focused organization: [LocalSend releases](https://github.com/localsend/localsend/releases).
Official release management: [GitHub documentation](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository).

## Current candidate

The current comparison delivery is **2.2.0**, versionCode **28**, database **6**. Both local profile checks and both CI jobs passed, the existing development PR was merged, and the remaining reviewed versions were published under the user's authorization. Existing tags and previously published APK bytes are unchanged.

Build with `-PscrollProfile=classic` for native scrolling and fixed page chrome from the first 2.0.0 source (`821bd95`), or `-PscrollProfile=current` for the 2.1.0 scrolling and title handoff. Default: current. Both include the same desktop date capsules, compact calendar, time wheels and all 2.1.0 features. CI checks both profiles. These are replacement variants of one app: do not uninstall or clear data to compare them.

Local delivery: `../../artifacts/releases/2.2.0/`. APKs are `iTimeTable-2.2.0-Classic.apk` and `iTimeTable-2.2.0-Current.apk`; their hashes are in the APK-only `SHA256SUMS.txt`. The common source archive has a separate checksum. `verification.json` records the source revision, signer and actual checks. Keep these internal records and the source archive local.

Publish both requested profile APKs with their matching APK-only checksum, an English ASCII title and short Chinese user-facing notes. Do not upload the entire comparison folder. Extra launcher widget glass remains deferred. There is no database migration, new live API request, signing change or desktop cleanup.

Settings now include a bottom search field with live local results and destination navigation. Shared confirmation dialogs, forms and desktop pickers use a soft frosted material without lens distortion, with accessible fallback surfaces. Dark page-back controls and choice labels use a consistent tone; discrete actions use system-respecting haptic feedback. Search indexes setting names only, without sending personal data or making API requests.

Design guidance: [Apple search fields](https://developer.apple.com/design/human-interface-guidelines/search-fields) and [Android window blur APIs](https://developer.android.com/reference/android/view/Window#setBackgroundBlurRadius(int)). These are implementation references; no Apple artwork or source was copied. The added search vector is independently drawn under the project Apache-2.0 license. Existing icon licenses remain in force. Device-specific window blur availability and physical haptic strength require physical-device checks.

Compact form references: [Apple text fields](https://developer.apple.com/design/human-interface-guidelines/text-fields), [Apple layout](https://developer.apple.com/design/human-interface-guidelines/layout), and [Android touch targets](https://support.google.com/accessibility/android/answer/7101858?hl=en). The chosen 12dp group spacing is an app layout token; 32dp visual capsules retain 48dp activation areas.

Implementation example reference: [Apple WWDC25: Build a SwiftUI app with the new design](https://developer.apple.com/videos/play/wwdc2025/323/), including the Landmarks sample and shared material grouping. Used for visual organization only; no sample source, artwork or Apple-only framework was imported into the Android app.
