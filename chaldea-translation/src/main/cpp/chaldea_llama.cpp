#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <chrono>
#include <cstdint>
#include <string>
#include <vector>
#include <mutex>
#include "llama.h"
#include "chat.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "ChaldeaLlama", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "ChaldeaLlama", __VA_ARGS__)

namespace {
struct Engine {
    llama_model * model = nullptr;
    llama_context * context = nullptr;
    llama_batch_ext * batch = nullptr;
    common_chat_templates_ptr chatTemplates;
    int32_t context_size = 2048;
    int32_t threads = 3;
    int32_t last_prompt_tokens = 0;
    int32_t last_output_tokens = 0;
    int64_t last_prefill_ms = 0;
    int64_t last_first_token_ms = -1;
    int64_t last_generation_ms = 0;
    int32_t last_stop_reason = 0; // 1=EOS, 2=token limit, 3=decode error

    ~Engine() { unload(); }
    void unload() {
        chatTemplates.reset();
        if (batch) { llama_batch_ext_free(batch); batch = nullptr; }
        if (context) { llama_free(context); context = nullptr; }
        if (model) { llama_model_free(model); model = nullptr; }
    }
};

Engine * fromHandle(jlong handle) { return reinterpret_cast<Engine *>(handle); }
std::once_flag backendInitFlag;

jstring toJavaString(JNIEnv * env, const std::string & value);

struct JniCallback {
    JNIEnv * env = nullptr;
    jobject listener = nullptr;
    jmethodID method = nullptr;
};

bool reportLoadProgress(float progress, void * userData) {
    auto * callback = static_cast<JniCallback *>(userData);
    if (!callback || !callback->env || !callback->listener || !callback->method) return true;
    callback->env->CallVoidMethod(
        callback->listener, callback->method,
        static_cast<jint>(std::clamp(progress, 0.0f, 1.0f) * 100.0f));
    if (callback->env->ExceptionCheck()) {
        callback->env->ExceptionClear();
        return false;
    }
    return true;
}

void reportProgress(
        JNIEnv * env, jobject listener, jmethodID method,
        const char * stage, jint completed, jint total) {
    if (!listener || !method) return;
    jstring stageValue = env->NewStringUTF(stage);
    if (!stageValue) return;
    env->CallVoidMethod(listener, method, stageValue, completed, total);
    env->DeleteLocalRef(stageValue);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

void reportPartialText(JNIEnv * env, JniCallback * callback, const std::string & text) {
    if (!callback || !callback->listener || !callback->method) return;
    jstring snapshot = toJavaString(env, text);
    if (!snapshot) return;
    env->CallVoidMethod(callback->listener, callback->method, snapshot);
    env->DeleteLocalRef(snapshot);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

void appendUtf8(std::string & out, uint32_t cp) {
    if (cp <= 0x7F) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else {
        out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

// JNI GetStringUTFChars uses Modified UTF-8. llama.cpp expects standard UTF-8.
std::string fromJavaString(JNIEnv * env, jstring value) {
    if (!value) return {};
    const jsize length = env->GetStringLength(value);
    const jchar * chars = env->GetStringChars(value, nullptr);
    if (!chars) return {};
    std::string out;
    out.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            } else {
                cp = 0xFFFD;
            }
        } else if (cp >= 0xDC00 && cp <= 0xDFFF) {
            cp = 0xFFFD;
        }
        appendUtf8(out, cp);
    }
    env->ReleaseStringChars(value, chars);
    return out;
}

// Convert standard UTF-8 model output to UTF-16 before creating a Java String.
// This preserves supplementary CJK characters that NewStringUTF cannot represent.
jstring toJavaString(JNIEnv * env, const std::string & value) {
    std::vector<jchar> utf16;
    utf16.reserve(value.size());
    size_t i = 0;
    while (i < value.size()) {
        const uint8_t first = static_cast<uint8_t>(value[i]);
        uint32_t cp = 0xFFFD;
        size_t count = 1;
        if (first <= 0x7F) {
            cp = first;
        } else if ((first & 0xE0) == 0xC0 && i + 1 < value.size()) {
            const uint8_t b1 = static_cast<uint8_t>(value[i + 1]);
            if ((b1 & 0xC0) == 0x80) {
                cp = ((first & 0x1F) << 6) | (b1 & 0x3F);
                count = 2;
                if (cp < 0x80) cp = 0xFFFD;
            }
        } else if ((first & 0xF0) == 0xE0 && i + 2 < value.size()) {
            const uint8_t b1 = static_cast<uint8_t>(value[i + 1]);
            const uint8_t b2 = static_cast<uint8_t>(value[i + 2]);
            if ((b1 & 0xC0) == 0x80 && (b2 & 0xC0) == 0x80) {
                cp = ((first & 0x0F) << 12) | ((b1 & 0x3F) << 6) | (b2 & 0x3F);
                count = 3;
                if (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF)) cp = 0xFFFD;
            }
        } else if ((first & 0xF8) == 0xF0 && i + 3 < value.size()) {
            const uint8_t b1 = static_cast<uint8_t>(value[i + 1]);
            const uint8_t b2 = static_cast<uint8_t>(value[i + 2]);
            const uint8_t b3 = static_cast<uint8_t>(value[i + 3]);
            if ((b1 & 0xC0) == 0x80 && (b2 & 0xC0) == 0x80 && (b3 & 0xC0) == 0x80) {
                cp = ((first & 0x07) << 18) | ((b1 & 0x3F) << 12) |
                     ((b2 & 0x3F) << 6) | (b3 & 0x3F);
                count = 4;
                if (cp < 0x10000 || cp > 0x10FFFF) cp = 0xFFFD;
            }
        }
        i += count;
        if (cp <= 0xFFFF) {
            utf16.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeCreate(JNIEnv *, jobject) {
    std::call_once(backendInitFlag, [] { llama_backend_init(); });
    return reinterpret_cast<jlong>(new Engine());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeLoad(
        JNIEnv * env, jobject, jlong handle, jstring jpath, jint contextSize, jint threads, jobject listener) {
    Engine * engine = fromHandle(handle);
    if (!engine || !jpath) return JNI_FALSE;
    const std::string path = fromJavaString(env, jpath);
    if (path.empty()) return JNI_FALSE;

    engine->unload();
    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0;
    JniCallback loadCallback;
    if (listener) {
        loadCallback.env = env;
        loadCallback.listener = listener;
        jclass listenerClass = env->GetObjectClass(listener);
        loadCallback.method = env->GetMethodID(listenerClass, "onProgress", "(I)V");
        env->DeleteLocalRef(listenerClass);
        if (!loadCallback.method) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            engine->unload();
            return JNI_FALSE;
        }
        modelParams.progress_callback = reportLoadProgress;
        modelParams.progress_callback_user_data = &loadCallback;
    }
    const auto loadStart = std::chrono::steady_clock::now();
    engine->model = llama_model_load_from_file(path.c_str(), modelParams);
    if (!engine->model) {
        LOGE("Could not load selected GGUF model");
        return JNI_FALSE;
    }

    try {
        engine->chatTemplates = common_chat_templates_init(engine->model, "");
    } catch (const std::exception & error) {
        LOGE("Could not initialize model chat template: %s", error.what());
        engine->unload();
        return JNI_FALSE;
    }
    if (!engine->chatTemplates) {
        LOGE("Model did not provide a usable chat-template runtime");
        engine->unload();
        return JNI_FALSE;
    }

    engine->context_size = std::clamp(contextSize, 512, 4096);
    engine->threads = std::clamp(threads, 1, 4);
    llama_context_params params = llama_context_default_params();
    params.n_ctx = engine->context_size;
    params.n_batch = std::min<uint32_t>(256, engine->context_size);
    params.n_ubatch = std::min<uint32_t>(128, params.n_batch);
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
        LOGE("Could not create llama batch");
        return JNI_FALSE;
    }
    const auto loadMs = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - loadStart).count();
    LOGI("Model loaded: context=%d threads=%d load_ms=%lld", engine->context_size,
         engine->threads, static_cast<long long>(loadMs));
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeGenerate(
        JNIEnv * env, jobject, jlong handle, jstring jprompt, jint maxTokens, jfloat temperature,
        jobject progressListener, jobject listener) {
    Engine * engine = fromHandle(handle);
    if (!engine || !engine->model || !engine->context || !engine->batch ||
        !engine->chatTemplates || !jprompt) return toJavaString(env, "");

    const std::string prompt = fromJavaString(env, jprompt);
    if (prompt.empty()) return toJavaString(env, "");

    llama_memory_clear(llama_get_memory(engine->context), false);
    common_chat_templates_inputs templateInputs;
    common_chat_msg userMessage;
    userMessage.role = "user";
    userMessage.content = prompt;
    templateInputs.messages.push_back(std::move(userMessage));
    templateInputs.add_generation_prompt = true;
    templateInputs.use_jinja = true;
    templateInputs.enable_thinking = false;
    templateInputs.chat_template_kwargs["enable_thinking"] = "false";

    std::string formattedPrompt;
    try {
        const common_chat_params formatted = common_chat_templates_apply(
            engine->chatTemplates.get(), templateInputs);
        formattedPrompt = formatted.prompt.str();
    } catch (const std::exception & error) {
        LOGE("Chat-template formatting failed: %s", error.what());
        return toJavaString(env, "");
    }
    if (formattedPrompt.empty()) {
        LOGE("Chat-template produced an empty prompt");
        return toJavaString(env, "");
    }

    jmethodID progressMethod = nullptr;
    if (progressListener) {
        jclass progressClass = env->GetObjectClass(progressListener);
        progressMethod = env->GetMethodID(
            progressClass, "onProgress", "(Ljava/lang/String;II)V");
        env->DeleteLocalRef(progressClass);
        if (!progressMethod && env->ExceptionCheck()) env->ExceptionClear();
    }

    const llama_vocab * vocab = llama_model_get_vocab(engine->model);
    const int32_t needed = -llama_tokenize(
        vocab, formattedPrompt.c_str(), static_cast<int32_t>(formattedPrompt.size()),
        nullptr, 0, true, true);
    engine->last_prompt_tokens = 0;
    engine->last_output_tokens = 0;
    engine->last_prefill_ms = 0;
    engine->last_first_token_ms = -1;
    engine->last_generation_ms = 0;
    engine->last_stop_reason = 0;
    if (needed <= 0 || needed >= engine->context_size - 8) {
        LOGE("Prompt token count is outside context: tokens=%d context=%d",
             needed, engine->context_size);
        return toJavaString(env, "");
    }
    engine->last_prompt_tokens = needed;
    std::vector<llama_token> tokens(static_cast<size_t>(needed));
    if (llama_tokenize(vocab, formattedPrompt.c_str(),
            static_cast<int32_t>(formattedPrompt.size()), tokens.data(), needed, true, true) < 0) {
        LOGE("Prompt tokenization failed");
        return toJavaString(env, "");
    }

    // Prefill in chunks no larger than n_batch. The old path submitted the
    // complete prompt as one batch even though n_batch was capped at 512.
    const int32_t prefillBatchSize = std::min<int32_t>(256, engine->context_size);
    const auto prefillStart = std::chrono::steady_clock::now();
    for (int32_t start = 0; start < needed; start += prefillBatchSize) {
        llama_batch_ext_clear(engine->batch);
        const int32_t end = std::min(needed, start + prefillBatchSize);
        for (int32_t i = start; i < end; ++i) {
            const int32_t idx = llama_batch_ext_add_token(engine->batch, 0, tokens[static_cast<size_t>(i)]);
            const llama_pos pos = i;
            llama_batch_ext_set_pos(engine->batch, idx, &pos);
            if (i == needed - 1) llama_batch_ext_set_output_logits(engine->batch, idx, true);
        }
        if (llama_process(engine->context, LLAMA_PROCESS_TYPE_DECODE, engine->batch) != 0) {
            LOGE("Prompt prefill failed at token %d/%d", end, needed);
            return toJavaString(env, "");
        }
        reportProgress(env, progressListener, progressMethod, "prefill", end, needed);
    }
    const auto prefillMs = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - prefillStart).count();
    engine->last_prefill_ms = prefillMs;

    auto sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (!sampler) {
        LOGE("Could not initialize sampler");
        return toJavaString(env, "");
    }
    if (temperature <= 0.001f) {
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(
            std::clamp(static_cast<float>(temperature), 0.05f, 1.5f)));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    std::string output;
    int32_t position = needed;
    const int32_t remaining = engine->context_size - needed - 1;
    const int32_t limit = std::clamp(static_cast<int32_t>(maxTokens), 1, std::min(512, remaining));
    int32_t generated = 0;
    int64_t firstTokenMs = -1;
    JniCallback streamCallback;
    if (listener) {
        streamCallback.env = env;
        streamCallback.listener = listener;
        jclass listenerClass = env->GetObjectClass(listener);
        streamCallback.method = env->GetMethodID(listenerClass, "onPartialText", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(listenerClass);
        if (!streamCallback.method && env->ExceptionCheck()) env->ExceptionClear();
    }
    const auto generationStart = std::chrono::steady_clock::now();
    bool reachedEog = false;
    bool decodeFailed = false;
    reportProgress(env, progressListener, progressMethod, "decode", 0, limit);
    for (int32_t i = 0; i < limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler, engine->context, -1);
        if (firstTokenMs < 0) {
            firstTokenMs = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - generationStart).count();
        }
        if (llama_vocab_is_eog(vocab, token)) {
            reachedEog = true;
            break;
        }
        char piece[512];
        const int32_t n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
        if (n > 0) output.append(piece, static_cast<size_t>(n));
        ++generated;
        if (streamCallback.method && (generated % 4 == 0 || i + 1 == limit)) {
            reportPartialText(env, &streamCallback, output);
        }
        if (generated % 4 == 0 || i + 1 == limit) {
            reportProgress(env, progressListener, progressMethod, "decode", generated, limit);
        }
        if (i + 1 < limit) {
            llama_batch_ext_clear(engine->batch);
            const int32_t idx = llama_batch_ext_add_token(engine->batch, 0, token);
            const llama_pos pos = position++;
            llama_batch_ext_set_pos(engine->batch, idx, &pos);
            llama_batch_ext_set_output_logits(engine->batch, idx, true);
            if (llama_process(engine->context, LLAMA_PROCESS_TYPE_DECODE, engine->batch) != 0) {
                LOGE("Decode failed after generated token %d", generated);
                decodeFailed = true;
                break;
            }
        }
    }
    if (streamCallback.method) reportPartialText(env, &streamCallback, output);
    const auto generationMs = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - generationStart).count();
    llama_sampler_free(sampler);
    engine->last_output_tokens = generated;
    engine->last_first_token_ms = firstTokenMs;
    engine->last_generation_ms = generationMs;
    engine->last_stop_reason = decodeFailed ? 3 : (reachedEog ? 1 : 2);
    const double tokensPerSecond = generationMs > 0
        ? (static_cast<double>(generated) * 1000.0 / static_cast<double>(generationMs)) : 0.0;
    LOGI("Inference complete: prompt_tokens=%d output_tokens=%d prefill_ms=%lld first_token_ms=%lld generation_ms=%lld tok_s=%.2f stop_reason=%d",
         needed, generated, static_cast<long long>(prefillMs), static_cast<long long>(firstTokenMs),
         static_cast<long long>(generationMs), tokensPerSecond, engine->last_stop_reason);
    return toJavaString(env, output);
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_dev_chaldea_translation_NativeLlamaEngine_nativeLastMetrics(
        JNIEnv * env, jobject, jlong handle) {
    Engine * engine = fromHandle(handle);
    const jlong values[7] = {
        engine ? engine->last_prompt_tokens : 0,
        engine ? engine->last_output_tokens : 0,
        engine ? engine->last_prefill_ms : 0,
        engine ? engine->last_first_token_ms : -1,
        engine ? engine->last_generation_ms : 0,
        engine ? engine->threads : 0,
        engine ? engine->last_stop_reason : 0
    };
    jlongArray result = env->NewLongArray(7);
    if (result) env->SetLongArrayRegion(result, 0, 7, values);
    return result;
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
