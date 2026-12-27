package com.watchcompanion.app.ble.protocol.zepp

import java.math.BigInteger
import java.security.SecureRandom

class ZeppCryptoException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * Pure-Kotlin NIST B-163 (`sect163r2`) ECDH over `GF(2^163)`.
 * Matches `core/src/core/ble/zepp/crypto_b163.py` bit-for-bit.
 */
@Suppress("ThrowsCount", "LoopWithTooManyJumpStatements")
object B163Ecdh {
    private const val M = 163
    private val POLY: BigInteger = BigInteger.ZERO
        .setBit(163)
        .setBit(7)
        .setBit(6)
        .setBit(3)
        .setBit(0)
    private val A: BigInteger = BigInteger.ONE
    private val GX = BigInteger("3f0eba16286a2d57ea0991168d4994637e8343e36", 16)
    private val GY = BigInteger("0d51fbc6c71a0094fa2cdd545b11c5c0c797324f1", 16)
    private val N = BigInteger("40000000000000000000292fe77e70c12a4234c33", 16)
    private val TWO = BigInteger.valueOf(2)
    private val RANDOM = SecureRandom()

    data class Point(val x: BigInteger, val y: BigInteger)

    data class KeyPair(val privateKey24: ByteArray, val publicKey48: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is KeyPair) return false
            return privateKey24.contentEquals(other.privateKey24) &&
                publicKey48.contentEquals(other.publicKey48)
        }

        override fun hashCode(): Int = 31 * privateKey24.contentHashCode() + publicKey48.contentHashCode()
    }

    private fun gfMul(aIn: BigInteger, bIn: BigInteger): BigInteger {
        var a = aIn
        var b = bIn
        var res = BigInteger.ZERO
        while (b.signum() > 0) {
            if (b.testBit(0)) {
                res = res.xor(a)
            }
            b = b.shiftRight(1)
            a = a.shiftLeft(1)
            if (a.testBit(M)) {
                a = a.xor(POLY)
            }
        }
        return res
    }

    private fun gfSq(a: BigInteger): BigInteger = gfMul(a, a)

    private fun gfInv(a: BigInteger): BigInteger {
        if (a.signum() == 0) {
            throw ZeppCryptoException("Cannot invert 0 in GF(2^163)")
        }
        var u = a
        var v = POLY
        var g1 = BigInteger.ONE
        var g2 = BigInteger.ZERO
        while (u != BigInteger.ONE) {
            var j = u.bitLength() - v.bitLength()
            if (j < 0) {
                val tmpU = u
                u = v
                v = tmpU
                val tmpG = g1
                g1 = g2
                g2 = tmpG
                j = -j
            }
            u = u.xor(v.shiftLeft(j))
            g1 = g1.xor(g2.shiftLeft(j))
        }
        return g1
    }

    private fun ecDouble(p: Point?): Point? {
        if (p == null || p.x.signum() == 0) return null
        val lam = p.x.xor(gfMul(p.y, gfInv(p.x)))
        val x3 = gfSq(lam).xor(lam).xor(A)
        val y3 = gfSq(p.x).xor(gfMul(lam.xor(BigInteger.ONE), x3))
        return Point(x3, y3)
    }

    private fun ecAdd(p: Point?, q: Point?): Point? {
        if (p == null) return q
        if (q == null) return p
        if (p.x == q.x) {
            return if (p.y == q.y) ecDouble(p) else null
        }
        val lam = gfMul(p.y.xor(q.y), gfInv(p.x.xor(q.x)))
        val x3 = gfSq(lam).xor(lam).xor(p.x).xor(q.x).xor(A)
        val y3 = gfMul(lam, p.x.xor(x3)).xor(x3).xor(p.y)
        return Point(x3, y3)
    }

    private fun ecScalarMul(kIn: BigInteger, point: Point): Point? {
        var result: Point? = null
        var addend: Point? = point
        var scalar = kIn
        while (scalar.signum() > 0) {
            if (scalar.testBit(0)) {
                result = ecAdd(result, addend)
            }
            addend = ecDouble(addend)
            scalar = scalar.shiftRight(1)
        }
        return result
    }

    fun generateKeypair(privBytes: ByteArray? = null): KeyPair {
        val priv24: ByteArray
        val k: BigInteger
        if (privBytes == null) {
            var candidate: BigInteger
            do {
                candidate = BigInteger(N.bitLength(), RANDOM)
            } while (candidate <= BigInteger.ZERO || candidate >= N.subtract(TWO))
            k = candidate.add(BigInteger.ONE)
            priv24 = k.toLittleEndianBytes(24)
        } else {
            if (privBytes.size != 24) {
                throw ZeppCryptoException("B-163 private key must be 24 bytes, got ${privBytes.size}")
            }
            priv24 = privBytes.copyOf()
            k = priv24.fromLittleEndianBytes()
            if (k.signum() <= 0) {
                throw ZeppCryptoException("B-163 private key scalar must be positive")
            }
        }
        val pub = ecScalarMul(k, Point(GX, GY))
            ?: throw ZeppCryptoException("Degenerate B-163 keypair (point at infinity)")
        val pub48 = ByteArray(48)
        pub.x.toLittleEndianBytes(24).copyInto(pub48, 0)
        pub.y.toLittleEndianBytes(24).copyInto(pub48, 24)
        return KeyPair(priv24, pub48)
    }

    fun computeSharedSecret(priv24: ByteArray, peerPub48: ByteArray): ByteArray {
        if (priv24.size != 24) {
            throw ZeppCryptoException("B-163 private key must be 24 bytes, got ${priv24.size}")
        }
        if (peerPub48.size != 48) {
            throw ZeppCryptoException("B-163 peer public key must be 48 bytes, got ${peerPub48.size}")
        }
        val k = priv24.fromLittleEndianBytes()
        val px = peerPub48.copyOfRange(0, 24).fromLittleEndianBytes()
        val py = peerPub48.copyOfRange(24, 48).fromLittleEndianBytes()
        val shared = ecScalarMul(k, Point(px, py))
            ?: throw ZeppCryptoException("ECDH produced point at infinity")
        return shared.x.toLittleEndianBytes(24)
    }

    private fun BigInteger.toLittleEndianBytes(length: Int): ByteArray {
        val be = this.toByteArray()
        val out = ByteArray(length)
        var outIdx = 0
        for (i in be.lastIndex downTo 0) {
            if (i == 0 && be[i].toInt() == 0 && be.size > 1) continue
            if (outIdx >= length) break
            out[outIdx++] = be[i]
        }
        return out
    }

    private fun ByteArray.fromLittleEndianBytes(): BigInteger {
        val be = ByteArray(this.size)
        for (i in this.indices) {
            be[this.lastIndex - i] = this[i]
        }
        return BigInteger(1, be)
    }
}
