package dev.chaldea.ocr.demo

import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class TranslatedBlock(
    val originalText: String,
    val translation: String,
    val bounds: TextBounds,
    val valid: Boolean = true,
    val errors: List<String> = emptyList(),
)

/** Local bridge. Sends grouped OCR text and boxes only; screenshots remain on-device. */
class ChaldeaTranslatorClient(baseUrl: String = "http://127.0.0.1:8000") {
    private val endpoint: String

    init {
        val uri = URI(baseUrl.trim().trimEnd('/'))
        require(uri.scheme == "https" || uri.scheme == "http") { "La URL debe usar HTTP o HTTPS." }
        require(!uri.host.isNullOrBlank()) { "La URL del traductor no es válida." }
        if (uri.scheme == "http") {
            require(uri.host in LOOPBACK_HOSTS) {
                "Por privacidad, HTTP sin cifrar solo se permite en localhost."
            }
        }
        endpoint = uri.toString() + "/v1/translate/ocr"
    }

    fun translateDetailed(result: OcrResult, apiKey: String): List<TranslatedBlock> {
        require(apiKey.isNotBlank()) { "Configura la clave API de ChaldeaTranslator." }
        val selected = result.regions.filter { it.text.isNotBlank() }.take(MAX_REGIONS)
        require(selected.isNotEmpty()) { "El OCR no produjo bloques con texto." }

        val regions = JSONArray()
        selected.forEachIndexed { index, region ->
            val bounds = JSONObject()
                .put("left", region.bounds.left).put("top", region.bounds.top)
                .put("right", region.bounds.right).put("bottom", region.bounds.bottom)
            val item = JSONObject()
                .put("id", "dialogue-$index")
                .put("text", region.text)
                .put("bounds", bounds)
            region.confidence?.let { item.put("confidence", it.toDouble()) }
            regions.put(item)
        }
        val payload = JSONObject()
            .put("image_width", result.imageWidth)
            .put("image_height", result.imageHeight)
            .put("engine_id", result.engineId)
            .put("content_type", "dialogue")
            .put("context", "Captura de Fate/Grand Order. Traduce cada bloque completo y conserva nombres propios, honoríficos y terminología oficial del glosario Fate.")
            .put("regions", regions)

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 180000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-API-Key", apiKey)
        }
        try {
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "HTTP $code del traductor.")
            }
            val response = JSONObject(body)
            val translated = response.optJSONArray("regions")
                ?: throw IllegalStateException("La respuesta no contiene la lista de regiones traducidas.")
            require(translated.length() == selected.size) {
                "Respuesta incompleta del traductor: se esperaban ${selected.size} regiones y llegaron ${translated.length()}."
            }
            return buildList {
                for (index in 0 until translated.length()) {
                    val item = translated.optJSONObject(index)
                        ?: throw IllegalStateException("La región traducida #${index + 1} no es válida.")
                    val source = selected[index]
                    val translatedText = item.optString("translation").trim()
                    require(translatedText.isNotEmpty()) {
                        "El traductor devolvió vacía la región #${index + 1}."
                    }
                    val box = item.optJSONObject("bounds")
                    val bounds = if (box != null) {
                        runCatching {
                            TextBounds(
                                box.optInt("left", source.bounds.left),
                                box.optInt("top", source.bounds.top),
                                box.optInt("right", source.bounds.right),
                                box.optInt("bottom", source.bounds.bottom),
                            )
                        }.getOrDefault(source.bounds)
                    } else source.bounds
                    val errorsJson = item.optJSONArray("errors") ?: JSONArray()
                    val errors = (0 until errorsJson.length()).mapNotNull { errorsJson.optString(it).takeIf(String::isNotBlank) }
                    add(
                        TranslatedBlock(
                            originalText = item.optString("original_text", source.text),
                            translation = translatedText,
                            bounds = bounds,
                            valid = item.optBoolean("valid", true),
                            errors = errors,
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun translate(result: OcrResult, apiKey: String): String {
        val translated = translateDetailed(result, apiKey)
        return buildString {
            append("ChaldeaTranslator · ").append(translated.size).append(" bloques")
            append("\n\n")
            translated.forEach { block ->
                append(block.originalText).append("\n→ ").append(block.translation).append("\n")
                append("[")
                    .append(block.bounds.left).append(",").append(block.bounds.top)
                    .append(" - ").append(block.bounds.right).append(",").append(block.bounds.bottom)
                    .append("]\n")
                if (!block.valid) append("⚠ Revisar: ").append(block.errors.joinToString()).append("\n")
                append("\n")
            }
        }
    }

    companion object {
        private const val MAX_REGIONS = 32
        private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1")
    }
}
