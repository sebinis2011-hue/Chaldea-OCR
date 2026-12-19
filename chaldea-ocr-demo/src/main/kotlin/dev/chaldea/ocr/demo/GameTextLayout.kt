package dev.chaldea.ocr.demo

import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextRegion

/**
 * Conservative FGO screenshot triage for the demo UI.
 *
 * This is a presentation heuristic, not a semantic model. It preserves every
 * OCR region and labels uncertain text as OTHER instead of silently dropping it.
 */
enum class GameTextKind {
    SPEAKER,
    DIALOGUE,
    LOCATION,
    UI,
    OTHER,
}

data class GameTextGroup(
    val kind: GameTextKind,
    val regions: List<TextRegion>,
)

object GameTextLayout {
    private val uiPattern = Regex(
        pattern = """(?i)^(?:MENU|AP|BP|EXP|Lv\.?\s*\d*|HP|ATK|NP|CE|QP|\d{1,4}(?:/\d{1,4})?|残り\s*\d+日?|期間限定|ウィークリー|ミッション|フレンド|召喚|強化|編成|閉じる|ヘルプ)$"""
    )
    private val englishMenuLabels = setOf(
        "menu", "summon", "enhance", "formation", "shop", "battle", "quest",
        "master mission", "event", "friend", "friends", "support", "party",
        "inventory", "back", "close", "help", "select", "confirm", "cancel",
        "log", "auto", "skip", "read", "voice",
    )
    private val fgoMenuLabels = listOf(
        "サーヴァント強化",
        "サーヴァントスキル強化",
        "概念礼装強化",
        "概念礼装強化＆進化",
        "霊基再臨",
        "サーヴァント進化",
    )
    private val locationTokens = listOf(
        "特異点", "バビロン", "ウルク", "ジグラット", "高台", "廃都",
        "湿原", "神殿", "城壁", "原", "門", "市街", "観測所", "大使館"
    )

    fun classify(region: TextRegion, imageWidth: Int, imageHeight: Int): GameTextKind {
        val text = region.text.trim()
        if (text.isEmpty()) return GameTextKind.OTHER

        // FGO's speaker plate sits immediately above the lower dialogue panel.
        // Use normalized geometry so the profile survives different resolutions.
        if (isFgoSpeakerLabel(region, imageWidth, imageHeight)) {
            return GameTextKind.SPEAKER
        }

        val normalizedEnglish = text.lowercase(java.util.Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (uiPattern.matches(text) || normalizedEnglish in englishMenuLabels ||
            fgoMenuLabels.any(text::contains) || isTinyNoise(text)
        ) {
            return GameTextKind.UI
        }

        // Dialogue geometry takes precedence over keyword-based location guesses:
        // ordinary dialogue can contain kanji also used in place names.
        if (isFgoDialogueLine(region, imageWidth, imageHeight)) {
            return GameTextKind.DIALOGUE
        }

        if (locationTokens.any { token ->
                if (token.length == 1) text == token else text.contains(token)
            }
        ) return GameTextKind.LOCATION

        val centerY = (region.bounds.top + region.bounds.bottom) / 2f
        val lowerScreen = centerY >= imageHeight * 0.56f
        val hasJapanese = text.any { it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff' }
        val hasLatin = text.any { it in 'A'..'Z' || it in 'a'..'z' }
        val dialogueLikeLength = text.codePointCount(0, text.length) >= 5
        if (lowerScreen && (hasJapanese || hasLatin) && dialogueLikeLength) return GameTextKind.DIALOGUE

        // Very wide, long text near the top is usually a quest/story heading.
        val widthRatio = region.bounds.width.toFloat() / imageWidth.coerceAtLeast(1)
        if (region.bounds.top < imageHeight * 0.18f && widthRatio > 0.22f && hasJapanese) {
            return GameTextKind.LOCATION
        }
        return GameTextKind.OTHER
    }

    private fun isFgoSpeakerLabel(region: TextRegion, imageWidth: Int, imageHeight: Int): Boolean {
        if (imageWidth <= 0 || imageHeight <= 0) return false
        val text = region.text.trim()
        val codePoints = text.codePointCount(0, text.length)
        if (codePoints !in 2..24) return false

        val centerX = (region.bounds.left + region.bounds.right) / 2f / imageWidth
        val centerY = (region.bounds.top + region.bounds.bottom) / 2f / imageHeight
        val widthRatio = region.bounds.width.toFloat() / imageWidth
        val heightRatio = region.bounds.height.toFloat() / imageHeight
        val unknownSpeaker = text.matches(Regex("""^[?？]{2,8}$"""))
        val nameLike = text.any {
            it in 'A'..'Z' || it in 'a'..'z' ||
                it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff'
        }
        return centerX <= 0.40f &&
            centerY in 0.64f..0.79f &&
            widthRatio <= 0.34f &&
            heightRatio <= 0.11f &&
            (unknownSpeaker || nameLike)
    }

    private fun isFgoDialogueLine(region: TextRegion, imageWidth: Int, imageHeight: Int): Boolean {
        if (imageWidth <= 0 || imageHeight <= 0) return false
        val text = region.text.trim()
        if (text.codePointCount(0, text.length) < 2) return false
        val centerY = (region.bounds.top + region.bounds.bottom) / 2f / imageHeight
        val centerX = (region.bounds.left + region.bounds.right) / 2f / imageWidth
        val widthRatio = region.bounds.width.toFloat() / imageWidth
        val hasJapaneseOrLatin = text.any {
            it in 'A'..'Z' || it in 'a'..'z' ||
                it in '\u3040'..'\u30ff' || it in '\u4e00'..'\u9fff'
        }
        return centerY in 0.76f..0.97f &&
            centerX >= 0.12f &&
            widthRatio >= 0.10f &&
            hasJapaneseOrLatin
    }

    fun group(result: OcrResult): List<GameTextGroup> {
        val grouped = result.regions.groupBy {
            classify(it, result.imageWidth, result.imageHeight)
        }
        return GameTextKind.values()
            .mapNotNull { kind ->
                grouped[kind]
                    ?.sortedWith(compareBy<TextRegion>({ it.bounds.top }, { it.bounds.left }))
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { GameTextGroup(kind, it) }
            }
    }

    private fun isTinyNoise(text: String): Boolean {
        val compact = text.replace(" ", "")
        // Single letters and kana can be legitimate dialogue ("I", "あ").
        // Numeric UI tokens are handled by uiPattern; only punctuation is noise here.
        return compact.matches(Regex("""^[.·・,，:：;；!！?？]+$"""))
    }
}
