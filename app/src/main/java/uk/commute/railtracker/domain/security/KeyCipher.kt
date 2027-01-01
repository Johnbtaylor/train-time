package uk.commute.railtracker.domain.security

interface KeyCipher {
    fun encrypt(plainText: String): Result<String>
    fun decrypt(cipherText: String): Result<String>
}
