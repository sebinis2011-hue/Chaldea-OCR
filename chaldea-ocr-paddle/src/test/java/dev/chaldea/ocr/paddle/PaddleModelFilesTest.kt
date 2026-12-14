package dev.chaldea.ocr.paddle

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PaddleModelFilesTest {
    @Test
    fun rejectsMissingModelDirectory() {
        assertThrows(IllegalArgumentException::class.java) {
            PaddleModelFiles(File("missing-paddle-model-dir")).validate()
        }
    }

    @Test
    fun defaultContractPinsAllThreeOfficialModelFiles() {
        assertEquals(
            setOf("det/inference.onnx", "rec/inference.onnx", "rec/inference.yml"),
            PaddleModelFiles.DEFAULT_EXPECTED_SHA256.keys,
        )
        assertEquals(64, PaddleModelFiles.DEFAULT_EXPECTED_SHA256.values.first().length)
    }

    @Test
    fun validatesExplicitModelHashesAndRejectsMismatch() {
        val root = Files.createTempDirectory("paddle-model-test").toFile()
        try {
            val files = mapOf(
                "det/inference.onnx" to "detector-model",
                "rec/inference.onnx" to "recognizer-model",
                "rec/inference.yml" to "model-config",
            )
            files.forEach { (relative, contents) ->
                File(root, relative).apply {
                    parentFile.mkdirs()
                    writeText(contents)
                }
            }
            val expected = files.mapValues { (_, contents) ->
                MessageDigest.getInstance("SHA-256")
                    .digest(contents.toByteArray())
                    .joinToString("") { "%02x".format(it) }
            }
            PaddleModelFiles(root, expected).validate()

            val tampered = expected.toMutableMap().apply {
                this["rec/inference.onnx"] = "0".repeat(64)
            }
            assertThrows(IllegalArgumentException::class.java) {
                PaddleModelFiles(root, tampered).validate()
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
