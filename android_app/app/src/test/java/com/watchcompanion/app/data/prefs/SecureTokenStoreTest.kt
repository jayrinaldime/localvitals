package com.watchcompanion.app.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.watchcompanion.app.testutil.JvmAesGcmCipherProvider
import java.io.File
import java.security.GeneralSecurityException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SecureTokenStoreTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun saveAndGetToken_roundTripsEncryptedAndNeverPersistsPlaintext() = runTest {
        val storeFile = File(tempDir, "secure_token.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { storeFile }
        )
        val tokenStore = SecureTokenStore(
            dataStore = dataStore,
            cipherProvider = JvmAesGcmCipherProvider()
        )
        val secret = "super-secret-watch-api-token-12345"

        assertFalse(tokenStore.hasTokenFlow.first())
        assertNull(tokenStore.getToken())

        tokenStore.saveToken(secret)

        assertTrue(tokenStore.hasTokenFlow.first())
        assertEquals(secret, tokenStore.getToken())

        val persistedRaw = storeFile.readText(Charsets.ISO_8859_1)
        assertFalse(
            persistedRaw.contains(secret),
            "Plaintext token must never appear in DataStore file"
        )

        tokenStore.clearToken()
        assertFalse(tokenStore.hasTokenFlow.first())
        assertNull(tokenStore.getToken())
    }

    @Test
    fun getToken_clearsCorruptedCiphertextAndReturnsNullOnSecurityException() = runTest {
        val storeFile = File(tempDir, "corrupted_token.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { storeFile }
        )
        // Encrypt with key A, then attempt decrypt with key B (simulates device restore)
        val writerStore = SecureTokenStore(
            dataStore = dataStore,
            cipherProvider = JvmAesGcmCipherProvider(JvmAesGcmCipherProvider.generateAes256Key())
        )
        writerStore.saveToken("token-before-restore")
        assertTrue(writerStore.hasTokenFlow.first())

        val readerAfterRestore = SecureTokenStore(
            dataStore = dataStore,
            cipherProvider = JvmAesGcmCipherProvider(JvmAesGcmCipherProvider.generateAes256Key())
        )

        assertNull(readerAfterRestore.getToken())
        assertFalse(readerAfterRestore.hasTokenFlow.first())
    }

    @Test
    fun getToken_handlesThrowingCipherProviderGracefully() = runTest {
        val storeFile = File(tempDir, "throwing_token.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { storeFile }
        )
        val failingProvider = object : CipherProvider {
            override fun encrypt(plaintext: ByteArray): EncryptedPayload =
                EncryptedPayload(iv = ByteArray(12) { 1 }, ciphertext = ByteArray(16) { 2 })

            override fun decrypt(payload: EncryptedPayload): ByteArray =
                throw GeneralSecurityException("Keystore key invalidated")
        }
        val tokenStore = SecureTokenStore(dataStore = dataStore, cipherProvider = failingProvider)
        tokenStore.saveToken("some-token")
        assertTrue(tokenStore.hasTokenFlow.first())

        assertNull(tokenStore.getToken())
        assertFalse(tokenStore.hasTokenFlow.first())
    }
}
