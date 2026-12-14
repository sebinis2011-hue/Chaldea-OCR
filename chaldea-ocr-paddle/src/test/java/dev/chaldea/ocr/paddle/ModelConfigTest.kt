package dev.chaldea.ocr.paddle

import com.paddle.ocr.model.ModelConfig
import com.paddle.ocr.model.OCRError
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelConfigTest {
    @Test
    fun parsesUnicodeAndYamlQuotedScalarsAndAppendsSpaceOnce() {
        val root = Files.createTempDirectory("paddle-yaml-test").toFile()
        try {
            val config = File(root, "inference.yml")
            config.writeText(
                """
                PostProcess:
                  name: CTCLabelDecode
                  character_dict:
                    - 'A'
                    - '日'
                    - ''''
                    - "\\"
                """.trimIndent(),
            )

            val parsed = ModelConfig.parse(config)
            assertEquals(listOf("A", "日", "'", "\\", " "), parsed.characterList)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun doesNotAppendDuplicateTrailingSpace() {
        val root = Files.createTempDirectory("paddle-yaml-space").toFile()
        try {
            val config = File(root, "inference.yml")
            config.writeText(
                """
                PostProcess:
                  character_dict:
                    - '日'
                    - ' '
                """.trimIndent(),
            )
            assertEquals(listOf("日", " "), ModelConfig.parse(config).characterList)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsMissingPostProcessAndMissingDictionary() {
        val root = Files.createTempDirectory("paddle-yaml-invalid").toFile()
        try {
            val missingPostProcess = File(root, "missing-post.yml").apply {
                writeText("""Global:
  model_name: invalid
""")
            }
            assertThrows(OCRError.ConfigParseFailed::class.java) {
                ModelConfig.parse(missingPostProcess)
            }

            val missingDictionary = File(root, "missing-dict.yml").apply {
                writeText("""PostProcess:
  name: CTCLabelDecode
""")
            }
            assertThrows(OCRError.ConfigParseFailed::class.java) {
                ModelConfig.parse(missingDictionary)
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
