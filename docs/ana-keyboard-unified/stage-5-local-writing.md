# Local writing runtime — implementation awaiting real validation

This continues stage 5 without changing the saved stage-1–4 acceptance/evidence or delivering an APK. Version/signing and production workflows are unchanged.

## Runtime and model

The optional model is Qwen's Apache-2.0 Qwen2.5-0.5B-Instruct GGUF Q5_K_M: 522,186,592 bytes, SHA-256 `041474553fcabfc2a2d67903f9d2c2e50bd92528e670da4f33b5d0ce6e59fd55`, weights revision `6dd44a1fb35d11b5d1b28902876ce3cc9e882d0e`. The in-app download requires explicit confirmation, uses HTTPS with bounded trusted-host redirects, verifies exact size/hash/magic before atomic replacement, preserves a prior model on failure, and supports cancellation/removal. Model data stays in private no-backup storage. No download is triggered by inference.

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
