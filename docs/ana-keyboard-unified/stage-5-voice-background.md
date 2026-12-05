# Voice reliability and animated backgrounds — work in progress

The user prioritized poor dictation recognition and requested a moving keyboard background on 5 December 2026. These changes remain on the unified development branch; no APK/version/signing/production workflow change.

## Voice changes

- Speech language no longer follows the layout or translate-to target. Explicit English (India/UK/US), German and Hindi choices are available in settings and on microphone long press. Default: English (India). Hindi requests hi-IN; English (India) is not advertised as a Hinglish model.
- Fresh request controller owns engine lifetime and stale-callback generation. Final results can arrive for 12 seconds after speech ends/stops, replacing the former 2.8-second cutoff. Early Stop waits for native readiness; missing finals retain a labelled partial transcript. There is a bounded startup and two-minute microphone-session watchdog.
- Live preview stays above the keys, preserving selected/editor text until a result is ready. A snapshot of the editor and an input-session epoch protect asynchronous success AND error fallback. Changing selection, text, field, privacy context or session prevents insertion.
- Exact dictation is the default when no explicit dictation preference exists. Optional Clean dictation remains Cloud AI, labelled for the full request. Strict offline voice never creates a standard recognizer or invokes cleanup/voice-edit cloud requests.
- API 31+ on-device service availability is checked. API 33+ installed language status is checked before microphone use; missing/unverifiable models stop strict mode. On older APIs, language support remains provider-validated on start. Downloads are explicitly requested by the user through the OS speech-provider model manager; no custom/unlicensed model or download URL is silently used. In-app requests do not claim installation success; users recheck installed status.

## Moving backgrounds

- Choose a photo, animated GIF or MP4 in Themes. Native playback avoids video-to-GIF conversion. File imports run on a worker, accept at most 32 MB, inspect actual image/video bytes, bound image dimensions, and cap MP4 duration at 30 seconds/resolution at 1080p. Corrupt/unavailable files retain or fall back to a safe still/theme.
- Imported assets reside in app-private no-backup storage. Playback accepts only validated private local MP4 files; legacy content URIs remain supported for static images. No upload or URL-based player.
- GIF/ImageView and muted looping video/TextureView live beneath the unchanged keyboard hit targets and key rendering. Playback pauses when hidden/detached, during microphone recording, with reduced animations, on screen off and battery saver. Decoders/surfaces are released; settings include animation and tint/transparency controls.

## Evidence and outstanding work

Local XML/YAML parsing and whitespace checks passed. Added controlled-backend voice tests, a debug-only scripted RecognitionService for the real IME/native Android binder path, real editor snapshot tests, and generated two-frame GIF/one-second MP4 fixtures that verify actual decoding/frame changes and pause/resume. These do not measure acoustic recognition accuracy. GitHub Actions results are pending.

Stage 5 is not complete: no local grammar/rewrite/translation model runtime is claimed here. It still needs an eligible runtime, verified downloads/licensing, keyboard-service eligibility, resource/latency/quality results and strict-offline regression. Physical-device microphone/acoustic quality and speech model/provider behaviour are not available in this environment. Stage 6 and final combined APK remain pending.

## Primary technical references checked on 5 December 2026

- [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer): main-thread lifecycle, on-device availability, checkRecognitionSupport and model download APIs.
- [Android RecognizerIntent](https://developer.android.com/reference/android/speech/RecognizerIntent): BCP-47 language selection, formatting and provider-dependent optional extras.
- [Android RecognitionSupport](https://developer.android.com/reference/android/speech/RecognitionSupport): installed, pending and supported on-device language status.
- [Android AnimatedImageDrawable](https://developer.android.com/reference/android/graphics/drawable/AnimatedImageDrawable) and [MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer): native animation, looping and release lifecycle.
