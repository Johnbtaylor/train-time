package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.commute.railtracker.data.preferences.KeyCipher

class CachingApiKeyDecoderTest {

    private class CountingCipher : KeyCipher {
        var decryptCalls = 0

        override fun encrypt(plainText: String): Result<String> = Result.success("ENC[$plainText]")

        override fun decrypt(cipherText: String): Result<String> {
            decryptCalls++
            return if (cipherText.startsWith("ENC[") && cipherText.endsWith("]")) {
                Result.success(cipherText.removePrefix("ENC[").removeSuffix("]"))
            } else {
                Result.failure(IllegalArgumentException("Bad payload"))
            }
        }
    }

    @Test
    fun `repeated decodes for unchanged ciphertext invoke KeyCipher decrypt only once`() {
        val cipher = CountingCipher()
        val decoder = CachingApiKeyDecoder(cipher)
        val stored = "enc_v1:ENC[my-rdm-key]"

        assertEquals(DecodedApiKey.Available("my-rdm-key"), decoder.decode(stored))
        assertEquals(DecodedApiKey.Available("my-rdm-key"), decoder.decode(stored))
        assertEquals(DecodedApiKey.Available("my-rdm-key"), decoder.decode(stored))
        assertEquals(1, cipher.decryptCalls)
    }

    @Test
    fun `changing stored ciphertext invalidates cache and decrypts new value`() {
        val cipher = CountingCipher()
        val decoder = CachingApiKeyDecoder(cipher)

        assertEquals(DecodedApiKey.Available("key-1"), decoder.decode("enc_v1:ENC[key-1]"))
        assertEquals(1, cipher.decryptCalls)

        assertEquals(DecodedApiKey.Available("key-2"), decoder.decode("enc_v1:ENC[key-2]"))
        assertEquals(2, cipher.decryptCalls)

        assertEquals(DecodedApiKey.Empty, decoder.decode(null))
        assertEquals(2, cipher.decryptCalls)
    }
}
