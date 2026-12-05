# Ana unified keyboard release

The user authorized implementation of stage 1 now and scheduled continuation through stages 2–6, in order, with exactly one APK delivered only after all stages and combined validation are complete. All code belongs in `abhishekashishde-byte/Vak`, branch `ana/keyboard-unified-2026-12`. Do not deploy web/recorder changes, publish to Play, merge to production, or distribute intermediate APKs.

`progress.json` is the authoritative dependency and acceptance record. Scheduled work must inspect current branch state and CI, finish the earliest incomplete stage, commit code/tests and checkpoint its evidence. Never start a later stage on an unvalidated foundation. Resume partial work rather than restarting or dropping acceptance items. Resolve failed checks before advancing.

Only one continuation may mutate the branch at a time; maintain a lease with run identifier/start time while working, clear it after checkpointing, and investigate a stale lease before taking it. Do not equate timer ticks with completed stages. Routine progress should stay in the checkpoint; notify the user for a genuine blocker/decision or the final combined deliverable. Once delivery succeeds, disable the continuation automation.

## Stage 1 implementation

Private preferences use AES-256-GCM and Android Keystore, binding ciphertext to its logical store and entry key. Initialization, migration, encryption and writes run on the private-data worker; normal getters use an in-memory cache. Existing plaintext is removed only after encrypted persistence succeeds and is verified. Locked/corrupt stores preserve source data and pause personal memory, with no plaintext fallback. Device-bound preference stores are excluded from backup/transfer.

The shared privacy policy protects password/OTP/no-learning fields and recognized banking/password-manager packages, including adaptive calibration. Package recognition is heuristic, so do not claim perfect coverage. Account-sync pending mutations and shared glossary are encrypted, and new sync attempts are paused during Incognito/private input. Cloud activity is tracked for the entire request lifetime, including overlapping work and cancellation.

## Validation and release

`.github/workflows/ana-keyboard-unified-checks.yml` runs all existing and foundation unit tests and API-35 emulator Keystore/migration tests on branch pushes, uploading reports only. This environment initially has no Gradle, Kotlin compiler or Android SDK; use GitHub Actions for actual compilation/tests and fetch failure logs via the GitHub connector. Do not report unexecuted tests as passed. Production build/signing workflows remain unchanged.

Latest saved APK: `Ana-Keyboard-Safe.apk`, Library ID `libfile_ab1dda25d2708191a252c377fe8bff19`, backing ID `file_0000000067c0820a8a718bf3a189297e`, 3,587,292 bytes; baseline versionName 0.21.5/versionCode 29. A scratch copy originally exists at `/workspace/scratch/651cd6f43ac0/ana-audit/Ana/Ana-Keyboard-Safe.apk`; use the saved Library item if it is gone. Verify the signing certificate before final delivery. Current development copy: `/workspace/scratch/651cd6f43ac0/ana-development`, reconstructed from the pinned baseline through the GitHub connector. The repository branch is durable; the scratch directory is not authoritative.

## Clipboard capacity addition (5 December 2026)

The user requested larger clipboard entries. Stage 4 raises stored and quick-paste payloads from 800 to 20,000 Unicode characters per entry (20 entries total), preserves whitespace and multiline text, and discloses the limit in settings. This stays part of the one combined final APK; no intermediate APK delivery.

## Voice and moving-background addition (5 December 2026)

The user reports that the current dictation understands very little. Investigate the recognizer/language/audio-session path, prioritize actual recognition reliability, expose supported on-device versus optional online behaviour, preserve raw transcription when cleanup fails, and do not claim acoustic accuracy without real-audio evidence. Keep strict offline mode free of network recognizer fallback.

The user also requests a moving keyboard background selected from an animated GIF or video. Support muted looping playback with readable keys, pause while hidden/detached, validated private local imports and a safe static fallback. Direct GIF/video playback is acceptable; avoid unnecessary video-to-GIF conversion. Include this in the combined final APK only and retain the complete six-stage checklist.
