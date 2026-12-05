# Local writing runtime — implementation awaiting real validation

This continues stage 5 without changing the saved stage-1–4 acceptance/evidence or delivering an APK. Version/signing and production workflows are unchanged.

## Runtime and model

The initial model trial was Qwen's Apache-2.0 Qwen2.5-0.5B-Instruct GGUF Q5_K_M: 522,186,592 bytes, SHA-256 `041474553fcabfc2a2d67903f9d2c2e50bd92528e670da4f33b5d0ce6e59fd55`, weights revision `6dd44a1fb35d11b5d1b28902876ce3cc9e882d0e`. The in-app download requires explicit confirmation, uses HTTPS with bounded trusted-host redirects, verifies exact size/hash/magic before atomic replacement, preserves a prior model on failure, and supports cancellation/removal. Model data stays in private no-backup storage. No download is triggered by inference.

llama.cpp/GGML is pinned at `7f6ead10de4fdc3ddd5028db4de6d1dd3d8694b2`. The Android NDK library is CPU-only, with network/server/common-download/subprocess dependencies disabled. A private **isolated** bound Android service receives a read-only model FD and the bounded prompt. The model uses `llama_model_load_from_file_ptr`, because Android SELinux permits reading/mapping received data FDs but prevents isolated services from reopening private paths. Runtime code checks that INTERNET permission is absent. The native worker uses two background-priority CPU threads, 768 context tokens, at most 160 output tokens, abort/deadline callbacks and RAII cleanup. A 32-bit ABI retains the keyboard but explicitly declines the optional writing runtime. Minimum reported device RAM: 3 GB, with a separate available-memory check.

## Keyboard behaviour

The Local toolbar opens Correct, Formal, Casual, Concise and Translate. Input and target language checks currently allow English/German only; Hinglish/Hindi acoustic or writing support is not claimed. Passages are limited to 400 Unicode characters. Every generated result requires review and Accept/Reject, with full replacement-text/cursor/session snapshots; typing, hiding the IME, changing fields/privacy or cancellation discards it. No local error calls the Ana API or network recognizer. Existing online toolbar tools are explicitly labelled Cloud.

Model/runtime licensing is accessible in settings. The small model may change meaning, names or numbers; the UI asks for review and does not advertise guaranteed grammar/translation quality. Resource and quality claims require actual execution.

## Validation planned, not yet passed

The existing full verification workflow now builds a pinned x86_64 native library, verifies/provisions the **real** pinned model into the debug app's private no-backup directory, and runs all existing tests plus actual isolated-service grammar/tone/shortening/translation tests and a real default-IME Accept flow. Integrity, unsupported-language, control-marker, Unicode-bound, stale-editor, read-only/private path and no-INTERNET checks are included. The test job uploads reports only. Model fixtures, outputs, latency and PSS are logged for the public fixed test sentences, never for user text.

No native compilation, inference, keyboard-service eligibility, quality or resource result is claimed until the corresponding Actions run completes. Actual physical microphone/acoustic recognition, OEM speech-model downloads/behaviour, ARM hardware/battery and stage-6 upgrade/signing/combined validation remain pending.

## Primary sources checked 5 December 2026

- Qwen's [model card](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF) and [LFS size/hash pointer](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/raw/main/qwen2.5-0.5b-instruct-q5_k_m.gguf).
- llama.cpp's [Android build guide](https://github.com/ggml-org/llama.cpp/blob/7f6ead10de4fdc3ddd5028db4de6d1dd3d8694b2/docs/android.md), [public API](https://github.com/ggml-org/llama.cpp/blob/7f6ead10de4fdc3ddd5028db4de6d1dd3d8694b2/include/llama.h), MIT license and native sample.
- Android's [isolated-service SELinux policy](https://android.googlesource.com/platform/system/sepolicy/+/refs/heads/main/private/isolated_app_all.te): app-data FD read/map permitted, app-data file open forbidden. The IME-bound service path is an implementation intended to avoid AICore foreground eligibility; actual emulator/device evidence is still required.

## First real execution and quality failure

[Run 47549229592](https://github.com/abhishekashishde-byte/Vak/actions/runs/47549229592), code `a6f0a0640a43015d605ede2961686543253927d0`, built the native x86_64 runtime and passed **65 unit tests and 55 of 56 Android tests**, with one quality assertion failure and no skipped tests/errors. Artifact 15945675774 contains the test reports and per-test Android logs. Real English/German grammar, both translation directions under the initial assertions, isolated-process INTERNET denial, IME-to-model binding/preview/Accept, original-text retention and all previous regression tests executed.

The Formal adapter refused a harmless report request. Casual/Concise were initially in the same test and did not execute after that assertion, so they are not passed. EN→DE also added an unwanted `Betreff:` prefix even though the old substring assertion passed; that assertion is now stricter. Editing tasks and source passages are separated in the prompt, with general examples (different from the test sentences). EN/DE tone tasks now execute as independent tests, with actual in-app consent/download/cancellation and Cloud-AI-off IME checks added. Full replacement run 47550627376 is still pending; nothing here completes stage 5.

Measured public fixtures on the API-35 x86_64 emulator (not ARM phone measurements):

| Fixture | Native time | Process peak RSS | Output/assessment |
| --- | ---: | ---: | --- |
| English grammar | 45,721 ms | 693,840 KiB | `She goes to school every day.`; expected correction |
| German grammar | 43,372 ms | 693,792 KiB | `Ich habe eine Frage.`; expected correction |
| English→German | 38,997 ms | 692,632 KiB | `Betreff: Guten Morgen.`; unwanted prefix, stricter check required |
| German→English | 36,722 ms | 692,864 KiB | `Thank you very much.` |
| English Formal | 48,813 ms | 693,672 KiB | Refusal; quality check failed |

RSS is the isolated process's `getrusage` high-water mark, not a PSS peak. PSS sampled after freeing the model was about 60,237–60,493 KiB and is not the memory needed during inference. Small-model quality, emulator latency and hardware limits are material: review is mandatory, unsupported languages stop explicitly, and no universal quality/speed claim is made. Physical-device speech/acoustic/download and final integration/upgrade checks remain blocked/pending.

## Rejected small-model candidate and larger-model trial

Full run 47551369116 on `cb4e9c44c2265e20f6251a2bc374d2bc7f87173d` passed 65 unit and 58/63 Android tests with no errors/skips. Actual in-app 522,186,592-byte download/hash/atomic installation passed in 27,383 ms; cancellation preserved the previous model. The real default IME used the isolated local model with Cloud AI disabled for that app, required Accept, and all prior regressions passed.

The 0.5B model is **not accepted** for the release: English/German Casual changed meaning, EN→DE returned English, and German Formal changed sending a report into calling it. The English Formal result, “May I request that you send the report?”, is valid; that politeness assertion was too narrow and now accepts May. Request/action-meaning assertions are also strengthened, not waived. Remaining four failures are real model-quality defects.

The next candidate is the publisher's Apache-2.0 **Qwen2.5-1.5B-Instruct GGUF Q4_K_M**, 1,117,320,736 bytes; weights revision `dd26da440ef0330c47919d1ecae0966d24022222`, SHA-256 `6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e`. [Publisher size/hash pointer](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/raw/main/qwen2.5-1.5b-instruct-q4_k_m.gguf). Settings/consent disclose the 1.12 GB download, 4 GB device RAM, separate 1.6 GiB available-memory gate and 2 GB free-storage requirement. Native work has a 180-second ceiling, client cancellation/timeout at 210 seconds; long CPU processing is not described as instant. No previous private keyboard data is removed.

The prompts use explicit tasks and source language, without example content that could leak into the rewrite. A new complete native/model/download/regression run is required. No result or quality/resource claim for the 1.5B candidate is made until that run executes. Physical-device speech/acoustic and final integration/upgrade blockers remain.
