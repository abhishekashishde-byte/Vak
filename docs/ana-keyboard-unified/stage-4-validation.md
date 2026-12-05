# Stage 4 validation

Validated 5 December 2026 on commit `38fc36e15f2d4bbb3866a64b5f0293e0c4a4e849`.

[GitHub Actions run 47541733598](https://github.com/abhishekashishde-byte/Vak/actions/runs/47541733598) completed successfully: **60 unit tests and 38 API-35 Android instrumentation tests, zero failures/errors/skips**. Artifact `15941727538` contains reports only; no APK was distributed.

## Clipboard

Stored and quick-paste payloads now hold up to **20,000 Unicode characters per entry**, with 20 entries total. Unit tests check the Unicode boundary; a real default-IME test copies and pastes a complete 20,000-character value containing a newline, emoji and trailing whitespace. Encryption, pins, full-text drawer search, deletion, current-clip capture and active/hidden IME behavior are verified. Dismissed copy timestamps stop deleted entries from reappearing on the next input-view start.

Recognized OTP content is volatile, cannot be pinned and is never added to history. An actual system-clipboard test waits for the 60-second timer, verifies removal of the matching system clip and checks that the cache is empty. Restart cleanup, expired encrypted history removal, metadata-only matching, ambiguous OTP messages, newer-copy protection and postcode false positives are covered. Passwords, private apps, Incognito and no-learning fields deny clipboard text reads; a recognized OTP field permits only code paste without learning/history.

## Emoji and editing

The curated offline catalog supports keyword search, categories, encrypted/private-gated recents, skin-tone long press and in-drawer Backspace. Attached native UI tests select a tone from the popup and invoke Backspace. Drawer search uses its own keys and does not send search text to the receiving editor.

A real receiving editor verifies wrapped visual-row movement, selection, Select all, Cut, Copy, Paste, Undo and Redo. Detached-editor tests cover extracted-text fallback and grapheme deletion, including skin modifiers and ZWJ family emoji. Unsupported commands are reported as requests/unsupported rather than guaranteed edits.

## GIFs and images

The actual configured GIF service returned 18 trending and 18 search results. A 764,088-byte GIF was downloaded and validated; the test completed in 1,318 ms. Downloads require HTTPS, bounded payloads and readable GIF data/dimensions. The content provider serves a random-token local cache file and performs no network request. MIME matching, content-only URIs, read-grant flags, rejected receiving editors and offline local provider reads are covered. The picker labels search/previews/downloads as online.

## Boundaries for final integration

- API-35 emulator coverage does not replace API-28/29, physical-device or third-party receiving-app/provider checks in stage 6.
- Timer callbacks require a live process with clipboard access. After process death or a different default IME, expired codes are removed/rejected at the next eligible restart/read.
- Rich paste, selection and native undo/redo depend on receiving-app support. Emoji glyphs depend on the Android/font version.
- Event dispatch/software draw measured median 0.775964 ms and p95 1.179344 ms over 150 emulator samples; these are not physical touch-to-screen latency.
- App version remains 0.21.5 / 29. Signing compatibility and the single final APK remain stage-6 work.

The complete six-stage checklist and failed-run history remain in `progress.json`.
