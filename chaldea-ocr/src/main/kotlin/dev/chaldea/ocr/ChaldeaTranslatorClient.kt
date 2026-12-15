package dev.chaldea.ocr

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sends recognized text regions to a local ChaldeaTranslator API.
 * The source Bitmap is never sent. Only recognized text and geometry are transmitted.
 * Calls are synchronous and MUST run on a worker thread, never the Android main thread.
 */
class ChaldeaTranslatorClient(private val config: Config) {
    data class Config(
        val baseUrl: String = "http://127.0.0.1:8000",
        val apiKey: String,
        val connectTimeoutMillis: Int = 5_000,
        val readTimeoutMillis: Int = 120_000,
        val maxTokens: Int = 384,
        val contentType: String = "dialogue",
        val context: String? = "Texto extraído de una captura de Fate/Grand Order.",
        val character: String? = null,
    ) {
        init {
            require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) { "baseUrl must be an HTTP(S) URL." }
            require(apiKey.isNotBlank()) { "API key cannot be blank." }
            require(connectTimeoutMillis > 0 && readTimeoutMillis > 0) { "Timeouts must be positive." }
            require(maxTokens in 1..1024) { "maxTokens must be between 1 and 1024." }
            require(contentType in setOf("dialogue", "narration", "thought", "ability")) { "Unsupported content type." }
        }
    }

    data class TranslatedRegion(
        val id: String,
        val originalText: String,
        val translation: String,
        val bounds: TextBounds,
        val confidence: Float?,
        val valid: Boolean,
        val errors: List<String>,
        val warnings: List<String>,
    )

    data class TranslationResult(
        val imageWidth: Int,
        val imageHeight: Int,
        val engineId: String,
        val glossary: String,
        val regions: List<TranslatedRegion>,
    )

    @Throws(IOException::class)
    fun translate(ocrResult: OcrResult): TranslationResult {
        require(ocrResult.regions.isNotEmpty()) { "OCR result has no text regions." }
        require(ocrResult.regions.size <= 32) { "ChaldeaTranslator accepts at most 32 regions per request." }

        val ids = ocrResult.regions.indices.map { "region-$it" }
        val regions = JSONArray()
        ocrResult.regions.forEachIndexed { index, region ->
            val bounds = JSONObject()
                .put("left", region.bounds.left)
                .put("top", region.bounds.top)
                .put("right", region.bounds.right)
                .put("bottom", region.bounds.bottom)
            val item = JSONObject()
                .put("id", ids[index])
                .put("text", region.text)
                .put("bounds", bounds)
            region.confidence?.let { item.put("confidence", it.toDouble()) }
            regions.put(item)
        }

        val body = JSONObject()
            .put("image_width", ocrResult.imageWidth)
            .put("image_height", ocrResult.imageHeight)
            .put("engine_id", ocrResult.engineId)
            .put("regions", regions)
            .put("content_type", config.contentType)
            .put("max_tokens", config.maxTokens)
        config.context?.let { body.put("context", it) }
        config.character?.let { body.put("character", it) }

        val connection = (URL(config.baseUrl.trimEnd('/') + "/v1/translate/ocr")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = config.connectTimeoutMillis
            readTimeout = config.readTimeoutMillis
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("X-API-Key", config.apiKey)
        }

        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw IOException("ChaldeaTranslator returned HTTP $status: " + response.take(1200))
            }
            return parseResponse(response, ocrResult, ids)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseResponse(
        response: String,
        source: OcrResult,
        ids: List<String>,
    ): TranslationResult {
        val json = try {
            JSONObject(response)
        } catch (e: Exception) {
            throw IOException("ChaldeaTranslator returned invalid JSON.", e)
        }
        if (json.optInt("image_width", -1) != source.imageWidth ||
            json.optInt("image_height", -1) != source.imageHeight ||
            json.optString("engine_id") != source.engineId
        ) throw IOException("Translation response does not match the submitted OCR image.")

        val array = json.optJSONArray("regions")
            ?: throw IOException("Translation response is missing regions.")
        if (array.length() != source.regions.size) {
            throw IOException("Translator returned a different number of regions.")
        }

        val byId = HashMap<String, JSONObject>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: throw IOException("Invalid translated region at index $i.")
            val id = item.optString("id")
            if (byId.put(id, item) != null) throw IOException("Duplicate region id: $id")
        }

        val translated = source.regions.mapIndexed { index, original ->
            val id = ids[index]
            val item = byId[id] ?: throw IOException("Missing translated region: $id")
            val b = item.optJSONObject("bounds") ?: throw IOException("Region $id has no bounds.")
            val bounds = try {
                TextBounds(b.getInt("left"), b.getInt("top"), b.getInt("right"), b.getInt("bottom"))
            } catch (e: Exception) {
                throw IOException("Invalid bounds in translated region $id.", e)
            }
            if (bounds != original.bounds) throw IOException("Translator changed bounds for region $id.")
            if (item.optString("original_text") != original.text) {
                throw IOException("Translator changed source text for region $id.")
            }
            val translation = item.optString("translation").trim()
            if (translation.isEmpty()) throw IOException("Empty translation for region $id.")
            val confidence = if (item.isNull("confidence")) null else item.optDouble("confidence").toFloat()
            TranslatedRegion(
                id = id,
                originalText = original.text,
                translation = translation,
                bounds = bounds,
                confidence = confidence,
                valid = item.optBoolean("valid", false),
                errors = item.optJSONArray("errors").asStringList(),
                warnings = item.optJSONArray("warnings").asStringList(),
            )
        }
        return TranslationResult(
            imageWidth = source.imageWidth,
            imageHeight = source.imageHeight,
            engineId = source.engineId,
            glossary = json.optString("glossary"),
            regions = translated,
        )
    }

    private fun JSONArray?.asStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
    }
}
