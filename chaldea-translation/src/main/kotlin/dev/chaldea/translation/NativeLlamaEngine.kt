package dev.chaldea.translation

/**
 * In-process llama.cpp runtime. The native build is pinned to an upstream commit
 * and currently uses the CPU backend as the portable Android baseline.
 */
class NativeLlamaEngine : LocalInferenceEngine {
    private var handle: Long
    @Volatile private var loaded = false

    init {
        System.loadLibrary("chaldea_llama")
        handle = nativeCreate()
        check(handle != 0L) { "No se pudo inicializar el motor local." }
    }

    override val isModelLoaded: Boolean get() = loaded

    @Synchronized
    override suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int) {
        require(modelPath.endsWith(".gguf", ignoreCase = true)) { "Selecciona un modelo GGUF." }
        require(contextSize in 512..4096) { "El contexto debe estar entre 512 y 4096." }
        check(nativeLoad(handle, modelPath, contextSize, threads)) {
            "No se pudo cargar el modelo GGUF. Comprueba que el archivo esté completo y que haya memoria disponible."
        }
        loaded = true
    }

    @Synchronized
    override suspend fun generate(prompt: String, maxTokens: Int, temperature: Float): String {
        check(loaded) { "Primero debes cargar un modelo." }
        require(prompt.isNotBlank()) { "El prompt está vacío." }
        return nativeGenerate(handle, prompt, maxTokens, temperature).orEmpty()
    }

    @Synchronized
    override suspend fun unloadModel() {
        if (loaded) nativeUnload(handle)
        loaded = false
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
            loaded = false
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeLoad(handle: Long, modelPath: String, contextSize: Int, threads: Int): Boolean
    private external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, temperature: Float): String?
    private external fun nativeUnload(handle: Long)
    private external fun nativeDestroy(handle: Long)
}
