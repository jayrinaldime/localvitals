package com.watchcompanion.app.data.prefs

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Dedicated DataStore excluded from Android Auto Backup & Device Transfer via
 * `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml`.
 */
private val Context.secureTokenDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "secure_token"
)

/**
 * Abstraction over AES-GCM encryption/decryption so [SecureTokenStore] can run
 * hardware-backed AndroidKeyStore crypto on device and deterministic JVM crypto in unit tests.
 */
interface CipherProvider {
    fun encrypt(plaintext: ByteArray): EncryptedPayload
    fun decrypt(payload: EncryptedPayload): ByteArray
}

data class EncryptedPayload(val iv: ByteArray, val ciphertext: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncryptedPayload) return false
        return iv.contentEquals(other.iv) && ciphertext.contentEquals(other.ciphertext)
    }

    override fun hashCode(): Int = 31 * iv.contentHashCode() + ciphertext.contentHashCode()
}

class AndroidKeystoreCipherProvider(private val keyAlias: String = DEFAULT_KEY_ALIAS) : CipherProvider {
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun encrypt(plaintext: ByteArray): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(iv = cipher.iv, ciphertext = ciphertext)
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, payload.iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), gcmSpec)
        return cipher.doFinal(payload.ciphertext)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "watch_companion_api_token_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val AES_KEY_SIZE_BITS = 256
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

/**
 * Hardware-backed encrypted storage for `WATCH_API_TOKEN`.
 * Stores only random-IV AES-GCM ciphertext (Base64 encoded) in a backup-excluded DataStore.
 */
class SecureTokenStore(private val dataStore: DataStore<Preferences>, private val cipherProvider: CipherProvider) {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.secureTokenDataStore,
        cipherProvider = AndroidKeystoreCipherProvider()
    )

    val hasTokenFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        !prefs[Keys.ENCRYPTED_TOKEN].isNullOrBlank() && !prefs[Keys.TOKEN_IV].isNullOrBlank()
    }

    suspend fun saveToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            clearToken()
            return
        }
        val payload = cipherProvider.encrypt(trimmed.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        dataStore.edit { prefs ->
            prefs[Keys.TOKEN_IV] = encoder.encodeToString(payload.iv)
            prefs[Keys.ENCRYPTED_TOKEN] = encoder.encodeToString(payload.ciphertext)
        }
    }

    suspend fun getToken(): String? {
        val prefs = dataStore.data.first()
        val encodedIv = prefs[Keys.TOKEN_IV]
        val encodedCiphertext = prefs[Keys.ENCRYPTED_TOKEN]
        if (encodedIv.isNullOrBlank() || encodedCiphertext.isNullOrBlank()) {
            return null
        }

        return try {
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(encodedIv)
            val ciphertext = decoder.decode(encodedCiphertext)
            val plaintext = cipherProvider.decrypt(EncryptedPayload(iv = iv, ciphertext = ciphertext))
            plaintext.toString(Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            clearToken()
            null
        } catch (_: IllegalArgumentException) {
            clearToken()
            null
        }
    }

    suspend fun clearToken() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.TOKEN_IV)
            prefs.remove(Keys.ENCRYPTED_TOKEN)
        }
    }

    suspend fun saveDeviceAuthKey(mac: String, keyBytes: ByteArray) {
        val norm = normalizeMacKey(mac)
        if (keyBytes.size != DEVICE_AUTH_KEY_BYTES) {
            throw IllegalArgumentException("Device authKey must be $DEVICE_AUTH_KEY_BYTES bytes")
        }
        val payload = cipherProvider.encrypt(keyBytes)
        val encoder = Base64.getEncoder()
        dataStore.edit { prefs ->
            prefs[Keys.deviceAuthKeyIv(norm)] = encoder.encodeToString(payload.iv)
            prefs[Keys.deviceAuthKeyCt(norm)] = encoder.encodeToString(payload.ciphertext)
        }
    }

    suspend fun getDeviceAuthKey(mac: String): ByteArray? {
        val norm = normalizeMacKey(mac)
        val prefs = dataStore.data.first()
        val encodedIv = prefs[Keys.deviceAuthKeyIv(norm)]
        val encodedCt = prefs[Keys.deviceAuthKeyCt(norm)]
        if (encodedIv.isNullOrBlank() || encodedCt.isNullOrBlank()) {
            return null
        }
        return try {
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(encodedIv)
            val ct = decoder.decode(encodedCt)
            val pt = cipherProvider.decrypt(EncryptedPayload(iv = iv, ciphertext = ct))
            if (pt.size == DEVICE_AUTH_KEY_BYTES) pt else null
        } catch (_: GeneralSecurityException) {
            deleteDeviceAuthKey(mac)
            null
        } catch (_: IllegalArgumentException) {
            deleteDeviceAuthKey(mac)
            null
        }
    }

    suspend fun hasDeviceAuthKey(mac: String): Boolean {
        val norm = normalizeMacKey(mac)
        val prefs = dataStore.data.first()
        return !prefs[Keys.deviceAuthKeyCt(norm)].isNullOrBlank() &&
            !prefs[Keys.deviceAuthKeyIv(norm)].isNullOrBlank()
    }

    suspend fun deleteDeviceAuthKey(mac: String) {
        val norm = normalizeMacKey(mac)
        dataStore.edit { prefs ->
            prefs.remove(Keys.deviceAuthKeyIv(norm))
            prefs.remove(Keys.deviceAuthKeyCt(norm))
        }
    }

    private fun normalizeMacKey(mac: String): String = mac.uppercase().replace(Regex("[^0-9A-F]"), "")

    private object Keys {
        val TOKEN_IV = stringPreferencesKey("token_iv_b64")
        val ENCRYPTED_TOKEN = stringPreferencesKey("token_ct_b64")
        fun deviceAuthKeyIv(normMac: String) = stringPreferencesKey("dev_auth_iv_$normMac")
        fun deviceAuthKeyCt(normMac: String) = stringPreferencesKey("dev_auth_ct_$normMac")
    }

    private companion object {
        const val DEVICE_AUTH_KEY_BYTES = 16
    }
}
