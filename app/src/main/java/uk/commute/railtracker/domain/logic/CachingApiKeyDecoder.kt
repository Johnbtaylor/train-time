package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.data.preferences.KeyCipher

/**
 * Caches the decoded API key by its raw stored ciphertext string so unrelated DataStore writes
 * (e.g. cached board refreshes) do not trigger redundant Android Keystore decrypt IPCs (M12).
 *
 * Only [DecodedApiKey.Empty] and [DecodedApiKey.Available] are cached; [DecodedApiKey.Unreadable]
 * is never cached so transient post-boot keystore2 failures can recover automatically (R1).
 */
class CachingApiKeyDecoder(
    private val cipher: KeyCipher,
) {
    private val lock = Any()
    private var hasCachedValue: Boolean = false
    private var cachedRawValue: String? = null
    private var cachedDecoded: DecodedApiKey = DecodedApiKey.Empty

    fun decode(storedValue: String?): DecodedApiKey {
        synchronized(lock) {
            if (hasCachedValue && cachedRawValue == storedValue) {
                return cachedDecoded
            }
        }

        val decoded = ApiKeyCodec.decode(storedValue, cipher)

        synchronized(lock) {
            if (decoded is DecodedApiKey.Unreadable) {
                hasCachedValue = false
                cachedRawValue = null
                cachedDecoded = DecodedApiKey.Empty
            } else {
                cachedRawValue = storedValue
                cachedDecoded = decoded
                hasCachedValue = true
            }
        }
        return decoded
    }
}
