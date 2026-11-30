# Release policy

## Public releases

Use an English ASCII title, such as `iTimeTable 2.1.0`. Keep tags and filenames in ASCII too. Advance the displayed semantic version for delivered changes: patches for fixes, minor versions for compatible features, and major versions for substantial changes. Increment the internal versionCode as well; do not distinguish new deliveries only by appending Build to an unchanged version name. Keep pre-release markers only for actual pre-releases.

Write release notes for people using the app. Review every statement against the version being published. Use short **New**, **Improved** and **Fixed** sections describing visible changes and their benefits. Mention a limitation or upgrade action only when the user needs it. Do not paste development history, test transcripts, workflow steps, internal identifiers or maintainer handoff text into the release description.

Upload exactly two manual assets:

- The signed Android APK, named for its version.
- `SHA256SUMS.txt`, containing the hash and current filename of that APK only.

GitHub already supplies source archives from the tag. Do not upload a duplicate source ZIP or attach internal release guides, verification JSON, validation reports or update text files. Keep these records locally or in the relevant repository documentation.

The latest stable release is `v1.6.3`. Version 2.0 is not yet a public release. Do not create duplicate releases or move existing tags as part of routine presentation changes. A separate approval is needed for changes to published history.

## Review before publishing

1. Confirm the APK version, matching source revision and maintainer signature.
2. Run the relevant logic and static checks. For app changes, install the actual candidate without clearing data on the existing MuMu instance; preserve its resolution and record the scope of device checks.
3. Run `python scripts/check-publication.py`. This checks current tracked and unignored files plus the current commit message. Use `--history` with a full clone for a separate audit of reachable historical revisions. A clean current tree does not prove clean history.
4. Review notes for accuracy, English naming, clarity and user relevance. Verify preview images and download links.
5. Create the release draft with a new tag on the reviewed revision. Upload only the APK and its checksum file.
6. Verify the download, then publish. Preserve the stable latest selection when publishing an earlier or pre-release version.

Already published APK bytes are not replaced during a presentation cleanup. If the app changes, use a new versionCode and a new release. Back up release metadata and any asset before removing it from the public download page.

## Local delivery and signing

A complete local delivery may still include a source archive, validation record, verification JSON and release guide. It supports auditing and recovery; it is not the set of files to upload to Releases. Preserve signing keys, signing configuration and prior signed APKs. Never commit signing credentials, downloaded local tools or build caches.

Use JDK 17, Android SDK Platform 35, Build Tools 36.0.0 and Gradle 8.9. Standard app checks are `testDebugUnitTest lintDebug assembleRelease`. For release instrumentation, build with `-PtestBuildType=release assembleReleaseAndroidTest`, prepare only the test APK using `scripts/prepare-device-tests.py`, sign it with the maintainer certificate and install it separately. Do not modify the candidate app APK to prepare tests.

Real AI checks require the user to enter their Key on the device. Select `com.itimetable.lab.DeepSeekLiveTest` with `-e allowLiveDeepSeek true` explicitly; it sends synthetic data only. Record live API checks separately from simulated protocol checks, and never publish Key summaries or private inputs in screenshots.

## Current publication cleanup

The eight existing release pages now use English titles and user-facing English notes. Each has one APK and one checksum file; APK contents and existing tags are unchanged. Previous extra assets and metadata were backed up locally. Historical naming findings are reported separately and have not been rewritten.

Reference for reader-focused organization: [LocalSend releases](https://github.com/localsend/localsend/releases).
Official release management: [GitHub documentation](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository).

## Current candidate

The current candidate is **2.1.0**, versionCode **26**, database **6**. It stays on the existing development branch and PR; main and the latest stable v1.6.3 release remain unchanged.

Local delivery: `../../artifacts/releases/2.1.0/`. The APK is `iTimeTable-2.1.0.apk`, SHA-256 `fe4954619d07c1c2ad07c0b2c168f02fbcf09388795f088b4b37a6e592251252`. `verification.json` records the matching source revision and actual checks. The source archive has a separate local checksum. Upload only the APK and APK-only `SHA256SUMS.txt` if a public release is later authorized; keep internal records and source ZIP local.

Day agenda widgets provide date navigation, a standalone desktop editor and an opt-in completed section. Existing data and signing are preserved, without a database migration. Additional widget glass remains deferred. No separate review document is delivered to the user for this update.
