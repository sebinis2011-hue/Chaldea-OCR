package dev.chaldea.ocr.demo

internal object LlamaNative {
    init { System.loadLibrary("chaldea_llama_jni") }
    external fun loadModel(path: String, contextSize: Int, threads: Int): Boolean
    external fun generate(prompt: String, maxTokens: Int): String
    external fun unloadModel()
}
