#!/usr/bin/env python3
"""
ZVER CAMERA (.zvb2) Chromebook Crostini Companion (Часть М)
Zero-dependency pure-Python 3.8+ implementation of:
  - RFC 7748 X25519
  - NIST FIPS 203 ML-KEM-768
  - IETF draft-connolly-cfrg-xwing-kem (X-Wing = ML-KEM-768 + X25519)
  - ZVB2 post-quantum hybrid backup container (AES-256-GCM + PBKDF2-HMAC-SHA256)
  - Read-compatible with ZVB1 password-encrypted backups as well.

Usage examples on Dell Chromebook 3189 (Crostini Debian):
  python3 tools/zvb2_chromebook.py self-test
  python3 tools/zvb2_chromebook.py keygen -o chromebook_xwing.json
  python3 tools/zvb2_chromebook.py inspect vault.zvb
  python3 tools/zvb2_chromebook.py unpack vault.zvb -o ./restored_dir --sk-json chromebook_xwing.json
  python3 tools/zvb2_chromebook.py pack ./restored_dir -o outbound.zvb --pk ZVER-XWING-PK1:...
"""

from __future__ import annotations

import argparse
import base64
import getpass
import hashlib
import hmac
import json
import os
import secrets
import struct
import sys
import tempfile
from typing import Dict, List, Optional, Tuple

# ---------------------------------------------------------------------------
# Pure-Python AES-256-GCM (NIST SP 800-38D) with optional `cryptography` fast path
# ---------------------------------------------------------------------------

try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM as _CryptAESGCM
except Exception:
    _CryptAESGCM = None

_SBOX = (
    0x63, 0x7C, 0x77, 0x7B, 0xF2, 0x6B, 0x6F, 0xC5, 0x30, 0x01, 0x67, 0x2B, 0xFE, 0xD7, 0xAB, 0x76,
    0xCA, 0x82, 0xC9, 0x7D, 0xFA, 0x59, 0x47, 0xF0, 0xAD, 0xD4, 0xA2, 0xAF, 0x9C, 0xA4, 0x72, 0xC0,
    0xB7, 0xFD, 0x93, 0x26, 0x36, 0x3F, 0xF7, 0xCC, 0x34, 0xA5, 0xE5, 0xF1, 0x71, 0xD8, 0x31, 0x15,
    0x04, 0xC7, 0x23, 0xC3, 0x18, 0x96, 0x05, 0x9A, 0x07, 0x12, 0x80, 0xE2, 0xEB, 0x27, 0xB2, 0x75,
    0x09, 0x83, 0x2C, 0x1A, 0x1B, 0x6E, 0x5A, 0xA0, 0x52, 0x3B, 0xD6, 0xB3, 0x29, 0xE3, 0x2F, 0x84,
    0x53, 0xD1, 0x00, 0xED, 0x20, 0xFC, 0xB1, 0x5B, 0x6A, 0xCB, 0xBE, 0x39, 0x4A, 0x4C, 0x58, 0xCF,
    0xD0, 0xEF, 0xAA, 0xFB, 0x43, 0x4D, 0x33, 0x85, 0x45, 0xF9, 0x02, 0x7F, 0x50, 0x3C, 0x9F, 0xA8,
    0x51, 0xA3, 0x40, 0x8F, 0x92, 0x9D, 0x38, 0xF5, 0xBC, 0xB6, 0xDA, 0x21, 0x10, 0xFF, 0xF3, 0xD2,
    0xCD, 0x0C, 0x13, 0xEC, 0x5F, 0x97, 0x44, 0x17, 0xC4, 0xA7, 0x7E, 0x3D, 0x64, 0x5D, 0x19, 0x73,
    0x60, 0x81, 0x4F, 0xDC, 0x22, 0x2A, 0x90, 0x88, 0x46, 0xEE, 0xB8, 0x14, 0xDE, 0x5E, 0x0B, 0xDB,
    0xE0, 0x32, 0x3A, 0x0A, 0x49, 0x06, 0x24, 0x5C, 0xC2, 0xD3, 0xAC, 0x62, 0x91, 0x95, 0xE4, 0x79,
    0xE7, 0xC8, 0x37, 0x6D, 0x8D, 0xD5, 0x4E, 0xA9, 0x6C, 0x56, 0xF4, 0xEA, 0x65, 0x7A, 0xAE, 0x08,
    0xBA, 0x78, 0x25, 0x2E, 0x1C, 0xA6, 0xB4, 0xC6, 0xE8, 0xDD, 0x74, 0x1F, 0x4B, 0xBD, 0x8B, 0x8A,
    0x70, 0x3E, 0xB5, 0x66, 0x48, 0x03, 0xF6, 0x0E, 0x61, 0x35, 0x57, 0xB9, 0x86, 0xC1, 0x1D, 0x9E,
    0xE1, 0xF8, 0x98, 0x11, 0x69, 0xD9, 0x8E, 0x94, 0x9B, 0x1E, 0x87, 0xE9, 0xCE, 0x55, 0x28, 0xDF,
    0x8C, 0xA1, 0x89, 0x0D, 0xBF, 0xE6, 0x42, 0x68, 0x41, 0x99, 0x2D, 0x0F, 0xB0, 0x54, 0xBB, 0x16,
)
_RCON = (0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36)


def _xtime(a: int) -> int:
    return ((a << 1) ^ 0x1B) & 0xFF if (a & 0x80) else ((a << 1) & 0xFF)


def _aes256_expand_key(key: bytes) -> List[List[int]]:
    assert len(key) == 32
    w = [list(key[4 * i : 4 * i + 4]) for i in range(8)]
    for i in range(8, 60):
        t = list(w[i - 1])
        if i % 8 == 0:
            t = [_SBOX[t[1]] ^ _RCON[(i // 8) - 1], _SBOX[t[2]], _SBOX[t[3]], _SBOX[t[0]]]
        elif i % 8 == 4:
            t = [_SBOX[b] for b in t]
        w.append([w[i - 8][j] ^ t[j] for j in range(4)])
    return w


def _aes256_encrypt_block(rk: List[List[int]], block: bytes) -> bytes:
    s = [[block[r + 4 * c] for c in range(4)] for r in range(4)]
    for c in range(4):
        for r in range(4):
            s[r][c] ^= rk[c][r]
    for rnd in range(1, 15):
        for r in range(4):
            for c in range(4):
                s[r][c] = _SBOX[s[r][c]]
        s[1] = s[1][1:] + s[1][:1]
        s[2] = s[2][2:] + s[2][:2]
        s[3] = s[3][3:] + s[3][:3]
        if rnd < 14:
            for c in range(4):
                a0, a1, a2, a3 = s[0][c], s[1][c], s[2][c], s[3][c]
                t = a0 ^ a1 ^ a2 ^ a3
                u = a0
                s[0][c] ^= t ^ _xtime(a0 ^ a1)
                s[1][c] ^= t ^ _xtime(a1 ^ a2)
                s[2][c] ^= t ^ _xtime(a2 ^ a3)
                s[3][c] ^= t ^ _xtime(a3 ^ u)
        base = rnd * 4
        for c in range(4):
            for r in range(4):
                s[r][c] ^= rk[base + c][r]
    return bytes(s[r][c] for c in range(4) for r in range(4))


def _gf128_mul(x: int, y: int) -> int:
    z = 0
    v = y
    for i in range(128):
        if (x >> (127 - i)) & 1:
            z ^= v
        lsb = v & 1
        v >>= 1
        if lsb:
            v ^= 0xE1000000000000000000000000000000
    return z


def _ghash(h_int: int, aad: bytes, ct: bytes) -> bytes:
    y = 0

    def feed(data: bytes) -> None:
        nonlocal y
        for off in range(0, len(data), 16):
            blk = data[off : off + 16]
            if len(blk) < 16:
                blk = blk + b"\x00" * (16 - len(blk))
            y = _gf128_mul(y ^ int.from_bytes(blk, "big"), h_int)

    feed(aad)
    feed(ct)
    len_blk = struct.pack(">QQ", len(aad) * 8, len(ct) * 8)
    y = _gf128_mul(y ^ int.from_bytes(len_blk, "big"), h_int)
    return y.to_bytes(16, "big")


def aes256_gcm_encrypt(key: bytes, iv: bytes, plaintext: bytes, aad: bytes) -> bytes:
    if _CryptAESGCM is not None:
        return _CryptAESGCM(key).encrypt(iv, plaintext, aad)
    if len(iv) != 12:
        raise ValueError("IV must be 12 bytes")
    rk = _aes256_expand_key(key)
    h_int = int.from_bytes(_aes256_encrypt_block(rk, b"\x00" * 16), "big")
    j0 = iv + b"\x00\x00\x00\x01"
    s0 = _aes256_encrypt_block(rk, j0)
    out = bytearray()
    ctr = 2
    for off in range(0, len(plaintext), 16):
        ks = _aes256_encrypt_block(rk, iv + struct.pack(">I", ctr))
        chunk = plaintext[off : off + 16]
        out.extend(a ^ b for a, b in zip(chunk, ks))
        ctr += 1
    ct = bytes(out)
    gh = _ghash(h_int, aad, ct)
    tag = bytes(a ^ b for a, b in zip(s0, gh))
    return ct + tag


def aes256_gcm_decrypt(key: bytes, iv: bytes, ct_and_tag: bytes, aad: bytes) -> bytes:
    if _CryptAESGCM is not None:
        return _CryptAESGCM(key).decrypt(iv, ct_and_tag, aad)
    if len(iv) != 12 or len(ct_and_tag) < 16:
        raise ValueError("Invalid GCM payload")
    ct, tag = ct_and_tag[:-16], ct_and_tag[-16:]
    rk = _aes256_expand_key(key)
    h_int = int.from_bytes(_aes256_encrypt_block(rk, b"\x00" * 16), "big")
    j0 = iv + b"\x00\x00\x00\x01"
    s0 = _aes256_encrypt_block(rk, j0)
    gh = _ghash(h_int, aad, ct)
    expected_tag = bytes(a ^ b for a, b in zip(s0, gh))
    if not hmac.compare_digest(expected_tag, tag):
        raise ValueError("AES-GCM authentication failed (wrong key/password or tampered data)")
    out = bytearray()
    ctr = 2
    for off in range(0, len(ct), 16):
        ks = _aes256_encrypt_block(rk, iv + struct.pack(">I", ctr))
        chunk = ct[off : off + 16]
        out.extend(a ^ b for a, b in zip(chunk, ks))
        ctr += 1
    return bytes(out)


# ---------------------------------------------------------------------------
# RFC 7748 X25519
# ---------------------------------------------------------------------------

_P25519 = (1 << 255) - 19
_A24 = 121665
X25519_BASEPOINT = bytes([9] + [0] * 31)


def _clamp_x25519_scalar(k: bytes) -> int:
    if len(k) != 32:
        raise ValueError("X25519 scalar must be 32 bytes")
    b = bytearray(k)
    b[0] &= 248
    b[31] &= 127
    b[31] |= 64
    return int.from_bytes(b, "little")


def x25519(scalar: bytes, u_bytes: bytes) -> bytes:
    if len(u_bytes) != 32:
        raise ValueError("X25519 u-coordinate must be 32 bytes")
    k = _clamp_x25519_scalar(scalar)
    u_arr = bytearray(u_bytes)
    u_arr[31] &= 127
    u = int.from_bytes(u_arr, "little") % _P25519

    x1 = u
    x2, z2 = 1, 0
    x3, z3 = u, 1
    swap = 0
    p = _P25519

    for t in range(254, -1, -1):
        kt = (k >> t) & 1
        swap ^= kt
        if swap:
            x2, x3 = x3, x2
            z2, z3 = z3, z2
        swap = kt

        a = (x2 + z2) % p
        aa = (a * a) % p
        b = (x2 - z2) % p
        bb = (b * b) % p
        e = (aa - bb) % p
        c = (x3 + z3) % p
        d = (x3 - z3) % p
        da = (d * a) % p
        cb = (c * b) % p
        x3 = pow((da + cb) % p, 2, p)
        z3 = (x1 * pow((da - cb) % p, 2, p)) % p
        x2 = (aa * bb) % p
        z2 = (e * (aa + _A24 * e)) % p

    if swap:
        x2, x3 = x3, x2
        z2, z3 = z3, z2

    res = (x2 * pow(z2, p - 2, p)) % p
    return res.to_bytes(32, "little")


# ---------------------------------------------------------------------------
# NIST FIPS 203 ML-KEM-768
# ---------------------------------------------------------------------------

MLKEM_Q = 3329
MLKEM_N = 256
MLKEM_K = 3
MLKEM_ETA1 = 2
MLKEM_ETA2 = 2
MLKEM_DU = 10
MLKEM_DV = 4
MLKEM_EK_BYTES = 1184
MLKEM_DK_BYTES = 2400
MLKEM_CT_BYTES = 1088


def _bitrev7(x: int) -> int:
    r = 0
    for _ in range(7):
        r = (r << 1) | (x & 1)
        x >>= 1
    return r


_ZETAS = [pow(17, _bitrev7(i), MLKEM_Q) for i in range(128)]
_BASE_GAMMAS = [pow(17, 2 * _bitrev7(i) + 1, MLKEM_Q) for i in range(128)]
_INV_128 = 3303


def _ntt(poly: List[int]) -> List[int]:
    f = list(poly)
    i = 1
    length = 128
    while length >= 2:
        for start in range(0, 256, 2 * length):
            zeta = _ZETAS[i]
            i += 1
            for j in range(start, start + length):
                t = (zeta * f[j + length]) % MLKEM_Q
                f[j + length] = (f[j] - t) % MLKEM_Q
                f[j] = (f[j] + t) % MLKEM_Q
        length //= 2
    return f


def _inv_ntt(poly_hat: List[int]) -> List[int]:
    f = list(poly_hat)
    i = 127
    length = 2
    while length <= 128:
        for start in range(0, 256, 2 * length):
            zeta = _ZETAS[i]
            i -= 1
            for j in range(start, start + length):
                t = f[j]
                f[j] = (t + f[j + length]) % MLKEM_Q
                f[j + length] = (zeta * (f[j + length] - t)) % MLKEM_Q
        length *= 2
    return [(x * _INV_128) % MLKEM_Q for x in f]


def _mul_ntts(f: List[int], g: List[int]) -> List[int]:
    out = [0] * 256
    for i in range(128):
        a0, a1 = f[2 * i], f[2 * i + 1]
        b0, b1 = g[2 * i], g[2 * i + 1]
        gam = _BASE_GAMMAS[i]
        out[2 * i] = (a0 * b0 + a1 * b1 * gam) % MLKEM_Q
        out[2 * i + 1] = (a0 * b1 + a1 * b0) % MLKEM_Q
    return out


def _poly_add(a: List[int], b: List[int]) -> List[int]:
    return [(x + y) % MLKEM_Q for x, y in zip(a, b)]


def _poly_sub(a: List[int], b: List[int]) -> List[int]:
    return [(x - y) % MLKEM_Q for x, y in zip(a, b)]


def _compress(x: int, d: int) -> int:
    return (((x << d) + 1664) // MLKEM_Q) & ((1 << d) - 1)


def _decompress(y: int, d: int) -> int:
    return ((y * MLKEM_Q) + (1 << (d - 1))) >> d


def _byte_encode(coeffs: List[int], d: int) -> bytes:
    buf = bytearray(32 * d)
    mask = (1 << d) - 1
    bit_pos = 0
    for c in coeffs:
        v = c & mask
        for b in range(d):
            if (v >> b) & 1:
                buf[bit_pos >> 3] |= 1 << (bit_pos & 7)
            bit_pos += 1
    return bytes(buf)


def _byte_decode(data: bytes, d: int, check_q: bool = False) -> List[int]:
    coeffs = [0] * 256
    bit_pos = 0
    for i in range(256):
        val = 0
        for b in range(d):
            bit = (data[bit_pos >> 3] >> (bit_pos & 7)) & 1
            val |= bit << b
            bit_pos += 1
        if check_q and val >= MLKEM_Q:
            raise ValueError("Invalid ML-KEM encoding coefficient >= 3329")
        coeffs[i] = val if d < 12 else (val % MLKEM_Q)
    return coeffs


def _sample_ntt(rho: bytes, j_byte: int, i_byte: int) -> List[int]:
    stream = hashlib.shake_128(rho + bytes([j_byte, i_byte])).digest(840)
    a = [0] * 256
    idx = 0
    p = 0
    while idx < 256:
        if p + 3 > len(stream):
            stream = hashlib.shake_128(rho + bytes([j_byte, i_byte])).digest(len(stream) + 256)
        b0, b1, b2 = stream[p], stream[p + 1], stream[p + 2]
        p += 3
        d1 = b0 + 256 * (b1 & 0x0F)
        d2 = (b1 >> 4) + 16 * b2
        if d1 < MLKEM_Q:
            a[idx] = d1
            idx += 1
        if d2 < MLKEM_Q and idx < 256:
            a[idx] = d2
            idx += 1
    return a


def _sample_cbd_eta2(sigma: bytes, nonce: int) -> List[int]:
    b = hashlib.shake_256(sigma + bytes([nonce])).digest(128)
    f = [0] * 256
    for i in range(256):
        bit_off = 4 * i
        byte_val = b[bit_off >> 3]
        nibble = (byte_val >> (bit_off & 7)) & 0x0F
        x = (nibble & 1) + ((nibble >> 1) & 1)
        y = ((nibble >> 2) & 1) + ((nibble >> 3) & 1)
        f[i] = (x - y) % MLKEM_Q
    return f


def _kpke_keygen(d: bytes) -> Tuple[bytes, bytes]:
    g_out = hashlib.sha3_512(d + bytes([MLKEM_K])).digest()
    rho, sigma = g_out[:32], g_out[32:]
    n = 0
    s = [_ntt(_sample_cbd_eta2(sigma, n + idx)) for idx in range(MLKEM_K)]
    n += MLKEM_K
    e = [_ntt(_sample_cbd_eta2(sigma, n + idx)) for idx in range(MLKEM_K)]
    t = []
    for i in range(MLKEM_K):
        acc = [0] * 256
        for j in range(MLKEM_K):
            a_ij = _sample_ntt(rho, j, i)
            acc = _poly_add(acc, _mul_ntts(a_ij, s[j]))
        t.append(_poly_add(acc, e[i]))
    ek = b"".join(_byte_encode(poly, 12) for poly in t) + rho
    dk = b"".join(_byte_encode(poly, 12) for poly in s)
    return ek, dk


def _kpke_encrypt(ek: bytes, m: bytes, r: bytes) -> bytes:
    if len(ek) != MLKEM_EK_BYTES:
        raise ValueError(f"Expected ek length {MLKEM_EK_BYTES}, got {len(ek)}")
    t_hat = [_byte_decode(ek[384 * i : 384 * (i + 1)], 12, check_q=True) for i in range(MLKEM_K)]
    rho = ek[384 * MLKEM_K :]
    n = 0
    y_vec = [_ntt(_sample_cbd_eta2(r, n + i)) for i in range(MLKEM_K)]
    n += MLKEM_K
    e1 = [_sample_cbd_eta2(r, n + i) for i in range(MLKEM_K)]
    n += MLKEM_K
    e2 = _sample_cbd_eta2(r, n)

    u_vec = []
    for i in range(MLKEM_K):
        acc = [0] * 256
        for j in range(MLKEM_K):
            a_ji = _sample_ntt(rho, i, j)  # A^T[i,j] = A[j,i]
            acc = _poly_add(acc, _mul_ntts(a_ji, y_vec[j]))
        u_vec.append(_poly_add(_inv_ntt(acc), e1[i]))

    mu = [_decompress(bit, 1) for bit in _byte_decode(m, 1)]
    w_acc = [0] * 256
    for i in range(MLKEM_K):
        w_acc = _poly_add(w_acc, _mul_ntts(t_hat[i], y_vec[i]))
    v = _poly_add(_poly_add(_inv_ntt(w_acc), e2), mu)

    c1 = b"".join(_byte_encode([_compress(c, MLKEM_DU) for c in u], MLKEM_DU) for u in u_vec)
    c2 = _byte_encode([_compress(c, MLKEM_DV) for c in v], MLKEM_DV)
    return c1 + c2


def _kpke_decrypt(dk_pke: bytes, c: bytes) -> bytes:
    if len(c) != MLKEM_CT_BYTES:
        raise ValueError(f"Expected ct length {MLKEM_CT_BYTES}, got {len(c)}")
    c1_len = 32 * MLKEM_DU * MLKEM_K
    c1, c2 = c[:c1_len], c[c1_len:]
    u_vec = [
        [_decompress(v, MLKEM_DU) for v in _byte_decode(c1[320 * i : 320 * (i + 1)], MLKEM_DU)]
        for i in range(MLKEM_K)
    ]
    v_poly = [_decompress(v, MLKEM_DV) for v in _byte_decode(c2, MLKEM_DV)]
    s_hat = [_byte_decode(dk_pke[384 * i : 384 * (i + 1)], 12) for i in range(MLKEM_K)]
    acc = [0] * 256
    for i in range(MLKEM_K):
        acc = _poly_add(acc, _mul_ntts(s_hat[i], _ntt(u_vec[i])))
    w = _poly_sub(v_poly, _inv_ntt(acc))
    return _byte_encode([_compress(coeff, 1) for coeff in w], 1)


def mlkem768_keygen_internal(d: bytes, z: bytes) -> Tuple[bytes, bytes]:
    ek_pke, dk_pke = _kpke_keygen(d)
    h_ek = hashlib.sha3_256(ek_pke).digest()
    dk = dk_pke + ek_pke + h_ek + z
    return ek_pke, dk


def mlkem768_encaps_internal(ek: bytes, m: bytes) -> Tuple[bytes, bytes]:
    h_ek = hashlib.sha3_256(ek).digest()
    kr = hashlib.sha3_512(m + h_ek).digest()
    k_shared, r = kr[:32], kr[32:]
    ct = _kpke_encrypt(ek, m, r)
    return k_shared, ct


def mlkem768_decaps_internal(dk: bytes, ct: bytes) -> bytes:
    if len(dk) != MLKEM_DK_BYTES or len(ct) != MLKEM_CT_BYTES:
        raise ValueError("Invalid ML-KEM-768 dk or ct size")
    dk_pke = dk[: 384 * MLKEM_K]
    ek_pke = dk[384 * MLKEM_K : 768 * MLKEM_K + 32]
    h_ek = dk[768 * MLKEM_K + 32 : 768 * MLKEM_K + 64]
    z = dk[768 * MLKEM_K + 64 :]
    m_prime = _kpke_decrypt(dk_pke, ct)
    kr = hashlib.sha3_512(m_prime + h_ek).digest()
    k_prime, r_prime = kr[:32], kr[32:]
    k_bar = hashlib.shake_256(z + ct).digest(32)
    c_prime = _kpke_encrypt(ek_pke, m_prime, r_prime)
    if hmac.compare_digest(c_prime, ct):
        return k_prime
    return k_bar


# ---------------------------------------------------------------------------
# IETF X-Wing Hybrid KEM (ML-KEM-768 + X25519)
# ---------------------------------------------------------------------------

XWING_LABEL = b"\\.//^\\"  # 0x5c2e2f2f5e5c (6 bytes)
XWING_PK_BYTES = 1216  # 1184 (ML-KEM-768 ek) + 32 (X25519 pk)
XWING_CT_BYTES = 1120  # 1088 (ML-KEM-768 ct) + 32 (X25519 ct)
XWING_SK_SEED_BYTES = 32
XWING_PK_PREFIX = "ZVER-XWING-PK1:"
XWING_SK_PREFIX = "ZVER-XWING-SK1:"


def _xwing_expand_sk(sk_seed: bytes) -> Tuple[bytes, bytes, bytes, bytes]:
    if len(sk_seed) != XWING_SK_SEED_BYTES:
        raise ValueError("X-Wing sk seed must be 32 bytes")
    expanded = hashlib.shake_256(sk_seed).digest(96)
    ek_m, dk_m = mlkem768_keygen_internal(expanded[:32], expanded[32:64])
    sk_x = expanded[64:96]
    pk_x = x25519(sk_x, X25519_BASEPOINT)
    return dk_m, sk_x, pk_x, ek_m + pk_x


def xwing_keygen(seed: Optional[bytes] = None) -> Tuple[bytes, bytes]:
    sk = secrets.token_bytes(32) if seed is None else seed
    _, _, _, pk = _xwing_expand_sk(sk)
    return pk, sk


def xwing_fingerprint_hex(pk: bytes) -> str:
    return hashlib.sha3_256(b"zver-xwing-pk:" + pk).digest()[:8].hex()


def _xwing_combiner(ss_m: bytes, ss_x: bytes, ct_x: bytes, pk_x: bytes) -> bytes:
    return hashlib.sha3_256(ss_m + ss_x + ct_x + pk_x + XWING_LABEL).digest()


def xwing_encaps(pk: bytes, eseed: Optional[bytes] = None) -> Tuple[bytes, bytes]:
    if len(pk) != XWING_PK_BYTES:
        raise ValueError(f"Expected X-Wing pk {XWING_PK_BYTES} B, got {len(pk)}")
    ek_m, pk_x = pk[:MLKEM_EK_BYTES], pk[MLKEM_EK_BYTES:]
    seed64 = secrets.token_bytes(64) if eseed is None else eseed
    if len(seed64) != 64:
        raise ValueError("Encapsulation seed must be 64 bytes")
    m = seed64[:32]
    ek_x = seed64[32:64]
    ct_x = x25519(ek_x, X25519_BASEPOINT)
    ss_x = x25519(ek_x, pk_x)
    if ss_x == b"\x00" * 32:
        raise ValueError("Rejected low-order X25519 public key")
    ss_m, ct_m = mlkem768_encaps_internal(ek_m, m)
    ss = _xwing_combiner(ss_m, ss_x, ct_x, pk_x)
    return ss, ct_m + ct_x


def xwing_decaps(ct: bytes, sk_seed: bytes) -> bytes:
    if len(ct) != XWING_CT_BYTES:
        raise ValueError(f"Expected X-Wing ct {XWING_CT_BYTES} B, got {len(ct)}")
    dk_m, sk_x, pk_x, _ = _xwing_expand_sk(sk_seed)
    ct_m, ct_x = ct[:MLKEM_CT_BYTES], ct[MLKEM_CT_BYTES:]
    ss_m = mlkem768_decaps_internal(dk_m, ct_m)
    ss_x = x25519(sk_x, ct_x)
    if ss_x == b"\x00" * 32:
        raise ValueError("Rejected low-order X25519 ciphertext")
    return _xwing_combiner(ss_m, ss_x, ct_x, pk_x)


def encode_xwing_pk(pk: bytes) -> str:
    return XWING_PK_PREFIX + base64.urlsafe_b64encode(pk).decode("ascii").rstrip("=")


def decode_xwing_pk(text: str) -> bytes:
    clean = text.strip()
    if clean.startswith(XWING_PK_PREFIX):
        clean = clean[len(XWING_PK_PREFIX) :]
    pad = "=" * ((4 - len(clean) % 4) % 4)
    raw = base64.urlsafe_b64decode(clean + pad)
    if len(raw) != XWING_PK_BYTES:
        raise ValueError(f"Invalid X-Wing public key length: {len(raw)}")
    return raw


def encode_xwing_sk(sk: bytes) -> str:
    return XWING_SK_PREFIX + base64.urlsafe_b64encode(sk).decode("ascii").rstrip("=")


def decode_xwing_sk(text: str) -> bytes:
    clean = text.strip()
    if clean.startswith(XWING_SK_PREFIX):
        clean = clean[len(XWING_SK_PREFIX) :]
    pad = "=" * ((4 - len(clean) % 4) % 4)
    raw = base64.urlsafe_b64decode(clean + pad)
    if len(raw) != XWING_SK_SEED_BYTES:
        raise ValueError(f"Invalid X-Wing secret seed length: {len(raw)}")
    return raw


# ---------------------------------------------------------------------------
# ZVB1 / ZVB2 Archive Container
# ---------------------------------------------------------------------------

MAGIC_ZVB1 = b"ZVB1"
MAGIC_ZVB2 = b"ZVB2"
ZVB2_FLAG_PASSWORD = 0x01
ZVB2_FLAG_XWING_PQ = 0x02

FRAME_MANIFEST = 0x01
FRAME_ENTRY_HEADER = 0x02
FRAME_ENTRY_CHUNK = 0x03
FRAME_EOF = 0x7F
CHUNK_SIZE = 256 * 1024


def _derive_zvb1_key(password: str, salt: bytes, iterations: int) -> bytes:
    return hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, iterations, dklen=32)


def _derive_zvb2_master_key(
    password: Optional[str],
    xwing_ss: Optional[bytes],
    salt: bytes,
    iterations: int,
    flags: int,
) -> bytes:
    has_pwd = (flags & ZVB2_FLAG_PASSWORD) != 0
    has_pq = (flags & ZVB2_FLAG_XWING_PQ) != 0
    pwd_kek = _derive_zvb1_key(password or "", salt, iterations) if has_pwd else b"\x00" * 32
    pq_kek = xwing_ss if has_pq else b"\x00" * 32
    if pq_kek is None or len(pq_kek) != 32:
        raise ValueError("Missing X-Wing shared secret")
    return hashlib.sha3_256(b"zver-zvb2-master:" + pq_kek + pwd_kek + salt).digest()


def _frame_aad(header_bytes: bytes, frame_type: int, frame_seq: int) -> bytes:
    return header_bytes + struct.pack(">bI", frame_type, frame_seq)


def _write_frame(f, header_bytes: bytes, frame_type: int, frame_seq: int, key: bytes, plain: bytes) -> None:
    iv = secrets.token_bytes(12)
    aad = _frame_aad(header_bytes, frame_type, frame_seq)
    enc = aes256_gcm_encrypt(key, iv, plain, aad)
    f.write(struct.pack(">b", frame_type))
    f.write(iv)
    f.write(struct.pack(">I", len(enc)))
    f.write(enc)


def _read_frame(f, header_bytes: bytes, expected_seq: int, key: bytes) -> Tuple[int, bytes]:
    raw_ft = f.read(1)
    if len(raw_ft) != 1:
        raise EOFError("Unexpected EOF reading frame type")
    (frame_type,) = struct.unpack(">b", raw_ft)
    iv = f.read(12)
    if len(iv) != 12:
        raise EOFError("Unexpected EOF reading frame IV")
    raw_len = f.read(4)
    if len(raw_len) != 4:
        raise EOFError("Unexpected EOF reading frame length")
    (cipher_len,) = struct.unpack(">I", raw_len)
    if cipher_len < 16 or cipher_len > CHUNK_SIZE + 65536:
        raise ValueError(f"Invalid frame size: {cipher_len}")
    enc = f.read(cipher_len)
    if len(enc) != cipher_len:
        raise EOFError("Unexpected EOF reading ciphertext")
    plain = aes256_gcm_decrypt(key, iv, enc, _frame_aad(header_bytes, frame_type, expected_seq))
    return frame_type, plain


def inspect_zvb_file(path: str) -> Dict[str, object]:
    with open(path, "rb") as f:
        prefix = f.read(6)
        if len(prefix) < 6:
            raise ValueError("Archive too short")
        magic = prefix[:4]
        if magic == MAGIC_ZVB1:
            f.seek(0)
            hdr = f.read(25)
            _, ver, iters, salt = struct.unpack(">4sbI16s", hdr)
            return {
                "format": "ZVB1",
                "version": ver,
                "iterations": iters,
                "salt_hex": salt.hex(),
                "post_quantum": False,
                "size_bytes": os.path.getsize(path),
            }
        if magic == MAGIC_ZVB2:
            f.seek(0)
            fixed = f.read(28)
            _, ver, flags, iters, salt, ct_len = struct.unpack(">4sbbI16sH", fixed)
            ct = f.read(ct_len)
            key_fp = f.read(8)
            return {
                "format": "ZVB2",
                "version": ver,
                "flags": flags,
                "has_password": bool(flags & ZVB2_FLAG_PASSWORD),
                "post_quantum": bool(flags & ZVB2_FLAG_XWING_PQ),
                "iterations": iters,
                "xwing_ct_bytes": len(ct),
                "recipient_fp": key_fp.hex() if (flags & ZVB2_FLAG_XWING_PQ) else None,
                "size_bytes": os.path.getsize(path),
            }
        raise ValueError(f"Unknown magic: {magic!r}")


def pack_zvb2_from_directory(
    src_dir: str,
    out_path: str,
    password: Optional[str] = None,
    recipient_pk: Optional[bytes] = None,
    iterations: int = 300_000,
    profile_name: str = "MAIN",
) -> Dict[str, int]:
    flags = 0
    if password:
        flags |= ZVB2_FLAG_PASSWORD
    if recipient_pk is not None:
        flags |= ZVB2_FLAG_XWING_PQ
    if flags == 0:
        raise ValueError("Provide --password and/or --pk for ZVB2 encryption")

    salt = secrets.token_bytes(16)
    if recipient_pk is not None:
        xwing_ss, xwing_ct = xwing_encaps(recipient_pk)
        key_fp = hashlib.sha3_256(b"zver-xwing-pk:" + recipient_pk).digest()[:8]
    else:
        xwing_ss, xwing_ct, key_fp = None, b"", b"\x00" * 8

    master_key = _derive_zvb2_master_key(password, xwing_ss, salt, iterations, flags)
    header_bytes = (
        struct.pack(">4sbbI16sH", MAGIC_ZVB2, 2, flags, iterations, salt, len(xwing_ct))
        + xwing_ct
        + key_fp
    )

    entries = sorted(
        fn for fn in os.listdir(src_dir)
        if os.path.isfile(os.path.join(src_dir, fn)) and not fn.startswith(".")
    )
    frame_seq = 0
    total_plain = 0
    with open(out_path, "wb") as f:
        f.write(header_bytes)
        manifest = json.dumps(
            {
                "schema": "zver-backup-v2",
                "kem": "X-Wing(ML-KEM-768+X25519)" if (flags & ZVB2_FLAG_XWING_PQ) else "PBKDF2-SHA256",
                "profile": profile_name,
                "file_count": len(entries),
                "index_json": "{}",
            },
            ensure_ascii=False,
        ).encode("utf-8")
        _write_frame(f, header_bytes, FRAME_MANIFEST, frame_seq, master_key, manifest)
        frame_seq += 1

        for fn in entries:
            full_path = os.path.join(src_dir, fn)
            data = open(full_path, "rb").read()
            is_video = fn.lower().endswith((".mp4", ".mov", ".mkv")) or fn.startswith("VID_")
            entry_hdr = json.dumps(
                {
                    "name": fn,
                    "last_modified_ms": int(os.path.getmtime(full_path) * 1000),
                    "is_video": is_video,
                    "plain_size": len(data),
                },
                ensure_ascii=False,
            ).encode("utf-8")
            _write_frame(f, header_bytes, FRAME_ENTRY_HEADER, frame_seq, master_key, entry_hdr)
            frame_seq += 1
            if not data:
                _write_frame(f, header_bytes, FRAME_ENTRY_CHUNK, frame_seq, master_key, b"")
                frame_seq += 1
            else:
                for off in range(0, len(data), CHUNK_SIZE):
                    chunk = data[off : off + CHUNK_SIZE]
                    _write_frame(f, header_bytes, FRAME_ENTRY_CHUNK, frame_seq, master_key, chunk)
                    frame_seq += 1
                    total_plain += len(chunk)

        _write_frame(f, header_bytes, FRAME_EOF, frame_seq, master_key, b"ZVB2_EOF")

    return {"files": len(entries), "plain_bytes": total_plain, "archive_bytes": os.path.getsize(out_path)}


def unpack_zvb_to_directory(
    archive_path: str,
    out_dir: str,
    password: Optional[str] = None,
    xwing_sk_seed: Optional[bytes] = None,
) -> Dict[str, object]:
    os.makedirs(out_dir, exist_ok=True)
    with open(archive_path, "rb") as f:
        magic = f.read(4)
        f.seek(0)
        if magic == MAGIC_ZVB1:
            header_bytes = f.read(25)
            _, ver, iters, salt = struct.unpack(">4sbI16s", header_bytes)
            if ver != 1:
                raise ValueError(f"Unsupported ZVB1 version {ver}")
            if not password:
                raise ValueError("Password required for ZVB1 archive")
            key = _derive_zvb1_key(password, salt, iters)
        elif magic == MAGIC_ZVB2:
            fixed = f.read(28)
            _, ver, flags, iters, salt, ct_len = struct.unpack(">4sbbI16sH", fixed)
            if ver != 2:
                raise ValueError(f"Unsupported ZVB2 version {ver}")
            ct = f.read(ct_len)
            key_fp = f.read(8)
            header_bytes = fixed + ct + key_fp
            if (flags & ZVB2_FLAG_PASSWORD) and not password:
                raise ValueError("Master password required for this ZVB2 archive")
            xwing_ss = None
            if flags & ZVB2_FLAG_XWING_PQ:
                if xwing_sk_seed is None:
                    raise ValueError("X-Wing secret key required for this post-quantum ZVB2 archive")
                xwing_ss = xwing_decaps(ct, xwing_sk_seed)
            key = _derive_zvb2_master_key(password, xwing_ss, salt, iters, flags)
        else:
            raise ValueError(f"Not a ZVB1/ZVB2 archive: {magic!r}")

        seq = 0
        ft, manifest_raw = _read_frame(f, header_bytes, seq, key)
        seq += 1
        if ft != FRAME_MANIFEST:
            raise ValueError("Missing manifest frame")
        manifest = json.loads(manifest_raw.decode("utf-8"))

        extracted: List[str] = []
        current_name: Optional[str] = None
        current_chunks: List[bytes] = []

        def flush_current() -> None:
            nonlocal current_name, current_chunks
            if current_name is None:
                return
            safe_name = os.path.basename(current_name)
            dest = os.path.join(out_dir, safe_name)
            with open(dest, "wb") as out_f:
                for ch in current_chunks:
                    out_f.write(ch)
            extracted.append(safe_name)
            current_name = None
            current_chunks = []

        while True:
            ft, payload = _read_frame(f, header_bytes, seq, key)
            seq += 1
            if ft == FRAME_ENTRY_HEADER:
                flush_current()
                meta = json.loads(payload.decode("utf-8"))
                current_name = meta["name"]
            elif ft == FRAME_ENTRY_CHUNK:
                if current_name is None:
                    raise ValueError("Chunk received before entry header")
                current_chunks.append(payload)
            elif ft == FRAME_EOF:
                flush_current()
                break
            else:
                raise ValueError(f"Unknown frame type: {ft}")

        return {"manifest": manifest, "files": extracted}


# ---------------------------------------------------------------------------
# Verification Self-Test (RFC 7748 KAT + AES-GCM + ML-KEM-768 + X-Wing + ZVB2)
# ---------------------------------------------------------------------------

def run_self_test() -> None:
    # 1. RFC 7748 Section 6.1 exact keygen + DH shared secret vectors
    alice_sk = bytes.fromhex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
    alice_pk = bytes.fromhex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
    bob_sk = bytes.fromhex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
    bob_pk = bytes.fromhex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
    exp_shared = bytes.fromhex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
    assert x25519(alice_sk, X25519_BASEPOINT) == alice_pk, "RFC 7748 Alice pk mismatch"
    assert x25519(bob_sk, X25519_BASEPOINT) == bob_pk, "RFC 7748 Bob pk mismatch"
    assert x25519(alice_sk, bob_pk) == exp_shared, "RFC 7748 Alice DH mismatch"
    assert x25519(bob_sk, alice_pk) == exp_shared, "RFC 7748 Bob DH mismatch"

    # 2. Pure-Python AES-256-GCM known vector / roundtrip
    gcm_k = bytes(range(32))
    gcm_iv = bytes(range(12))
    ct_tag = aes256_gcm_encrypt(gcm_k, gcm_iv, b"Redmi13C-Chromebook-ZVB2", b"AAD-ZVB2")
    assert aes256_gcm_decrypt(gcm_k, gcm_iv, ct_tag, b"AAD-ZVB2") == b"Redmi13C-Chromebook-ZVB2"

    # 3. Deterministic ML-KEM-768 + X-Wing encaps/decaps + implicit rejection
    sk_seed = hashlib.sha3_256(b"chromebook-xwing-kat-seed").digest()
    pk, sk = xwing_keygen(sk_seed)
    assert len(pk) == XWING_PK_BYTES and len(sk) == 32
    eseed = hashlib.shake_256(b"chromebook-xwing-encaps").digest(64)
    ss_enc, ct = xwing_encaps(pk, eseed)
    assert len(ct) == XWING_CT_BYTES
    ss_dec = xwing_decaps(ct, sk)
    assert ss_enc == ss_dec, "X-Wing KEM shared secret mismatch"

    # Tampered ML-KEM ciphertext must silently yield implicit rejection (different secret)
    bad_ct = bytearray(ct)
    bad_ct[0] ^= 0xFF
    assert xwing_decaps(bytes(bad_ct), sk) != ss_enc, "ML-KEM implicit rejection failed"

    # 4. ZVB2 pack & unpack roundtrip
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "src")
        out = os.path.join(tmp, "out")
        os.makedirs(src)
        with open(os.path.join(src, "sample_evidence.bin"), "wb") as f:
            f.write(b"ZVER-PQ-PAYLOAD-" * 64)
        zvb_path = os.path.join(tmp, "test.zvb")
        pack_zvb2_from_directory(src, zvb_path, password="sanya_megapupsik", recipient_pk=pk, iterations=1000)
        info = inspect_zvb_file(zvb_path)
        assert info["format"] == "ZVB2" and info["post_quantum"] is True
        res = unpack_zvb_to_directory(zvb_path, out, password="sanya_megapupsik", xwing_sk_seed=sk)
        assert res["files"] == ["sample_evidence.bin"]
        assert open(os.path.join(out, "sample_evidence.bin"), "rb").read() == b"ZVER-PQ-PAYLOAD-" * 64

    print("SELF-TEST OK: RFC7748 X25519 + ML-KEM-768 + X-Wing + ZVB2 passed!")


def main() -> int:
    parser = argparse.ArgumentParser(description="Zver Camera ZVB2 Post-Quantum Chromebook CLI")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("self-test", help="Run built-in KAT & ZVB2 crypto self-test")

    p_kg = sub.add_parser("keygen", help="Generate X-Wing (ML-KEM-768 + X25519) keypair")
    p_kg.add_argument("-o", "--out", help="Save JSON keypair file", default="")

    p_insp = sub.add_parser("inspect", help="Inspect .zvb header (ZVB1/ZVB2)")
    p_insp.add_argument("archive")

    p_pack = sub.add_parser("pack", help="Pack directory into ZVB2 archive")
    p_pack.add_argument("src_dir")
    p_pack.add_argument("-o", "--out", required=True)
    p_pack.add_argument("--pk", help="Recipient ZVER-XWING-PK1:... public key", default=None)
    p_pack.add_argument("--password", help="Master password", default=None)
    p_pack.add_argument("--iterations", type=int, default=300_000)

    p_unp = sub.add_parser("unpack", help="Decrypt ZVB1/ZVB2 archive into directory")
    p_unp.add_argument("archive")
    p_unp.add_argument("-o", "--out", required=True)
    p_unp.add_argument("--sk", help="ZVER-XWING-SK1:... secret key string", default=None)
    p_unp.add_argument("--sk-json", help="JSON keypair file from keygen", default=None)
    p_unp.add_argument("--password", help="Master password", default=None)

    args = parser.parse_args()
    if args.cmd == "self-test":
        run_self_test()
        return 0
    if args.cmd == "keygen":
        pk, sk = xwing_keygen()
        payload = {
            "kem": "X-Wing (NIST FIPS 203 ML-KEM-768 + RFC 7748 X25519)",
            "fingerprint": xwing_fingerprint_hex(pk),
            "public_key": encode_xwing_pk(pk),
            "secret_key": encode_xwing_sk(sk),
        }
        if args.out:
            with open(args.out, "w", encoding="utf-8") as f:
                json.dump(payload, f, indent=2)
            print(f"Saved keypair to {args.out} (fp={payload['fingerprint']})")
            print(f"Public key (copy into Zver Camera):\n{payload['public_key']}")
        else:
            print(json.dumps(payload, indent=2))
        return 0
    if args.cmd == "inspect":
        print(json.dumps(inspect_zvb_file(args.archive), indent=2, ensure_ascii=False))
        return 0
    if args.cmd == "pack":
        pk_bytes = decode_xwing_pk(args.pk) if args.pk else None
        pwd = args.password if args.password is not None else getpass.getpass("Master password (empty for PQ-only): ")
        res = pack_zvb2_from_directory(args.src_dir, args.out, password=pwd or None, recipient_pk=pk_bytes, iterations=args.iterations)
        print(json.dumps(res, indent=2))
        return 0
    if args.cmd == "unpack":
        sk_bytes = None
        if args.sk:
            sk_bytes = decode_xwing_sk(args.sk)
        elif args.sk_json:
            sk_bytes = decode_xwing_sk(json.load(open(args.sk_json, "r", encoding="utf-8"))["secret_key"])
        info = inspect_zvb_file(args.archive)
        pwd = args.password
        if pwd is None and (info.get("format") == "ZVB1" or info.get("has_password")):
            pwd = getpass.getpass("Master password: ")
        res = unpack_zvb_to_directory(args.archive, args.out, password=pwd, xwing_sk_seed=sk_bytes)
        print(json.dumps(res, indent=2, ensure_ascii=False))
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
