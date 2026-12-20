package dev.chaldea.ocr.demo

import dev.chaldea.ocr.TextBounds

data class TranslatedBlock(
    val originalText: String,
    val translation: String,
    val bounds: TextBounds,
    val valid: Boolean = true,
    val errors: List<String> = emptyList(),
)
