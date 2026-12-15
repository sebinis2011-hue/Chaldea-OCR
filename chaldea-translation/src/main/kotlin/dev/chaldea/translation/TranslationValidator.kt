package dev.chaldea.translation

data class TranslationValidation(
    val valid: Boolean,
    val errors: List<String>,
    val warnings: List<String>,
)

object TranslationValidator {
    fun validate(source: String, translation: String, glossary: FateGlossary): TranslationValidation {
        val errors = mutableListOf<String>()
        if (source.isBlank()) errors += "El texto original esta vacio o no es valido."
        if (translation.isBlank()) errors += "La traduccion esta vacia o no es valida."
        if (errors.isNotEmpty()) return TranslationValidation(false, errors, emptyList())

        if (glossary.fixedTermsEnabled()) {
            for (term in glossary.relevant(source)) {
                if (term.mode in listOf("fixed", "preserve") && !containsTerm(translation, term.target)) {
                    errors += "Terminologia obligatoria ausente: ${term.target}"
                }
            }
        }
        val sourceLines = source.lineSequence().filter { it.isNotBlank() }.count()
        val translatedLines = translation.lineSequence().filter { it.isNotBlank() }.count()
        val warnings = mutableListOf<String>()
        if (sourceLines > 1 && translatedLines < sourceLines) {
            warnings += "La traduccion tiene menos lineas no vacias que el original."
        }
        val seen = mutableSetOf<String>()
        translation.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val normalized = line.trim()
            if (!seen.add(normalized.lowercase())) warnings += "Posible linea repetida: $normalized"
        }
        return TranslationValidation(errors.isEmpty(), errors, warnings)
    }

    private fun containsTerm(text: String, term: String): Boolean {
        if (text.isEmpty() || term.isEmpty()) return false
        if (term.all { !it.isLetterOrDigit() && !it.isWhitespace() }) return term in text
        if (term.all { it.code < 128 }) {
            return Regex("(?<!\\\\w)${Regex.escape(term)}(?!\\\\w)", RegexOption.IGNORE_CASE).containsMatchIn(text)
        }
        return text.contains(term, ignoreCase = true)
    }
}

/** In-process inference contract implemented by the Android llama.cpp JNI adapter. */
interface LocalInferenceEngine : AutoCloseable {
    val isModelLoaded: Boolean
    suspend fun loadModel(modelPath: String, contextSize: Int, threads: Int)
    suspend fun generate(prompt: String, maxTokens: Int, temperature: Float = 0f): String
    suspend fun unloadModel()
    override fun close()
}
