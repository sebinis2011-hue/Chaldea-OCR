package dev.chaldea.ocr.demo

import org.junit.Assert.assertThrows
import org.junit.Test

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
}
