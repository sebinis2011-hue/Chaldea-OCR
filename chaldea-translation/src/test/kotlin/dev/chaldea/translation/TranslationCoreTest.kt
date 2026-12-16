package dev.chaldea.translation

import org.junit.Assert.*
import org.junit.Test

class TranslationCoreTest {
    private val glossary = FateGlossary.fromJson(
        javaClass.classLoader!!.getResource("fate.json")!!.readText()
    )

    @Test fun selectsOnlyRelevantFixedTerms() {
        val prompt = TranslationPromptBuilder.build("Master, use your Command Spell.", glossary)
        assertTrue(prompt.contains("Terminology mapping: Master -> Master."))
        assertTrue(prompt.contains("Terminology mapping: Command Spell -> Command Spell."))
        assertFalse(prompt.contains("Noble Phantasm"))
    }

    @Test fun selectsJapaneseTerms() {
        val prompt = TranslationPromptBuilder.build("令呪を使ってください。", glossary)
        assertTrue(prompt.contains("Terminology mapping: 令呪 -> Command Spell."))
    }

    @Test fun contentProfilesAreDistinct() {
        assertTrue(TranslationPromptBuilder.build("Wait!", glossary).contains("video-game dialogue"))
        assertTrue(TranslationPromptBuilder.build("The sky darkened.", glossary, TranslationContentType.NARRATION).contains("literary video-game narration"))
        assertTrue(TranslationPromptBuilder.build("I knew it.", glossary, TranslationContentType.THOUGHT).contains("internal thoughts"))
        assertTrue(TranslationPromptBuilder.build("Deals damage.", glossary, TranslationContentType.ABILITY).contains("ability description"))
    }

    @Test fun indexTranslatePromptUsesCompactOfficialInstructionAndGlossary() {
        val source = "1. 令呪を使ってください。\\n2. Master, hurry!"
        val prompt = TranslationPromptBuilder.buildForIndexTranslate(source, glossary)

        assertTrue(prompt.startsWith("请将以下文本翻译为西班牙语（拉丁美洲）"))
        assertTrue(prompt.contains("〖源文〗"))
        assertTrue(prompt.contains(source))
        assertTrue(prompt.contains("令呪 → Command Spell"))
        assertTrue(prompt.contains("Master → Master"))
        assertTrue(prompt.contains("保留每行编号、顺序和换行"))
        assertTrue(prompt.length < 900)
        assertFalse(prompt.contains("Target language: natural, neutral Latin American Spanish"))
    }

    @Test fun validationFindsMissingFixedTerms() {
        val result = TranslationValidator.validate(
            "Noble Phantasm activated.", "El poder se ha activado.", glossary
        )
        assertFalse(result.valid)
        assertTrue(result.errors.any { it.contains("Noble Phantasm") })
    }

    @Test fun validationRequiresWholeAsciiTermsInsteadOfSubstrings() {
        val result = TranslationValidator.validate("Master arrived.", "El Mastery llegó.", glossary)
        assertFalse(result.valid)
        assertTrue(result.errors.any { it.contains("Master") })
    }

    @Test fun validationAcceptsWholeAsciiTermsCaseInsensitively() {
        val result = TranslationValidator.validate("Master arrived.", "El MASTER llegó.", glossary)
        assertTrue(result.valid)
    }

    @Test fun validationWarnsAboutRepeatedLines() {
        val result = TranslationValidator.validate("Hello.", "Hola.\nHola.", glossary)
        assertTrue(result.warnings.any { it.contains("repetida") })
    }
}
