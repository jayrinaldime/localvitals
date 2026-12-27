package com.watchcompanion.app.ble.protocol.zepp

import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Session key material derived from NIST B-163 ECDH shared secret and 16-byte `authKey`.
 */
data class ZeppSessionCrypto(val r0: Long, val r1: Long, val sessionKey: ByteArray) {
    fun packetKey(sessId: Int): ByteArray {
        val sid = (sessId and 0xFF).toByte()
        return ByteArray(sessionKey.size) { i -> (sessionKey[i].toInt() xor sid.toInt()).toByte() }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ZeppSessionCrypto) return false
        return r0 == other.r0 && r1 == other.r1 && sessionKey.contentEquals(other.sessionKey)
    }

    override fun hashCode(): Int = 31 * (31 * r0.hashCode() + r1.hashCode()) + sessionKey.contentHashCode()
}

/**
 * ZeppOS `o4g` AES-128-ECB + nonce + CRC32 encryption and AuthModule2 challenge builder.
 * Matches `core/src/core/ble/zepp/crypto_b163.py` bit-for-bit.
 */
object O4gCipher {
    fun deriveSessionCrypto(shared24: ByteArray, authKey: ByteArray): ZeppSessionCrypto {
        if (shared24.size != 24) {
            throw ZeppCryptoException("Shared secret must be 24 bytes, got ${shared24.size}")
        }
        if (authKey.size != 16) {
            throw ZeppCryptoException("authKey must be 16 bytes, got ${authKey.size}")
        }
        val r0 = readU32Le(shared24, 0)
        val r1 = readU32Le(shared24, 4)
        val sessionKey = ByteArray(16) { i ->
            (shared24[8 + i].toInt() xor authKey[i].toInt()).toByte()
        }
        return ZeppSessionCrypto(r0 = r0, r1 = r1, sessionKey = sessionKey)
    }

    fun aes128EcbEncrypt(key: ByteArray, data: ByteArray): ByteArray {
        if (key.size != 16) {
            throw ZeppCryptoException("AES-128 key must be 16 bytes, got ${key.size}")
        }
        if (data.size % 16 != 0) {
            throw ZeppCryptoException("AES-128-ECB input must be a multiple of 16 bytes, got ${data.size}")
        }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }

    fun aes128EcbDecrypt(key: ByteArray, data: ByteArray): ByteArray {
        if (key.size != 16) {
            throw ZeppCryptoException("AES-128 key must be 16 bytes, got ${key.size}")
        }
        if (data.size % 16 != 0) {
            throw ZeppCryptoException("AES-128-ECB ciphertext must be a multiple of 16 bytes, got ${data.size}")
        }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(data)
    }

    fun buildAuthChallengePayload(authKey: ByteArray, sessionKey: ByteArray, random16: ByteArray): ByteArray {
        if (random16.size != 16) {
            throw ZeppCryptoException("Challenge random must be 16 bytes, got ${random16.size}")
        }
        val out = ByteArray(33)
        out[0] = 0x05
        aes128EcbEncrypt(authKey, random16).copyInto(out, 1)
        aes128EcbEncrypt(sessionKey, random16).copyInto(out, 17)
        return out
    }

    fun encrypt(crypto: ZeppSessionCrypto, sessId: Int, plaintext: ByteArray): ByteArray {
        val nonce = ByteArray(4)
        writeU32Le(nonce, 0, crypto.r0)
        val crcInput = plaintext + nonce
        val crc = ByteArray(4)
        writeU32Le(crc, 0, crc32(crcInput))
        val rawLen = plaintext.size + 8
        val paddedLen = ((rawLen + 15) / 16) * 16
        val blob = ByteArray(paddedLen)
        plaintext.copyInto(blob, 0)
        nonce.copyInto(blob, plaintext.size)
        crc.copyInto(blob, plaintext.size + 4)
        return aes128EcbEncrypt(crypto.packetKey(sessId), blob)
    }

    @Suppress("ThrowsCount")
    fun decrypt(crypto: ZeppSessionCrypto, sessId: Int, origLen: Int, ciphertext: ByteArray): ByteArray {
        if (origLen < 0) {
            throw ZeppCryptoException("Invalid origLen: $origLen")
        }
        if (ciphertext.size < origLen + 8 || ciphertext.size % 16 != 0) {
            throw ZeppCryptoException(
                "Ciphertext length ${ciphertext.size} invalid for origLen=$origLen"
            )
        }
        val pt = aes128EcbDecrypt(crypto.packetKey(sessId), ciphertext)
        val data = pt.copyOfRange(0, origLen)
        val nonce = pt.copyOfRange(origLen, origLen + 4)
        val expectedCrc = readU32Le(pt, origLen + 4)
        val actualCrc = crc32(data + nonce)
        if (actualCrc != expectedCrc) {
            throw ZeppCryptoException(
                "o4g CRC32 mismatch: got 0x${actualCrc.toString(16)}, expected 0x${expectedCrc.toString(16)}"
            )
        }
        return data
    }

    internal fun crc32(bytes: ByteArray): Long {
        val crc = CRC32()
        crc.update(bytes)
        return crc.value and 0xFFFFFFFFL
    }

    internal fun readU32Le(buf: ByteArray, offset: Int): Long = ((buf[offset].toLong() and 0xFFL)) or
        ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
        ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
        ((buf[offset + 3].toLong() and 0xFFL) shl 24)

    internal fun writeU32Le(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = (value and 0xFFL).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
    }
}
