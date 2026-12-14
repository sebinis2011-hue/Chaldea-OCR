package dev.chaldea.ocr.demo

import dev.chaldea.ocr.OcrResult
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Local bridge. Sends OCR text and boxes only; screenshots remain on-device. */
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

    fun translate(result: OcrResult, apiKey: String): String {
        require(apiKey.isNotBlank()) { "Configura la clave API de ChaldeaTranslator." }
        val selected = result.regions.filter { it.text.isNotBlank() }.take(MAX_REGIONS)
        require(selected.isNotEmpty()) { "El OCR no produjo regiones con texto." }

        val regions = JSONArray()
        selected.forEachIndexed { index, region ->
            val bounds = JSONObject()
                .put("left", region.bounds.left).put("top", region.bounds.top)
                .put("right", region.bounds.right).put("bottom", region.bounds.bottom)
            val item = JSONObject().put("id", "ocr-$index").put("text", region.text).put("bounds", bounds)
            region.confidence?.let { item.put("confidence", it.toDouble()) }
            regions.put(item)
        }
        val payload = JSONObject()
            .put("image_width", result.imageWidth)
            .put("image_height", result.imageHeight)
            .put("engine_id", result.engineId)
            .put("content_type", "dialogue")
            .put("context", "Captura de Fate/Grand Order. Conserva nombres propios y terminología oficial.")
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
            val translated = response.optJSONArray("regions") ?: JSONArray()
            return buildString {
                append("ChaldeaTranslator · ").append(response.optString("glossary", "glosario Fate"))
                append("\nMotor OCR: ").append(response.optString("engine_id", result.engineId))
                append("\nRegiones traducidas: ").append(translated.length())
                if (result.regions.size > MAX_REGIONS) {
                    append(" (primeras $MAX_REGIONS de ").append(result.regions.size).append(")")
                }
                append("\n\n")
                for (index in 0 until translated.length()) {
                    val region = translated.getJSONObject(index)
                    append(region.optString("original_text")).append("\n→ ")
                    append(region.optString("translation")).append("\n")
                    val box = region.optJSONObject("bounds")
                    if (box != null) {
                        append("[").append(box.optInt("left")).append(",").append(box.optInt("top"))
                            .append(" - ").append(box.optInt("right")).append(",").append(box.optInt("bottom"))
                            .append("]\n")
                    }
                    if (!region.optBoolean("valid", true)) {
                        append("⚠ Revisar terminología: ")
                        append(region.optJSONArray("errors")?.join(", ") ?: "validación").append("\n")
                    }
                    append("\n")
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val MAX_REGIONS = 32
        private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1")
    }
}
