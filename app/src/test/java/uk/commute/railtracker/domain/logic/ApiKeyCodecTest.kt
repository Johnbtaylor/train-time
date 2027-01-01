package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.data.preferences.KeyCipher

class ApiKeyCodecTest {

    private class FakeCipher(
        var failEncrypt: Boolean = false,
        var failDecrypt: Boolean = false,
    ) : KeyCipher {
        override fun encrypt(plainText: String): Result<String> {
            return if (failEncrypt) {
                Result.failure(IllegalStateException("Keystore unavailable"))
            } else {
                Result.success("CIPHER[$plainText]")
            }
        }

        override fun decrypt(cipherText: String): Result<String> {
            if (failDecrypt) return Result.failure(IllegalStateException("Key invalidated"))
            return if (cipherText.startsWith("CIPHER[") && cipherText.endsWith("]")) {
                Result.success(cipherText.removePrefix("CIPHER[").removeSuffix("]"))
            } else {
                Result.failure(IllegalArgumentException("Bad ciphertext"))
            }
        }
    }

    @Test
    fun `encode and decode round-trip with enc_v1 prefix`() {
        val cipher = FakeCipher()
        val encoded = ApiKeyCodec.encode("  my-secret-key  ", cipher).getOrThrow()
        assertEquals("enc_v1:CIPHER[my-secret-key]", encoded)
        assertEquals(DecodedApiKey.Available("my-secret-key"), ApiKeyCodec.decode(encoded, cipher))
    }

    @Test
    fun `encode blank key returns null to clear storage`() {
        val cipher = FakeCipher(failEncrypt = true)
        val encoded = ApiKeyCodec.encode("   ", cipher).getOrThrow()
        assertNull(encoded)
    }

    @Test
    fun `encode fails rather than falling back to plaintext when cipher throws`() {
        val cipher = FakeCipher(failEncrypt = true)
        val result = ApiKeyCodec.encode("my-secret-key", cipher)
        assertTrue(result.isFailure)
    }

    @Test
    fun `decode distinguishes empty from unreadable encrypted or unprefixed values`() {
        val cipher = FakeCipher()
        assertEquals(DecodedApiKey.Empty, ApiKeyCodec.decode(null, cipher))
        assertEquals(DecodedApiKey.Empty, ApiKeyCodec.decode("", cipher))
        // Unprefixed plaintext is never accepted on normal reads
        assertEquals(DecodedApiKey.Unreadable, ApiKeyCodec.decode("raw-plaintext-key", cipher))
        assertEquals(DecodedApiKey.Unreadable, ApiKeyCodec.decode("enc_v1:", cipher))

        val brokenCipher = FakeCipher(failDecrypt = true)
        assertEquals(
            DecodedApiKey.Unreadable,
            ApiKeyCodec.decode("enc_v1:CIPHER[my-secret-key]", brokenCipher),
        )
    }

    @Test
    fun `planLegacyMigration re-encrypts unprefixed key once and skips already encrypted or empty values`() {
        val cipher = FakeCipher()
        assertEquals(LegacyMigrationAction.NoOp, ApiKeyCodec.planLegacyMigration(null, cipher))
        assertEquals(LegacyMigrationAction.NoOp, ApiKeyCodec.planLegacyMigration("   ", cipher))
        assertEquals(
            LegacyMigrationAction.NoOp,
            ApiKeyCodec.planLegacyMigration("enc_v1:CIPHER[already-enc]", cipher),
        )

        val migrated = ApiKeyCodec.planLegacyMigration("legacy-key", cipher)
        assertEquals(
            LegacyMigrationAction.ReplaceWithEncrypted("enc_v1:CIPHER[legacy-key]"),
            migrated,
        )

        val failedCipher = FakeCipher(failEncrypt = true)
        assertEquals(
            LegacyMigrationAction.Failed,
            ApiKeyCodec.planLegacyMigration("legacy-key", failedCipher),
        )
    }
}
