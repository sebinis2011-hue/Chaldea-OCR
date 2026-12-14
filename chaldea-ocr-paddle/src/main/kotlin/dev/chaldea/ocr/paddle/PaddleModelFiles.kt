package dev.chaldea.ocr.paddle

import java.io.File
import java.security.MessageDigest

/**
 * App-private PP-OCRv6 model directory:
 * det/inference.onnx, rec/inference.onnx, rec/inference.yml.
 *
 * By default, the adapter accepts only the official PP-OCRv6 Small files
 * pinned by this project. Pass a different explicit hash map when intentionally
 * evaluating another model revision; an empty map disables hash verification.
 */
data class PaddleModelFiles(
    val directory: File,
    val expectedSha256: Map<String, String> = DEFAULT_EXPECTED_SHA256,
) {
    fun validate() {
        require(directory.isDirectory) { "PaddleOCR model directory does not exist." }
        listOf("det/inference.onnx", "rec/inference.onnx", "rec/inference.yml").forEach { relative ->
            val file = File(directory, relative)
            require(file.isFile && file.length() > 0L) { "Missing or empty PaddleOCR file: $relative" }
            expectedSha256[relative]?.let { expected ->
                require(expected.matches(Regex("[0-9a-fA-F]{64}"))) {
                    "Invalid SHA-256 for $relative."
                }
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                require(actual.equals(expected, ignoreCase = true)) {
                    "SHA-256 mismatch for $relative."
                }
            }
        }
    }

    companion object {
        val DEFAULT_EXPECTED_SHA256: Map<String, String> = mapOf(
            "det/inference.onnx" to
                "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
            "rec/inference.onnx" to
                "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
            "rec/inference.yml" to
                "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
        )
    }
}
