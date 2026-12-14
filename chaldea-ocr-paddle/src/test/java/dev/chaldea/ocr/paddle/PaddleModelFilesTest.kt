package dev.chaldea.ocr.paddle

import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class PaddleModelFilesTest {
    @Test fun rejectsMissingModelDirectory() {
        assertThrows(IllegalArgumentException::class.java) {
            PaddleModelFiles(File("missing-paddle-model-dir")).validate()
        }
    }
}