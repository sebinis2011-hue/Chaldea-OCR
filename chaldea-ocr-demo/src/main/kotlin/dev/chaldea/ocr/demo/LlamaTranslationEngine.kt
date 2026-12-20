package dev.chaldea.ocr.demo

import android.content.Context
import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextBounds
import org.json.JSONObject
import java.io.File

/** Fully on-device translation through llama.cpp JNI and the bundled Fate glossary. */
internal class LlamaTranslationEngine(private val context: Context) : AutoCloseable {
    private data class GlossaryTerm(val sources: List<String>, val target: String, val mode: String)
    private var loaded = false
    private val terms: List<GlossaryTerm> by lazy { loadGlossary() }

    fun load(model: File) {
        require(model.isFile && model.length() > 0L) { "El archivo GGUF no existe o está vacío." }
        LlamaNative.loadModel(model.absolutePath, 1024, Runtime.getRuntime().availableProcessors().coerceAtMost(4))
        loaded = true
    }

    fun isLoaded(): Boolean = loaded

    fun translateDetailed(result: OcrResult): List<TranslatedBlock> {
        check(loaded) { "Importa un modelo GGUF antes de traducir." }
        val selected = result.regions.filter { it.text.isNotBlank() }.take(32)
        require(selected.isNotEmpty()) { "El OCR no produjo texto traducible." }
        return selected.map { region ->
            val matches = terms.filter { term ->
                term.sources.any { alias -> containsAlias(region.text, alias) }
            }
            val glossary = matches.joinToString("\n") { "- ${it.sources.first()} = ${it.target}" }
            val prompt = buildString {
                append("You are a professional Japanese-English to Latin American Spanish video game translator. ")
                append("Translate the user's game text faithfully. Preserve character names, honorifics, line breaks, ")
                append("tone, punctuation and meaning. Do not explain or add commentary. ")
                if (glossary.isNotBlank()) {
                    append("MANDATORY GLOSSARY. Use these exact Spanish forms and never translate them differently:\n")
                    append(glossary).append("\n")
                }
                append("\nTEXT TO TRANSLATE:\n").append(region.text)
            }
            val translated = LlamaNative.generate(prompt, 256).trim()
            require(translated.isNotBlank()) { "El modelo devolvió una traducción vacía." }
            val missing = matches.filter { it.mode in setOf("fixed", "preserve") && !containsAlias(translated, it.target) }
            TranslatedBlock(
                originalText = region.text,
                translation = translated,
                bounds = TextBounds(region.bounds.left, region.bounds.top, region.bounds.right, region.bounds.bottom),
                valid = missing.isEmpty(),
                errors = missing.map { "Terminología obligatoria ausente: ${it.target}" },
            )
        }
    }

    private fun loadGlossary(): List<GlossaryTerm> {
        val json = context.assets.open("glossary/fate.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(json)
        val array = root.getJSONArray("terms")
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val source = item.opt("source")
                val sources = when (source) {
                    is String -> listOf(source)
                    is org.json.JSONArray -> (0 until source.length()).mapNotNull { source.optString(it).takeIf(String::isNotBlank) }
                    else -> emptyList()
                }
                val target = item.optString("target").trim()
                if (sources.isNotEmpty() && target.isNotBlank()) {
                    add(GlossaryTerm(sources, target, item.optString("mode", "hint")))
                }
            }
        }
    }

    private fun containsAlias(text: String, alias: String): Boolean {
        if (alias.isBlank()) return false
        if (alias.all { it.code < 128 && !it.isLetterOrDigit() && !it.isWhitespace() }) return text.contains(alias)
        return if (alias.all { it.code < 128 }) {
            Regex("(?<![\\w])" + Regex.escape(alias) + "(?![\\w])", RegexOption.IGNORE_CASE).containsMatchIn(text)
        } else text.contains(alias, ignoreCase = true)
    }

    override fun close() {
        if (loaded) {
            runCatching { LlamaNative.unloadModel() }
            loaded = false
        }
    }
}
