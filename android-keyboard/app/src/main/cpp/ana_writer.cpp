#include <jni.h>
#include <algorithm>
#include <cstdio>
#include <unistd.h>
#include <sys/resource.h>
#include <atomic>
#include <chrono>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>
#ifdef ANA_LLAMA
#include "llama.h"
#endif

namespace {
std::atomic<bool> cancelled{false};
std::mutex inference_mutex;
using Clock = std::chrono::steady_clock;
struct Deadline { Clock::time_point end; };
bool abort_work(void *data) {
    return cancelled.load() || Clock::now() >= static_cast<Deadline *>(data)->end;
}
}

extern "C" JNIEXPORT void JNICALL
Java_com_ana_keyboard_LocalWriterNative_cancel(JNIEnv *, jobject) { cancelled.store(true); }

extern "C" JNIEXPORT jlong JNICALL
Java_com_ana_keyboard_LocalWriterNative_peakRssKb(JNIEnv *, jobject) {
    struct rusage usage{};
    return getrusage(RUSAGE_SELF, &usage) == 0 ? usage.ru_maxrss : -1;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_ana_keyboard_LocalWriterNative_generate(JNIEnv *env, jobject, jint fd, jbyteArray bytes, jint budget) {
    try {
#ifndef ANA_LLAMA
        throw std::runtime_error("Local writing needs a 64-bit Android device.");
#else
        std::unique_lock<std::mutex> lock(inference_mutex, std::try_to_lock);
        if (!lock.owns_lock()) throw std::runtime_error("Local runtime is finishing a cancelled request; try again.");
        if (fd < 0 || !bytes || budget < 1 || budget > 160) throw std::runtime_error("Invalid local request.");
        const auto size = env->GetArrayLength(bytes);
        if (size < 1 || size > 6000) throw std::runtime_error("Local prompt is too long.");
        std::string prompt(size, '\0');
        env->GetByteArrayRegion(bytes, 0, size, reinterpret_cast<jbyte *>(prompt.data()));
        cancelled.store(false);
        Deadline deadline{Clock::now() + std::chrono::seconds(180)};
        // The isolated Android process has no INTERNET permission. No HTTP, server,
        // common download utilities or subprocess support is linked into this library.
        // Do not log prompts, tokens, file contents or personal text.
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        llama_backend_init();
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.load_mode = LLAMA_LOAD_MODE_MMAP;
        mp.progress_callback = [](float, void *p) { return !abort_work(p); };
        mp.progress_callback_user_data = &deadline;
        // Use the received FD directly: SELinux allows an isolated app to read/map
        // a passed app-data FD, but forbids reopening the same private path.
        std::unique_ptr<FILE, decltype(&fclose)> file(fdopen(dup(fd), "rb"), fclose);
        if (!file) throw std::runtime_error("The local model descriptor is unavailable.");
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file_ptr(file.get(), mp), llama_model_free);
        if (!model) throw std::runtime_error("Local model could not load; no text was changed.");
        const auto *vocab = llama_model_get_vocab(model.get());
        const int count = -llama_tokenize(vocab, prompt.data(), size, nullptr, 0, true, true);
        if (count < 1 || count + budget >= 768) throw std::runtime_error("Select a shorter passage for local writing.");
        std::vector<llama_token> tokens(count);
        if (llama_tokenize(vocab, prompt.data(), size, tokens.data(), count, true, true) < 0)
            throw std::runtime_error("Local tokenization failed.");
        auto cp = llama_context_default_params();
        cp.n_ctx = 768; cp.n_batch = 128; cp.n_ubatch = 128;
        cp.n_threads = 2; cp.n_threads_batch = 2;
        cp.abort_callback = abort_work; cp.abort_callback_data = &deadline;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(llama_init_from_model(model.get(), cp), llama_free);
        if (!ctx) throw std::runtime_error("Not enough memory for local writing.");
        std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch(llama_batch_ext_init(ctx.get()), llama_batch_ext_free);
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
        if (!batch || !sampler) throw std::runtime_error("Local runtime initialization failed.");
        int pos = 0;
        auto decode = [&](const llama_token *ids, int n) {
            if (abort_work(&deadline)) throw std::runtime_error("Local writing cancelled or timed out.");
            llama_batch_ext_clear(batch.get());
            for (int i = 0; i < n; ++i) {
                const int idx = llama_batch_ext_add_token(batch.get(), 0, ids[i]);
                const llama_pos at = pos + i;
                if (idx < 0 || !llama_batch_ext_set_pos(batch.get(), idx, &at))
                    throw std::runtime_error("Local batch could not be prepared.");
                if (i == n - 1) llama_batch_ext_set_output_logits(batch.get(), idx, true);
            }
            if (llama_process(ctx.get(), LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0)
                throw std::runtime_error("Local processing stopped; original text retained.");
            pos += n;
        };
        for (int off = 0; off < count; off += 128) decode(tokens.data() + off, std::min(128, count - off));
        std::string result;
        bool complete = false;
        for (int i = 0; i < budget; ++i) {
            if (abort_work(&deadline)) throw std::runtime_error("Local writing cancelled or timed out.");
            const llama_token token = llama_sampler_sample(sampler.get(), ctx.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) { complete = true; break; }
            char piece[256];
            const int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (n < 0 || n > sizeof(piece)) throw std::runtime_error("Local output could not be decoded.");
            result.append(piece, n);
            decode(&token, 1);
        }
        if (!complete) throw std::runtime_error("Local output exceeded its limit; select a shorter passage.");
        if (result.empty()) throw std::runtime_error("Local model returned no text.");
        auto output = env->NewByteArray(static_cast<jsize>(result.size()));
        if (output) env->SetByteArrayRegion(output, 0, result.size(), reinterpret_cast<const jbyte *>(result.data()));
        return output;
#endif
    } catch (const std::exception &error) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
        return nullptr;
    }
}
