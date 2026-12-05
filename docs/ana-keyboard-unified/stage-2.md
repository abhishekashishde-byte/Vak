# Stage 2: Typing, prediction and gestures

## Implementation

- Completed touch presses now live in a FIFO queue of press objects, separate from active Android pointer IDs. Reusing an ID while an older finger is held cannot overwrite the earlier completed tap. Multi-touch always stays in tap mode.
- Enabled English, German and Roman Hindi/Hinglish dictionaries are scored together. Layout and translation target remain separate settings. Recent unambiguous words guide language ranking; valid words in any enabled dictionary and personal names are preserved. Learned corrections stay scoped to the detected language. Hinglish uses a smaller lexicon and uncertain changes remain suggestion-only.
- Dictionary loading, frequency matching and gesture decoding run on the suggestion worker. The Space-key fast path uses only explicit common slips and contractions, including `teh` and `dont`, without a dictionary scan. Keyboard adjacency context uses cached bigram/prefix sets.
- Backspace drags preview a real editor selection by whole Unicode-aware words. Releasing deletes only after the selected text and cursor range are revalidated. Cancellation restores the cursor. Ordinary backspace prefers code-point deletion to avoid splitting surrogate pairs.
- Optional glide is off by default. Deliberate distance/duration/velocity and crossed-key checks prevent fast tap drift from becoming a swipe. Full paths are retained before gesture activation and sampled across the entire stroke, including the endpoint. Candidate geometry is compared across languages rather than accepting the first dictionary match. Trail preference remains independent.

## Validation

The branch verification workflow includes all prior unit/Keystore tests, new multilingual/word-boundary/gesture-policy unit tests, real Android touch-event and editor-selection tests, bundled-dictionary language/glide checks, and an emulator dispatch/software-draw benchmark. Final run evidence is recorded in `progress.json` after completion.

The touch test reproduces finger-ID reuse with reverse release order in 50 three-letter bursts. Additional checks cover disabled/enabled glide, path endpoints, spacebar cursor movement, cancellation of delete selection, and a 180-tap no-drop benchmark.

The timing metric measures event handling plus software drawing on an emulator. It is not physical touch-to-screen presentation latency and does not establish a sub-10ms guarantee or Gboard-equivalent device performance. Receiving apps can decline selection/extraction, in which case the word-delete gesture safely declines.

No APK is delivered at this stage. Stages 3–6 remain required before the one combined release.

## Completed verification

Run https://github.com/abhishekashishde-byte/Vak/actions/runs/47525701729 passed on commit `e0b49bfc7c3adcb1b78bf4770470374d701cdabf`: 50 unit tests and 11 API-35 Android instrumentation tests, zero failures or skips. Emulator dispatch plus software-draw timing after warmup: median 1.498336 ms, p95 2.844949 ms, 150 measured samples. These are CPU measurements, not physical touch-to-present latency.

Stage 2 is complete and stage 3 is the next pending dependency. The APK remains withheld until stage 6 passes.
