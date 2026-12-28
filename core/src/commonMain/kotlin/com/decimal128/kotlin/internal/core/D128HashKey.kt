// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.strip_s128sc_128
import com.decimal128.kotlin.internal.primitive.verify

// hashKey, a non-computational operation: the canonical hash key of a value
// (WrapperLayer.md Section 4.2). Two values have equal keys exactly when they
// compare equal under IEEE ==, or are both NaN. A hash is built over the key,
// never over the stored words.

// Tags of a HashKey: the kind and the sign in one field. A finite tag is the
// sign bit, so it is HASHKEY_POS or HASHKEY_NEG; an infinity's tag is
// HASHKEY_POS_INF plus the sign bit.
internal const val HASHKEY_POS = 0     // a positive finite value, or any zero
internal const val HASHKEY_NEG = 1     // a negative non-zero finite value
internal const val HASHKEY_POS_INF = 2 // +inf
internal const val HASHKEY_NEG_INF = 3 // -inf
internal const val HASHKEY_NAN = 4     // a NaN, quiet or signaling, of either sign

// 5^-1 mod 2^64: n * INV5_64 mod 2^64 maps the multiples of 5 below 2^64 onto
// [0, MAX_QUOT5_64] and nothing else there.
private const val INV5_64: ULong = 0xCCCC_CCCC_CCCC_CCCDuL

// floor((2^64-1)/5).
private const val MAX_QUOT5_64: ULong = 0x3333_3333_3333_3333uL

// floor((2^64-1)/10).
private const val MAX_QUOT10_64: ULong = 0x1999_9999_9999_9999uL

// The canonical hash key of a value.
//
// A non-zero finite value has its coefficient with all trailing zeros removed and
// its exponent raised by their count, so every member of a cohort gives one key.
// A zero gives the key of +0E+0, an infinity its sign alone and a NaN its kind
// alone. The exponent is not capped by the format's range: the key is not an
// encoding. The kind and the sign share the one `tag` field, so the key has four
// fields.
//
// Cross-platform shape (CrossPlatformArchitecture.md Section 5): Swift, C, Go and
// Rust return this struct by value; Kotlin value-returns it under escape analysis.
internal value class HashKey(
    val coeffDw0: Long, // coefficient bits 63..0; zero for zero, infinities and NaN
    val coeffDw1: Long, // coefficient bits 112..64; zero for zero, infinities and NaN
    val exp: Int,       // exponent of the stripped coefficient; zero for zero, infinities and NaN
    val tag: Int,       // one of HASHKEY_POS .. HASHKEY_NAN
)

// Returns the canonical hash key of `x`: equal keys exactly when
// `d128_isEqual(x, y)`, or both are NaN.
//
// Most coefficients end in a non-zero digit and are their own key, which one
// modular-inverse divisibility test settles. A one-word coefficient `c` is a
// multiple of 10 iff rotr(c * 5^-1 mod 2^64, 1) <= floor((2^64-1)/10): the rotate
// moves bit 0 to bit 63, so an odd `c` fails the compare. A two-word coefficient
// hi*2^64 + lo is = lo + hi + carry (mod 5), since 2^64 = 1 (mod 5) and a carry
// out of lo + hi is 2^64 again; it is a multiple of 10 iff lo is even and that
// sum is a multiple of 5. A multiple of 10 is stripped by
// `u64StripAllTrailingZeroDigits` (one word) or `strip_s128sc_128` (two words).
internal fun d128_hashKey(x: Decimal128): HashKey {
    if (!d128_isFinite(x)) {
        if (d128_isNaN(x)) {
            return HashKey(0L, 0L, 0, HASHKEY_NAN)
        }
        return HashKey(0L, 0L, 0, HASHKEY_POS_INF + d128_signBit(x))
    }
    val cDw0 = x.ubdLo64
    val cDw1 = d128_hi49(x)
    if ((cDw0 or cDw1) == 0L) {
        return HashKey(0L, 0L, 0, HASHKEY_POS)
    }
    val tag = d128_signBit(x)
    val exp = d128_qExp(x)
    if (cDw1 == 0L) {
        val q = cDw0.toULong() * INV5_64
        if (((q shr 1) or (q shl 63)) > MAX_QUOT10_64) {
            return HashKey(cDw0, 0L, exp, tag)
        }
        return u64StripAllTrailingZeroDigits(cDw0, exp, tag)
    }
    // Both tests are folded into one bit so the common exit takes no branch on
    // the parity of the coefficient.
    val sum = cDw0.toULong() + cDw1.toULong()
    val carry = if (sum < cDw0.toULong()) 1uL else 0uL
    val notMul5 = if (((sum + carry) * INV5_64) > MAX_QUOT5_64) 1L else 0L
    if ((notMul5 or (cDw0 and 1L)) != 0L) {
        return HashKey(cDw0, cDw1, exp, tag)
    }
    val ss = strip_s128sc_128(cDw0, cDw1, 33)
    return HashKey(ss.strippedDw0, ss.strippedDw1, exp + ss.stripCount, tag)
}

// The key of a one-word coefficient `c0`, a non-zero multiple of 10: every
// trailing zero digit removed and `exp` raised by the count. The first division
// by 10 is unsigned (`c0` may be 2^63 or more); its quotient is below 2^61, so
// at most 18 zeros remain, and exact tests at 10^16, 10^8, 10^4, 10^2 and 10,
// each taken when it divides, remove any such count. Every divisor is a
// constant, so each test is a multiplication.
//
// In Kotlin: the key is built here, since a function returns one value.
internal fun u64StripAllTrailingZeroDigits(c0: Long, exp: Int, tag: Int): HashKey {
    verify("") { (c0 != 0L) && ((c0.toULong() % 10uL) == 0uL) }
    var c = (c0.toULong() / 10uL).toLong()
    var count = 1
    if ((c % 10_000_000_000_000_000L) == 0L) {
        c = c / 10_000_000_000_000_000L
        count += 16
    }
    if ((c % 100_000_000L) == 0L) {
        c = c / 100_000_000L
        count += 8
    }
    if ((c % 10_000L) == 0L) {
        c = c / 10_000L
        count += 4
    }
    if ((c % 100L) == 0L) {
        c = c / 100L
        count += 2
    }
    if ((c % 10L) == 0L) {
        c = c / 10L
        count += 1
    }
    return HashKey(c, 0L, exp + count, tag)
}

// Returns a 64-bit hash of `x` consistent with IEEE equality: equal hashes when
// `d128_isEqual(x, y)`, and one hash for every NaN. It is a fixed function of
// the value: the four fields of `d128_hashKey(x)` mixed by the murmur3 64-bit
// finalizer, the same function as decimal128-c's `d128_hash64`.
internal fun d128_hash64(x: Decimal128): Long {
    val k = d128_hashKey(x)
    val expTag = (k.exp.toLong() shl 32) or (k.tag.toLong() and 0xFFFF_FFFFL)
    var h = fmix64(k.coeffDw0)
    h = fmix64(h xor k.coeffDw1)
    return fmix64(h xor expTag)
}

// The murmur3 64-bit finalizer: every input bit affects every output bit.
private fun fmix64(h0: Long): Long {
    var h = h0
    h = h xor (h ushr 33)
    h *= 0xFF51_AFD7_ED55_8CCDuL.toLong()
    h = h xor (h ushr 33)
    h *= 0xC4CE_B9FE_1A85_EC53uL.toLong()
    h = h xor (h ushr 33)
    return h
}
