# Voice reliability and animated backgrounds — work in progress

The user prioritized poor dictation recognition and requested a moving keyboard background on 5 December 2026. These changes remain on the unified development branch; no APK/version/signing/production workflow change.

## Voice changes

- Speech language no longer follows the layout or translate-to target. Explicit English (India/UK/US), German and Hindi choices are available in settings and on microphone long press. Default: English (India). Hindi requests hi-IN; English (India) is not advertised as a Hinglish model.
- Fresh request controller owns engine lifetime and stale-callback generation. Final results can arrive for 12 seconds after speech ends/stops, replacing the former 2.8-second cutoff. Early Stop waits for native readiness; missing finals retain a labelled partial transcript. There is a bounded startup and two-minute microphone-session watchdog.
- Live preview stays above the keys, preserving selected/editor text until a result is ready. A snapshot of the editor and an input-session epoch protect asynchronous success AND error fallback. Changing selection, text, field, privacy context or session prevents insertion.
- Exact dictation is the default when no explicit dictation preference exists. Optional Clean dictation remains Cloud AI, labelled for the full request. Strict offline voice never creates a standard recognizer or invokes cleanup/voice-edit cloud requests.
- API 31+ on-device service availability is checked. API 33+ installed language status is checked before microphone use; missing/unverifiable models stop strict mode. On older APIs, language support remains provider-validated on start. Downloads are explicitly requested by the user through the OS speech-provider model manager; Ana supplies no custom model/download URL and does not redistribute speech models. In-app requests do not claim installation success; users recheck installed status.

## Moving backgrounds

- Choose a photo, animated GIF or MP4 in Themes. Native playback avoids video-to-GIF conversion. File imports run on a worker, accept at most 32 MB, inspect actual image/video bytes, bound image dimensions, and cap MP4 duration at 30 seconds/resolution at 1080p. Corrupt/unavailable files retain or fall back to a safe still/theme.
- Imported assets reside in app-private no-backup storage. Playback accepts only validated private local MP4 files; legacy content URIs remain supported for static images. No upload or URL-based player.
- GIF/ImageView and muted looping video/TextureView live beneath the unchanged keyboard hit targets and key rendering. Playback pauses when hidden/detached, during microphone recording, with reduced animations, on screen off and battery saver. Decoders/surfaces are released; settings include animation and tint/transparency controls.

## Evidence and outstanding work

Local XML/YAML parsing and whitespace checks passed. [GitHub Actions run 47545518173](https://github.com/abhishekashishde-byte/Vak/actions/runs/47545518173) passed on code commit `11712dd00d73a767e0856ce3edada13db65d5a8a`: **62 unit tests and 48 API-35 Android instrumentation tests, zero failures/errors/skips**. Verification artifact: 15943900239.

The native IME test selected English (India) with a German keyboard layout, received a scripted final result after 3.7 seconds through Android's real speech-service binder, and rejected late insertion after editor content changed. Controlled-backend tests cover strict offline/no-online-engine construction, missing/unverifiable language-model rejection, Stop before readiness, duplicate/stale callbacks and partial-result error recovery. A per-app Cloud AI-off regression confirms the standard network-capable provider is not called. The scripted debug provider is excluded from release builds and does **not** perform acoustic recognition.

GIF frames changed, and native MP4 decoding/changing frames/looping/pause/resume passed using generated two-frame GIF and one-second MP4 fixtures (MP4: 3,133 bytes). Imports reject corrupt/oversized/non-local data while retaining the previous selection. These media tests run in an Android activity; IME-window/device battery/thermal validation remains stage 6. Existing typing, privacy, Keystore/migration, entity/Autofill and clipboard/emoji/editing regressions also passed. Emulator CPU dispatch/software-draw timing: median 0.943058 ms, p95 1.196328 ms, 150 samples; not physical presentation latency.

Earlier failed runs remain in progress.json: 47544056266 found two Kotlin compilation errors; 47544728565 passed all units and 47/48 emulator tests, exposing a stale/off-screen toolbar fixture. The corrected toolbar refresh and voice-focused fixture passed the full suite. No tests were removed or skipped.

**Actual capability limit:** the API-35 emulator reported `onDevice=false` and `microphoneAccuracy=NOT_MEASURED`. Standard availability includes the installed debug test provider and is not proof of a production acoustic engine. Actual model downloads, OEM speech behaviour and microphone accuracy require a supported physical phone.

Stage 5 is not complete: no local grammar/rewrite/translation model runtime is claimed here. It still needs an eligible runtime, verified downloads/licensing, keyboard-service eligibility, resource/latency/quality results and strict-offline regression. Physical-device microphone/acoustic quality and speech model/provider behaviour are not available in this environment. Stage 6 and final combined APK remain pending.

## Primary technical references checked on 5 December 2026

- [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer): main-thread lifecycle, on-device availability, checkRecognitionSupport and model download APIs.
- [Android RecognizerIntent](https://developer.android.com/reference/android/speech/RecognizerIntent): BCP-47 language selection, formatting and provider-dependent optional extras.
- [Android RecognitionSupport](https://developer.android.com/reference/android/speech/RecognitionSupport): installed, pending and supported on-device language status.
- [Android AnimatedImageDrawable](https://developer.android.com/reference/android/graphics/drawable/AnimatedImageDrawable) and [MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer): native animation, looping and release lifecycle.

## Remaining local-writing runtime research

[ML Kit GenAI overview](https://developers.google.com/ml-kit/genai/) (updated 1 December 2026) warns that non-embedding GenAI requests may be blocked when the app UI is in the background, including a foreground service. A visible IME does not establish that AICore treats Ana as eligible: that is an inference requiring a real device probe. [Rewriting API documentation](https://developers.google.com/ml-kit/genai/rewriting/android) (updated 19 November 2026) requires runtime feature-status checks, supports a specified language set and constrains short input. Do not ship an assumed AICore-only keyboard integration, automatically download at first inference, or mark grammar/rewrite/translation complete without verifying the actual runtime, consent/download validation, licensing, resource/latency/quality and strict-offline operation. This work is still pending.
