package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.data.preferences.KeyCipher

sealed class DecodedApiKey {
    data object Empty : DecodedApiKey()
    data class Available(val key: String) : DecodedApiKey()
    data object Unreadable : DecodedApiKey()
}

sealed class LegacyMigrationAction {
    data object NoOp : LegacyMigrationAction()
    data class ReplaceWithEncrypted(val encryptedValue: String) : LegacyMigrationAction()
    data object Failed : LegacyMigrationAction()
}

/**
 * Pure codec for storing, decoding, and one-time migrating encrypted API keys (M2).
 * Never accepts unprefixed plaintext on normal reads.
 */
object ApiKeyCodec {
    const val PREFIX_ENC = "enc_v1:"

    fun encode(rawKey: String, cipher: KeyCipher): Result<String?> {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return Result.success(null)
        return cipher.encrypt(trimmed).map { "$PREFIX_ENC$it" }
    }

    fun decode(storedValue: String?, cipher: KeyCipher): DecodedApiKey {
        if (storedValue.isNullOrEmpty()) return DecodedApiKey.Empty
        if (!storedValue.startsWith(PREFIX_ENC)) return DecodedApiKey.Unreadable

        val payload = storedValue.removePrefix(PREFIX_ENC)
        if (payload.isEmpty()) return DecodedApiKey.Unreadable

        return cipher.decrypt(payload).fold(
            onSuccess = { plain ->
                if (plain.isBlank()) DecodedApiKey.Unreadable else DecodedApiKey.Available(plain)
            },
            onFailure = { DecodedApiKey.Unreadable },
        )
    }

    fun planLegacyMigration(storedValue: String?, cipher: KeyCipher): LegacyMigrationAction {
        if (storedValue.isNullOrBlank()) return LegacyMigrationAction.NoOp
        if (storedValue.startsWith(PREFIX_ENC)) return LegacyMigrationAction.NoOp

        return encode(storedValue, cipher).fold(
            onSuccess = { encoded ->
                if (encoded != null) {
                    LegacyMigrationAction.ReplaceWithEncrypted(encoded)
                } else {
                    LegacyMigrationAction.NoOp
                }
            },
            onFailure = { LegacyMigrationAction.Failed },
        )
    }
}
