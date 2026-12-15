#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include <vector>
#include <mutex>
#include "llama.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "ChaldeaLlama", __VA_ARGS__)

namespace {
struct Engine {
    llama_model * model = nullptr;
    llama_context * context = nullptr;
    llama_batch_ext * batch = nullptr;
    int32_t context_size = 2048;
    int32_t threads = 3;

    ~Engine() { unload(); }
    void unload() {
        if (batch) { llama_batch_ext_free(batch); batch = nullptr; }
        if (context) { llama_free(context); context = nullptr; }
        if (model) { llama_model_free(model); model = nullptr; }
    }
};

Engine * fromHandle(jlong handle) { return reinterpret_cast<Engine *>(handle); }
std::once_flag backendInitFlag;
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeCreate(JNIEnv *, jobject) {
    std::call_once(backendInitFlag, [] { llama_backend_init(); });
    return reinterpret_cast<jlong>(new Engine());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeLoad(
        JNIEnv * env, jobject, jlong handle, jstring jpath, jint contextSize, jint threads) {
    Engine * engine = fromHandle(handle);
    if (!engine || !jpath) return JNI_FALSE;
    const char * path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return JNI_FALSE;

    engine->unload();
    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0; // CPU baseline; no unsupported GPU assumption.
    engine->model = llama_model_load_from_file(path, modelParams);
    env->ReleaseStringUTFChars(jpath, path);
    if (!engine->model) {
        LOGE("Could not load selected GGUF model");
        return JNI_FALSE;
    }

    engine->context_size = std::clamp(contextSize, 512, 4096);
    engine->threads = std::clamp(threads, 1, 4);
    llama_context_params params = llama_context_default_params();
    params.n_ctx = engine->context_size;
    params.n_batch = std::min<uint32_t>(512, engine->context_size);
    params.n_ubatch = std::min<uint32_t>(256, params.n_batch);
    params.n_threads = engine->threads;
    params.n_threads_batch = engine->threads;
    engine->context = llama_init_from_model(engine->model, params);
    if (!engine->context) {
        engine->unload();
        LOGE("Could not create llama context");
        return JNI_FALSE;
    }

    engine->batch = llama_batch_ext_init(engine->context);
    if (!engine->batch) {
        engine->unload();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeGenerate(
        JNIEnv * env, jobject, jlong handle, jstring jprompt, jint maxTokens, jfloat temperature) {
    Engine * engine = fromHandle(handle);
    if (!engine || !engine->model || !engine->context || !engine->batch || !jprompt) return nullptr;
    const char * promptChars = env->GetStringUTFChars(jprompt, nullptr);
    if (!promptChars) return nullptr;
    std::string prompt(promptChars);
    env->ReleaseStringUTFChars(jprompt, promptChars);

    // Each OCR region is an independent translation request. Never leak KV-cache
    // state from the previous region into the next one.
    llama_memory_clear(llama_get_memory(engine->context), false);
    const llama_vocab * vocab = llama_model_get_vocab(engine->model);
    // Respect the GGUF model chat template when one is available.
    std::string formattedPrompt = prompt;
    const char * chatTemplate = llama_model_chat_template(engine->model, nullptr);
    if (chatTemplate && chatTemplate[0] != '\\0') {
        llama_chat_message message = {"user", prompt.c_str()};
        const int32_t required = llama_chat_apply_template(chatTemplate, &message, 1, true, nullptr, 0);
        if (required > 0) {
            std::vector<char> formatted((size_t) required + 1);
            const int32_t written = llama_chat_apply_template(chatTemplate, &message, 1, true, formatted.data(), (int32_t) formatted.size());
            if (written > 0 && written <= (int32_t) formatted.size()) formattedPrompt.assign(formatted.data(), (size_t) written);
        }
    }
    const int32_t needed = -llama_tokenize(vocab, formattedPrompt.c_str(), (int32_t) formattedPrompt.size(), nullptr, 0, true, true);
    if (needed <= 0 || needed >= engine->context_size - 8) return env->NewStringUTF("");
    std::vector<llama_token> tokens((size_t) needed);
    if (llama_tokenize(vocab, formattedPrompt.c_str(), (int32_t) formattedPrompt.size(), tokens.data(), needed, true, true) < 0) return env->NewStringUTF("");

    llama_batch_ext_clear(engine->batch);
    for (int32_t i = 0; i < needed; ++i) {
        const int32_t idx = llama_batch_ext_add_token(engine->batch, 0, tokens[(size_t)i]);
        const llama_pos pos = i;
        llama_batch_ext_set_pos(engine->batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(engine->batch, needed - 1, true);

    if (llama_process(engine->context, LLAMA_PROCESS_TYPE_DECODE, engine->batch) != 0) return env->NewStringUTF("");
    auto samplerParams = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(samplerParams);
    if (temperature <= 0.001f) {
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(std::clamp((float)temperature, 0.05f, 1.5f)));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    std::string output;
    int32_t position = needed;
    const int32_t limit = std::clamp((int32_t)maxTokens, 1, std::min(512, engine->context_size - needed - 1));
    for (int32_t i = 0; i < limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler, engine->context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[512];
        const int32_t n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
        if (n > 0) output.append(piece, (size_t)n);

        llama_batch_ext_clear(engine->batch);
        const int32_t idx = llama_batch_ext_add_token(engine->batch, 0, token);
        const llama_pos pos = position++;
        llama_batch_ext_set_pos(engine->batch, idx, &pos);
        llama_batch_ext_set_output_logits(engine->batch, 0, true);
        if (llama_process(engine->context, LLAMA_PROCESS_TYPE_DECODE, engine->batch) != 0) break;
    }
    llama_sampler_free(sampler);
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeUnload(JNIEnv *, jobject, jlong handle) {
    Engine * engine = fromHandle(handle);
    if (engine) engine->unload();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeDestroy(JNIEnv *, jobject, jlong handle) {
    delete fromHandle(handle);
}
