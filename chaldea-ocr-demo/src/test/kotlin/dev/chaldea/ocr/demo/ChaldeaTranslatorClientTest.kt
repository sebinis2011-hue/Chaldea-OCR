package dev.chaldea.ocr.demo

import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.TextBounds
import dev.chaldea.ocr.TextRegion
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ChaldeaTranslatorClientTest {
    @Test
    fun acceptsLocalhostHttpEndpoint() {
        ChaldeaTranslatorClient("http://127.0.0.1:8000")
        ChaldeaTranslatorClient("http://localhost:8000/")
    }

    @Test
    fun rejectsUnencryptedRemoteHttpEndpoint() {
        assertThrows(IllegalArgumentException::class.java) {
            ChaldeaTranslatorClient("http://192.168.1.10:8000")
        }
    }

    @Test
    fun rejectsUnsupportedScheme() {
        assertThrows(IllegalArgumentException::class.java) {
            ChaldeaTranslatorClient("ftp://127.0.0.1:8000")
        }
    }

    @Test
    fun sendsOcrTextAndBoundsAndParsesTranslatorResponse() {
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val received = executor.submit(Callable {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream().buffered()
                        fun readHeaderLine(): String {
                            val bytes = java.io.ByteArrayOutputStream()
                            while (true) {
                                val value = input.read()
                                if (value < 0 || value == 10) break
                                if (value != 13) bytes.write(value)
                            }
                            return bytes.toString("US-ASCII")
                        }
                        var contentLength = 0
                        var apiKey: String? = null
                        while (true) {
                            val line = readHeaderLine()
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = line.substringAfter(':').trim().toInt()
                            }
                            if (line.startsWith("X-API-Key:", ignoreCase = true)) {
                                apiKey = line.substringAfter(':').trim()
                            }
                        }
                        val body = ByteArray(contentLength)
                        var offset = 0
                        while (offset < contentLength) {
                            val count = input.read(body, offset, contentLength - offset)
                            if (count < 0) break
                            offset += count
                        }
                        val response = JSONObject()
                            .put("image_width", 640)
                            .put("image_height", 360)
                            .put("engine_id", "paddleocr-android-ppocrv6")
                            .put("glossary", "Fate")
                            .put("regions", org.json.JSONArray().put(
                                JSONObject()
                                    .put("id", "ocr-0")
                                    .put("original_text", "こんにちは、マスター。")
                                    .put("translation", "Hola, Master.")
                                    .put("bounds", JSONObject()
                                        .put("left", 12).put("top", 20)
                                        .put("right", 300).put("bottom", 64))
                                    .put("valid", true)
                                    .put("errors", org.json.JSONArray())
                            ))
                            .toString()
                        val bytes = response.toByteArray(StandardCharsets.UTF_8)
                        val output = socket.getOutputStream()
                        output.write(("HTTP/1.1 200 OK\\r\\nContent-Type: application/json\\r\\nContent-Length: ${bytes.size}\\r\\nConnection: close\\r\\n\\r\\n")
                            .toByteArray(StandardCharsets.US_ASCII))
                        output.write(bytes)
                        output.flush()
                        Triple(String(body, StandardCharsets.UTF_8), apiKey, response)
                    }
                })

                val ocr = OcrResult(
                    imageWidth = 640,
                    imageHeight = 360,
                    engineId = "paddleocr-android-ppocrv6",
                    regions = listOf(
                        TextRegion(
                            text = "こんにちは、マスター。",
                            bounds = TextBounds(12, 20, 300, 64),
                            confidence = 0.97f,
                        )
                    ),
                )
                val rendered = ChaldeaTranslatorClient("http://127.0.0.1:${server.localPort}")
                    .translate(ocr, "integration-test-key")

                val request = received.get(5, TimeUnit.SECONDS)
                val payload = JSONObject(request.first)
                assertEquals("integration-test-key", request.second)
                assertEquals(640, payload.getInt("image_width"))
                assertEquals(360, payload.getInt("image_height"))
                assertEquals("paddleocr-android-ppocrv6", payload.getString("engine_id"))
                val region = payload.getJSONArray("regions").getJSONObject(0)
                assertEquals("こんにちは、マスター。", region.getString("text"))
                assertEquals(0.97, region.getDouble("confidence"), 0.001)
                assertEquals(12, region.getJSONObject("bounds").getInt("left"))
                assertFalse(payload.has("image"))
                assertFalse(payload.has("screenshot"))
                assertTrue(rendered.contains("Hola, Master."))
                assertTrue(rendered.contains("[12,20 - 300,64]"))
            } finally {
                executor.shutdownNow()
            }
        }
    }
}
