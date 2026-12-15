package dev.chaldea.translation

import org.json.JSONObject
import android.content.res.AssetManager

enum class TranslationContentType(val wireValue: String) {
    DIALOGUE("dialogue"), NARRATION("narration"), THOUGHT("thought"), ABILITY("ability")
    /**
     * Compact prompt aligned with the official Index-Translate instruction format.
     * Keep the OCR batch short: repeating long English constraints adds prefill
     * cost on mobile without improving the model's core translation task.
     */
    fun buildForIndexTranslate(
        source: String,
        glossary: FateGlossary,
        contentType: TranslationContentType = TranslationContentType.DIALOGUE,
    ): String {
        require(source.isNotBlank()) { "El texto que se va a traducir esta vacio." }
        val hardRules = mutableListOf(
            "保留每行编号、顺序和换行。不得遗漏、添加、总结或重复任何内容。",
            "保留人物、地点、职阶和专有名词；术语表中指定的译法必须严格遵守。"
        )
        glossary.relevant(source)
            .filter { it.mode in listOf("fixed", "preserve") && glossary.fixedTermsEnabled() }
            .forEach { term ->
                term.sources.forEach { hardRules += "$it → ${term.target}" }
            }

        val styleNote = when (contentType) {
            TranslationContentType.DIALOGUE -> "使用自然的拉丁美洲西班牙语，保留角色语气、口语节奏、讽刺和幽默。"
            TranslationContentType.NARRATION -> "使用自然流畅的拉丁美洲西班牙语叙述，保留原文氛围和节奏。"
            TranslationContentType.THOUGHT -> "保留角色内心独白的语气、犹豫和情绪。"
            TranslationContentType.ABILITY -> "准确保留技能效果、条件、限制和因果关系。"
        }
        return buildString {
            append("请将以下文本翻译为西班牙语（拉丁美洲），直接输出译文，不要进行任何解释。")
            append("\\n\\n〖源文〗\\n")
            append(source)
            append("\\n\\n1. 〖硬性要求〗")
            append(hardRules.joinToString("；"))
            append("\\n2. 〖注意〗")
            append(styleNote)
            append(" 这是Fate/Grand Order游戏文本。")
            append("\\n只输出译文。")
        }
    }
}

data class GlossaryTerm(
    val id: String,
    val sources: List<String>,
    val target: String,
    val mode: String,
    val notes: String? = null,
)

class FateGlossary private constructor(
    private val terms: List<GlossaryTerm>,
    private val rules: JSONObject,
    val version: String,
) {
    companion object {
        fun fromAssets(assets: AssetManager): FateGlossary =
            assets.open("fate.json").bufferedReader(Charsets.UTF_8).use { fromJson(it.readText()) }

        fun fromJson(json: String): FateGlossary {
            val root = JSONObject(json)
            val metadata = root.optJSONObject("metadata") ?: JSONObject()
            val ruleSet = root.optJSONObject("rules") ?: JSONObject()
            val array = root.optJSONArray("terms")
            val parsed = buildList {
                if (array != null) for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val raw = item.opt("source")
                    val sources = when (raw) {
                        is String -> listOf(raw)
                        is org.json.JSONArray -> (0 until raw.length()).mapNotNull { raw.optString(it).takeIf(String::isNotBlank) }
                        else -> emptyList()
                    }
                    val target = item.optString("target")
                    if (sources.isNotEmpty() && target.isNotBlank()) add(
                        GlossaryTerm(item.optString("id"), sources, target, item.optString("mode"), item.optString("notes").takeIf(String::isNotBlank))
                    )
                }
            }
            return FateGlossary(parsed, ruleSet, metadata.optString("version", "unknown"))
        }
    }

    internal fun relevant(source: String): List<GlossaryTerm> =
        terms.filter { term -> term.sources.any { containsSource(source, it) } }

    internal fun fixedTermsEnabled() = rules.optBoolean("preserve_fixed_terms", true)
    internal fun contextualTermsEnabled() = rules.optBoolean("respect_context", true)
    internal fun hasRule(key: String, default: Boolean) = rules.optBoolean(key, default)

    private fun containsSource(text: String, term: String): Boolean {
        if (term.isBlank()) return false
        if (term.all { it.code < 128 }) {
            return Regex("(?<!\\w)${Regex.escape(term)}(?!\\w)", RegexOption.IGNORE_CASE).containsMatchIn(text)
        }
        return text.contains(term, ignoreCase = true)
    }
}

object TranslationPromptBuilder {
    private data class Profile(val genre: String, val note: String)

    private val profiles = mapOf(
        TranslationContentType.DIALOGUE to Profile("video-game dialogue", "Render the exchange as natural spoken dialogue. Preserve each speaker's individual voice, social register, sarcasm, irony, humor, subtext, emotional intent, and conversational rhythm."),
        TranslationContentType.NARRATION to Profile("literary video-game narration", "Use fluent literary prose. Preserve atmosphere, imagery, pacing, descriptive detail, and narrative continuity; avoid flat or mechanical phrasing."),
        TranslationContentType.THOUGHT to Profile("a character's internal thoughts", "Preserve the character's inner voice, uncertainty, emotion, contradictions, self-corrections, and subtext."),
        TranslationContentType.ABILITY to Profile("a fantasy-game ability description", "Use precise Fate terminology. Preserve mechanics, conditions, limitations, causal relationships, and the distinction between game effects and narrative description.")
    )

    private val hardBase = listOf(
        "Translate the complete source faithfully. Do not add, omit, summarize, duplicate, or explain information.",
        "Do not invent events, motives, lore, relationships, or interpretations that are not supported by the source.",
        "Preserve sentence order, speaker turns, line breaks, paragraph boundaries, and meaningful formatting.",
        "Keep established character names, locations, titles, and proper names unchanged unless an explicit glossary mapping says otherwise."
    )
    private val softBase = listOf(
        "Target language: natural, neutral Latin American Spanish (es-419). Avoid Spain-specific vocabulary, pronouns, and idioms.",
        "Prefer idiomatic Spanish over word-for-word calques, but never change the source meaning, characterization, or emotional intensity.",
        "When the source is ambiguous, preserve that ambiguity instead of guessing or adding an explanation."
    )

    fun build(
        source: String,
        glossary: FateGlossary,
        contentType: TranslationContentType = TranslationContentType.DIALOGUE,
        context: String? = null,
        character: String? = null,
    ): String {
        require(source.isNotBlank()) { "El texto que se va a traducir esta vacio." }
        val profile = profiles.getValue(contentType)
        val hard = hardBase.toMutableList()
        val soft = (softBase + profile.note).toMutableList()

        if (glossary.hasRule("do_not_translate_proper_names", true)) {
            hard += "Preserve established proper names; apply an explicit glossary mapping only when one is provided."
        }
        if (glossary.fixedTermsEnabled() && glossary.hasRule("do_not_replace_with_synonyms", true)) {
            hard += "Do not replace fixed Fate/FGO glossary translations with synonyms."
        }
        if (glossary.hasRule("canon_only", false)) {
            soft += "Use established Fate/FGO canon terminology. Do not import fan-fiction terminology or assumptions."
        }

        for (term in glossary.relevant(source)) {
            when {
                term.mode in listOf("fixed", "preserve") && glossary.fixedTermsEnabled() ->
                    term.sources.forEach { hard += "Terminology mapping: $it -> ${term.target}. Keep the target spelling exactly as written." }
                term.mode == "contextual" && glossary.contextualTermsEnabled() ->
                    soft += "Context-sensitive term (${term.id}): ${term.sources.joinToString(", ")}. Prefer ${term.target} only when the Fate/FGO context supports that sense; do not force it in unrelated meanings."
            }
            term.notes?.let { soft += "Glossary note for ${term.id}: ${it.replace(Regex("\\s+"), " ").trim()}" }
        }
        character?.takeIf(String::isNotBlank)?.let {
            soft += "Main speaker/character: ${it.replace(Regex("\\s+"), " ").trim()}. Preserve the established voice of this character; do not invent personality traits."
        }
        context?.takeIf(String::isNotBlank)?.let {
            soft += "Narrative reference context (use only to resolve continuity, pronouns, and meaning; do not translate or reproduce it): ${it.replace(Regex("\\s+"), " ").trim()}"
        }
        val constraints = buildList {
            hard.forEachIndexed { i, rule -> add("${i + 1}. [Hard Constraint] $rule") }
            soft.forEachIndexed { i, note -> add("${hard.size + i + 1}. [Note] $note") }
        }
        return "Please translate the following ${profile.genre} into Spanish and strictly follow all constraints.\n\n[Source]\n$source\n\n[Constraints]\n${constraints.joinToString("\n")}\n\nOutput only the translation without any explanation."
    }
}
