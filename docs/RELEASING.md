# Release policy

## Public releases

Use an English ASCII title, such as `iTimeTable 1.6.3`, `iTimeTable 1.6.3 Build 22` or `iTimeTable 2.0.0`. Keep tags and filenames in ASCII too. Keep pre-release markers only for actual pre-releases.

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

## Current interaction candidate

The current local candidate is **2.0.0 Build 25**, versionCode **25**, database **6**. It remains on the existing 2.0 development branch and pull request; it is not a new public Release. Keep `v1.6.3` selected as the latest stable release.

The complete local delivery is in `../../artifacts/releases/2.0.0-build25/`. Its `verification.json` identifies the reviewed source revision, signature and device evidence. The signed APK SHA-256 is `f1367710391819660363d078fc0c6b342059b107b093a5a35d7260ab9b2a9fb2`. The corresponding source archive has a separate checksum. This complete folder is for local recovery and review; only the APK and APK-only `SHA256SUMS.txt` belong in a future public Release.

For this candidate, read `docs/VALIDATION-2.0.0-build25.md` and `docs/INTERACTION_DESIGN.md`. Wallpaper framing adds optional Style JSON fields without a database migration. Preserve the maintainer certificate and use data-preserving replacement. Additional widget glass styling is deferred; the weekly agenda grid is included.
