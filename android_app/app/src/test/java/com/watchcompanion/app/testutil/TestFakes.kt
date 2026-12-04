package com.watchcompanion.app.testutil

import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.prefs.CipherProvider
import com.watchcompanion.app.data.prefs.EncryptedPayload
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.TestDispatcher

class FakeClock(var epochSeconds: Long) : Clock {
    override fun nowEpochSeconds(): Long = epochSeconds
    override fun nowEpochMillis(): Long = epochSeconds * 1_000L
}

class TestCoroutineDispatchers(dispatcher: TestDispatcher) : CoroutineDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
}

/**
 * Pure JVM AES-256-GCM [CipherProvider] for unit testing [com.watchcompanion.app.data.prefs.SecureTokenStore]
 * without requiring Android hardware Keystore.
 */
class JvmAesGcmCipherProvider(private val key: SecretKey = generateAes256Key()) : CipherProvider {
    private val secureRandom = SecureRandom()

    override fun encrypt(plaintext: ByteArray): EncryptedPayload {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(iv = iv, ciphertext = ciphertext)
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, payload.iv))
        return cipher.doFinal(payload.ciphertext)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128

        fun generateAes256Key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
}
