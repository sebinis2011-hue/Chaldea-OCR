#include <jni.h>
#include <android/log.h>
#include <llama.h>
#include <algorithm>
#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "ChaldeaLlama"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_mutex;
llama_model * g_model = nullptr;
llama_context * g_context = nullptr;
llama_sampler * g_sampler = nullptr;

void release_locked() {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}
void throw_java(JNIEnv * env, const char * message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls) env->ThrowNew(cls, message);
}
std::string from_java(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_chaldea_ocr_demo_LlamaNative_loadModel(JNIEnv * env, jobject, jstring path, jint context_size, jint threads) {
    std::lock_guard<std::mutex> lock(g_mutex);
    release_locked();
    const std::string model_path = from_java(env, path);
    if (model_path.empty()) { throw_java(env, "Ruta de modelo GGUF vacía."); return JNI_FALSE; }

    static std::once_flag backend_once;
    std::call_once(backend_once, [] { llama_backend_init(); });

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0; // CPU baseline; GPU offload is enabled only after device validation.
    g_model = llama_model_load_from_file(model_path.c_str(), model_params);
    if (!g_model) { throw_java(env, "No se pudo cargar el modelo GGUF. Comprueba el formato y el espacio disponible."); return JNI_FALSE; }

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = static_cast<uint32_t>(std::max(512, std::min(4096, context_size)));
    ctx_params.n_batch = 512;
    ctx_params.n_ubatch = 512;
    ctx_params.n_threads = std::max(2, std::min(6, threads));
    ctx_params.n_threads_batch = ctx_params.n_threads;
    g_context = llama_init_from_model(g_model, ctx_params);
    if (!g_context) {
        release_locked();
        throw_java(env, "No se pudo crear el contexto de inferencia.");
        return JNI_FALSE;
    }
    g_sampler = llama_sampler_init_greedy();
    if (!g_sampler) {
        release_locked();
        throw_java(env, "No se pudo inicializar el sampler.");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_chaldea_ocr_demo_LlamaNative_generate(JNIEnv * env, jobject, jstring prompt, jint max_tokens) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_context || !g_sampler) {
        throw_java(env, "Primero importa y carga un modelo GGUF.");
        return nullptr;
    }
    const std::string input = from_java(env, prompt);
    if (input.empty()) { throw_java(env, "El texto para traducir está vacío."); return nullptr; }

    llama_memory_clear(llama_get_memory(g_context), true);
    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    llama_chat_message message = {"user", input.c_str()};
    const int32_t formatted_size = llama_chat_apply_template(llama_model_chat_template(g_model, nullptr), &message, 1, true, nullptr, 0);
    std::string formatted = input;
    if (formatted_size > 0) {
        std::vector<char> chat_prompt(static_cast<size_t>(formatted_size) + 1);
        const int32_t written = llama_chat_apply_template(llama_model_chat_template(g_model, nullptr), &message, 1, true,
                                                           chat_prompt.data(), static_cast<int32_t>(chat_prompt.size()));
        if (written > 0) formatted.assign(chat_prompt.data(), static_cast<size_t>(written));
    }
    std::vector<llama_token> tokens(std::max<size_t>(1024, formatted.size() * 2));
    int32_t count = llama_tokenize(vocab, formatted.c_str(), static_cast<int32_t>(formatted.size()),
                                   tokens.data(), static_cast<int32_t>(tokens.size()), true, false);
    if (count < 0) {
        tokens.resize(static_cast<size_t>(-count));
        count = llama_tokenize(vocab, formatted.c_str(), static_cast<int32_t>(formatted.size()),
                               tokens.data(), static_cast<int32_t>(tokens.size()), true, false);
    }
    if (count <= 0 || static_cast<uint32_t>(count) > llama_n_ctx(g_context)) {
        throw_java(env, "El prompt supera el contexto disponible del modelo.");
        return nullptr;
    }
    tokens.resize(static_cast<size_t>(count));
    llama_batch batch = llama_batch_get_one(tokens.data(), count);
    if (llama_decode(g_context, batch) != 0) {
        throw_java(env, "Falló la evaluación del prompt.");
        return nullptr;
    }

    std::string output;
    const int limit = std::max(1, std::min(512, static_cast<int>(max_tokens)));
    for (int i = 0; i < limit; ++i) {
        const llama_token token = llama_sampler_sample(g_sampler, g_context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[8192];
        const int32_t piece_size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
        if (piece_size > 0) output.append(piece, static_cast<size_t>(piece_size));
        llama_token next = token;
        batch = llama_batch_get_one(&next, 1);
        if (llama_decode(g_context, batch) != 0) break;
    }
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_dev_chaldea_ocr_demo_LlamaNative_unloadModel(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    release_locked();
}
