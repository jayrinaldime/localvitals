"""Pure-Python NIST B-163 ECDH (GF(2^163)) & ZeppOS o4g AES-128-ECB encryption."""

from __future__ import annotations

import secrets
import struct
import zlib
from dataclasses import dataclass

from Crypto.Cipher import AES

# NIST B-163 (sect163r2) domain parameters
_B163_M = 163
_B163_POLY = (1 << 163) | (1 << 7) | (1 << 6) | (1 << 3) | 1
_B163_A = 1
_B163_GX = 0x3F0EBA16286A2D57EA0991168D4994637E8343E36
_B163_GY = 0x0D51FBC6C71A0094FA2CDD545B11C5C0C797324F1
_B163_N = 0x40000000000000000000292FE77E70C12A4234C33

_POINT_INF: tuple[int, int] | None = None


class ZeppCryptoError(ValueError):
    """Raised on invalid keys, ECDH point errors, or o4g CRC32 mismatches."""


def _gf_mul(a: int, b: int) -> int:
    """Multiply two elements in GF(2^163) modulo x^163 + x^7 + x^6 + x^3 + 1."""
    res = 0
    while b:
        if b & 1:
            res ^= a
        b >>= 1
        a <<= 1
        if a & (1 << _B163_M):
            a ^= _B163_POLY
    return res


def _gf_sq(a: int) -> int:
    return _gf_mul(a, a)


def _gf_inv(a: int) -> int:
    """Multiplicative inverse in GF(2^163) via Extended Euclidean Algorithm over GF(2)[x]."""
    if a == 0:
        raise ZeppCryptoError("Cannot invert 0 in GF(2^163)")
    u, v = a, _B163_POLY
    g1, g2 = 1, 0
    while u != 1:
        j = u.bit_length() - v.bit_length()
        if j < 0:
            u, v = v, u
            g1, g2 = g2, g1
            j = -j
        u ^= v << j
        g1 ^= g2 << j
    return g1


def _ec_add(p: tuple[int, int] | None, q: tuple[int, int] | None) -> tuple[int, int] | None:
    """Elliptic curve point addition on y^2 + xy = x^3 + a*x^2 + b over GF(2^163)."""
    if p is None:
        return q
    if q is None:
        return p
    x1, y1 = p
    x2, y2 = q
    if x1 == x2:
        if y1 == y2:
            return _ec_double(p)
        return None
    lam = _gf_mul(y1 ^ y2, _gf_inv(x1 ^ x2))
    x3 = _gf_sq(lam) ^ lam ^ x1 ^ x2 ^ _B163_A
    y3 = _gf_mul(lam, x1 ^ x3) ^ x3 ^ y1
    return (x3, y3)


def _ec_double(p: tuple[int, int] | None) -> tuple[int, int] | None:
    if p is None:
        return None
    x1, y1 = p
    if x1 == 0:
        return None
    lam = x1 ^ _gf_mul(y1, _gf_inv(x1))
    x3 = _gf_sq(lam) ^ lam ^ _B163_A
    y3 = _gf_sq(x1) ^ _gf_mul(lam ^ 1, x3)
    return (x3, y3)


def _ec_scalar_mul(k: int, point: tuple[int, int]) -> tuple[int, int] | None:
    """Scalar multiplication k * P using double-and-add."""
    result: tuple[int, int] | None = None
    addend: tuple[int, int] | None = point
    scalar = k
    while scalar > 0:
        if scalar & 1:
            result = _ec_add(result, addend)
        addend = _ec_double(addend)
        scalar >>= 1
    return result


def generate_b163_keypair(priv_bytes: bytes | None = None) -> tuple[bytes, bytes]:
    """Generate a NIST B-163 (priv_24, pub_48) keypair in little-endian Zepp wire format."""
    if priv_bytes is None:
        k = secrets.randbelow(_B163_N - 2) + 1
        priv_bytes = k.to_bytes(24, "little")
    else:
        if len(priv_bytes) != 24:
            raise ZeppCryptoError(f"B-163 private key must be 24 bytes, got {len(priv_bytes)}")
        k = int.from_bytes(priv_bytes, "little")
        if k <= 0:
            raise ZeppCryptoError("B-163 private key scalar must be positive")

    pub = _ec_scalar_mul(k, (_B163_GX, _B163_GY))
    if pub is None:
        raise ZeppCryptoError("Degenerate B-163 keypair (point at infinity)")
    pub_bytes = pub[0].to_bytes(24, "little") + pub[1].to_bytes(24, "little")
    return priv_bytes, pub_bytes


def compute_b163_shared_secret(priv_24: bytes, peer_pub_48: bytes) -> bytes:
    """Compute the 24-byte LE NIST B-163 ECDH shared secret from local priv and peer pub."""
    if len(priv_24) != 24:
        raise ZeppCryptoError(f"B-163 private key must be 24 bytes, got {len(priv_24)}")
    if len(peer_pub_48) != 48:
        raise ZeppCryptoError(f"B-163 peer public key must be 48 bytes, got {len(peer_pub_48)}")
    k = int.from_bytes(priv_24, "little")
    px = int.from_bytes(peer_pub_48[:24], "little")
    py = int.from_bytes(peer_pub_48[24:48], "little")
    shared = _ec_scalar_mul(k, (px, py))
    if shared is None:
        raise ZeppCryptoError("ECDH produced point at infinity")
    return shared[0].to_bytes(24, "little")


@dataclass(frozen=True, slots=True)
class ZeppSessionCrypto:
    """Session key material derived from B-163 ECDH shared secret and 16-byte authKey."""

    r0: int
    r1: int
    session_key: bytes

    def packet_key(self, sess_id: int) -> bytes:
        sid = sess_id & 0xFF
        return bytes(b ^ sid for b in self.session_key)


def derive_session_crypto(shared_24: bytes, auth_key: bytes) -> ZeppSessionCrypto:
    """Derive (r0, r1, session_key) from 24-byte ECDH shared secret and 16-byte authKey."""
    if len(shared_24) != 24:
        raise ZeppCryptoError(f"Shared secret must be 24 bytes, got {len(shared_24)}")
    if len(auth_key) != 16:
        raise ZeppCryptoError(f"authKey must be 16 bytes, got {len(auth_key)}")
    r0, r1 = struct.unpack("<II", shared_24[:8])
    session_key = bytes(shared_24[8 + i] ^ auth_key[i] for i in range(16))
    return ZeppSessionCrypto(r0=r0, r1=r1, session_key=session_key)


def aes128_ecb_encrypt(key: bytes, data: bytes) -> bytes:
    if len(key) != 16:
        raise ZeppCryptoError(f"AES-128 key must be 16 bytes, got {len(key)}")
    if len(data) % 16 != 0:
        raise ZeppCryptoError(f"AES-128-ECB input must be a multiple of 16 bytes, got {len(data)}")
    return AES.new(key, AES.MODE_ECB).encrypt(data)


def aes128_ecb_decrypt(key: bytes, data: bytes) -> bytes:
    if len(key) != 16:
        raise ZeppCryptoError(f"AES-128 key must be 16 bytes, got {len(key)}")
    if len(data) % 16 != 0:
        raise ZeppCryptoError(
            f"AES-128-ECB ciphertext must be a multiple of 16 bytes, got {len(data)}"
        )
    return AES.new(key, AES.MODE_ECB).decrypt(data)


def build_auth_challenge_payload(auth_key: bytes, session_key: bytes, random_16: bytes) -> bytes:
    """Build AuthModule2 step 3 payload: [0x05] + AES(authKey, rand) + AES(sessionKey, rand)."""
    if len(random_16) != 16:
        raise ZeppCryptoError(f"Challenge random must be 16 bytes, got {len(random_16)}")
    return (
        b"\x05"
        + aes128_ecb_encrypt(auth_key, random_16)
        + aes128_ecb_encrypt(session_key, random_16)
    )


def o4g_encrypt(
    crypto: ZeppSessionCrypto,
    sess_id: int,
    plaintext: bytes,
) -> bytes:
    """Encrypt a Channel V2 module payload using ZeppOS o4g (nonce + CRC32 + zero-pad + AES-ECB)."""
    nonce = struct.pack("<I", crypto.r0)
    crc = struct.pack("<I", zlib.crc32(plaintext + nonce) & 0xFFFFFFFF)
    blob = plaintext + nonce + crc
    pad_len = (-len(blob)) % 16
    if pad_len:
        blob += b"\x00" * pad_len
    return aes128_ecb_encrypt(crypto.packet_key(sess_id), blob)


def o4g_decrypt(
    crypto: ZeppSessionCrypto,
    sess_id: int,
    orig_len: int,
    ciphertext: bytes,
) -> bytes:
    """Decrypt and CRC32-verify a Channel V2 o4g encrypted payload."""
    if orig_len < 0:
        raise ZeppCryptoError(f"Invalid orig_len: {orig_len}")
    if len(ciphertext) < orig_len + 8 or len(ciphertext) % 16 != 0:
        raise ZeppCryptoError(
            f"Ciphertext length {len(ciphertext)} invalid for orig_len={orig_len}"
        )
    pt = aes128_ecb_decrypt(crypto.packet_key(sess_id), ciphertext)
    data = pt[:orig_len]
    nonce = pt[orig_len : orig_len + 4]
    expected_crc = struct.unpack("<I", pt[orig_len + 4 : orig_len + 8])[0]
    actual_crc = zlib.crc32(data + nonce) & 0xFFFFFFFF
    if actual_crc != expected_crc:
        raise ZeppCryptoError(
            f"o4g CRC32 mismatch: got 0x{actual_crc:08x}, expected 0x{expected_crc:08x}"
        )
    return data
