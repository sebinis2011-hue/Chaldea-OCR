package dev.chaldea.ocr.paddle

import java.io.File
import java.security.MessageDigest

/** App-private model directory: det/inference.onnx, rec/inference.onnx, rec/inference.yml. */
data class PaddleModelFiles(
    val directory: File,
    val expectedSha256: Map<String, String> = emptyMap(),
) {
    fun validate() {
        require(directory.isDirectory) { "PaddleOCR model directory does not exist." }
        listOf("det/inference.onnx", "rec/inference.onnx", "rec/inference.yml").forEach { relative ->
            val file = File(directory, relative)
            require(file.isFile && file.length() > 0L) { "Missing or empty PaddleOCR file: $relative" }
            expectedSha256[relative]?.let { expected ->
                require(expected.matches(Regex("[0-9a-fA-F]{64}"))) { "Invalid SHA-256 for $relative." }
                val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                    .joinToString("") { "%02x".format(it) }
                require(actual.equals(expected, ignoreCase = true)) { "SHA-256 mismatch for $relative." }
            }
        }
    }
}