# Development workflow

At the start of a new chat, read `docs/DEVELOPMENT_HANDOFF.txt`, inspect current Git status and recent commits, and reconcile the recorded baseline with any newer changes before editing.
Read `docs/DEVELOPMENT_HISTORY.txt` for the reasons behind earlier decisions; the handoff and current user instructions take precedence over superseded historical requests.

For every repair or improvement:

1. Inspect the working tree and preserve existing work.
2. Run relevant logic tests, Android Lint, and build the candidate.
3. Install with data-preserving replacement and test the affected behavior on the
   existing MuMu instance at its current resolution. Use temporary test records
   and restore settings. Distinguish simulator checks from physical-device checks.
4. Fix observed failures, repeat the affected checks, and record actual results.
5. Commit reviewed source to Git and report the commit identifier. Publish remote
   changes according to the user's current instructions.
6. Deliver the signed APK, source archive, checksums, and release instructions.

Use iTimeTable naming in public source and documentation. Keep signing material,
local tools, samples from other applications, caches, and generated artifacts out
of Git and source archives. Keep necessary installation compatibility intact.

Editable panels prompt on dismissal only when unsaved values differ from their initial state. Use vector geometry for icon-only close/add controls. Widget cards keep fixed corner radii and tag-colored vertical bars when resized.
