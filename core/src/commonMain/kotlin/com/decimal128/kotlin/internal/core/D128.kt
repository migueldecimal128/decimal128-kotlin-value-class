// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.bitLen_int_128
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.digitLen_int_128_withBitLen
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128_pow10
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.isLt_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128

/*
This file holds the D128 value type, its field accessors, the classification
predicates, and the finite and non-finite factories.

Layout (UBD.md Section 3.2), two 64-bit limbs:
  ubdHi64 bits 63..50: qExp (14-bit two's complement, unbiased)
  ubdHi64 bit  49:     sign
  ubdHi64 bits 48..0:  coeffHi49 (coefficient bits 112..64)
  ubdLo64 bits 63..0:  coefficient bits 63..0
Finite values have qExp in -6176..6111 and coefficient < 10^34.

Non-finite values are coded in qExp values above the finite range:
  INF:  qExp == 7168         ushr_64_64(ubdHi64, 59) == 14
  QNAN: qExp in 7680..7683   ushr_64_64(ubdHi64, 58) == 30
  SNAN: qExp in 7936..7939   ushr_64_64(ubdHi64, 58) == 31
  any non-finite:            ushr_64_64(ubdHi64, 60) == 7
ubdHi64 bit 58 is the signaling bit. The sign of INF and NAN is the
ordinary sign bit (bit 49).

Every non-finite value has NON_FINITE_BIAS (0x1_F000_0000_0000, i.e.
0x1F << 44) added to coeffHi49, so its coefficient is >= 0x1F << 108
(about 1.006e34), which is > 10^34 (coeffHi49 of 10^34 is
0x1_ED09_BEAD_87C0). Two consequences:
  - If a fast-path sum of two coefficients fits in 112 bits, both
    operands are finite.
  - No non-finite value has a zero coefficient, so coeff == 0 implies
    zero.

INF has no payload; its coefficient is exactly 0x1F << 108
(ubdHi64 = 0x7001_F000_0000_0000 for +INF, 0x7003_F000_0000_0000 for -INF).

NAN payloads of up to 33 digits (< 10^33, so 110 bits; see d128_nan_64x64)
are split three ways:
  payload bits 63..0:    ubdLo64
  payload bits 107..64:  added to NON_FINITE_BIAS in coeffHi49
  payload bits 109..108: qExp bits 1..0 (ubdHi64 bits 51..50), the payloadQBits
so a NAN's qExp is 7680 (QNAN) or 7936 (SNAN) plus its payloadQBits.

In Kotlin: the value type is the public `com.decimal128.kotlin.Decimal128` (two
Longs, ubdLo64 and ubdHi64), and the engine `d128_*` functions below operate on it.
Swift's value-type struct is a heap class here (CrossPlatformArchitecture.md
Section 10), immutable and value-returned. Its raw constructors are `internal`:
this engine reaches them, consumers do not.
*/

// ----- Field accessors -----

internal fun d128_hi49(x: Decimal128): Long {
    return x.ubdHi64 and ((1L shl 49) - 1)
}

internal fun d128_signBit(x: Decimal128): Int {
    return (ushr_64_64(x.ubdHi64, 49)).toInt() and 1
}

internal fun d128_signFlag(x: Decimal128): Boolean {
    return d128_signBit(x) != 0
}

internal fun d128_signMask(x: Decimal128): Int {
    return ((x.ubdHi64 shl 14) shr 63).toInt()
}

// The encoded exponent (quantum) of a finite x.
internal fun d128_qExp(x: Decimal128): Int {
    return (x.ubdHi64 shr 50).toInt()
}

internal fun d128_qExpAndSignBit(x: Decimal128): Long {
    return ushr_64_64(x.ubdHi64, 49)
}

// The coefficient as a U128.
internal fun d128_u128(x: Decimal128): U128 {
    // The coefficient: ubdLo64 plus the masked coeffHi49 (UBD.md §3.5).
    return fromLoHi_128_64x64(x.ubdLo64, d128_hi49(x))
}

// ----- Lengths and scientific exponent -----

internal fun d128_bitLen(x: Decimal128): Int {
    return bitLen_int_128(x.ubdLo64, d128_hi49(x))
}

internal fun d128_digitLen(x: Decimal128): Int {
    return digitLen_int_128(x.ubdLo64, d128_hi49(x))
}

internal fun d128_sciExp(x: Decimal128): Int {
    val digitLen = d128_digitLen(x)
    return d128_qExp(x) + digitLen + (-digitLen shr 63)
}

// ----- Predicates -----

internal fun d128_isSignMinus(x: Decimal128): Boolean {
    return d128_signFlag(x)
}

// Whether `x` is infinite or NaN.
internal fun d128_isNotFinite(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 60) == 7L
}

internal fun d128_isFinite(x: Decimal128): Boolean {
    val hi64 = x.ubdHi64
    val top4 = ushr_64_64(hi64, 60)
    return top4 != 7L
}

// Whether `x` is zero: a finite value whose coefficient is zero.
internal fun d128_isZero(x: Decimal128): Boolean {
    return ((x.ubdHi64 shl 15) or x.ubdLo64) == 0L
}

internal fun d128_isNotZero(x: Decimal128): Boolean {
    return ((x.ubdHi64 shl 15) or x.ubdLo64) != 0L
}

internal fun d128_isFiniteNonzero(x: Decimal128): Boolean {
    return d128_isFinite(x) && !d128_isZero(x)
}

internal fun d128_isInfinite(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 59) == 14L
}

internal fun d128_isNaN(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 59) == 15L
}

internal fun d128_isNotNaN(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 59) != 15L
}

internal fun d128_isQuietNaN(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 58) == 30L
}

internal fun d128_isSignaling(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 58) == 31L
}

internal fun d128_isNotSignaling(x: Decimal128): Boolean {
    return ushr_64_64(x.ubdHi64, 58) != 31L
}

internal fun d128_isSubnormal(x: Decimal128): Boolean {
    return d128_isFiniteNonzero(x) && d128_sciExp(x) < -6143
}

internal fun d128_isNormal(x: Decimal128): Boolean {
    return d128_isFiniteNonzero(x) && d128_sciExp(x) >= -6143
}

// Whether x is a canonical encoding (IEEE 754-2019 Section 3.5.2).
internal fun d128_isCanonical(x: Decimal128): Boolean {
    return true
}

internal fun d128_bothFinite(x: Decimal128, y: Decimal128): Boolean {
    return d128_isFinite(x) && d128_isFinite(y)
}

// IEEE 754-2019 §5.7.2 class codes returned by d128_ieeeClass. These are the
// canonical package-boundary values (matching Intel bid128_class 0-9).
internal const val CLASS_SIGNALING_NAN = 0
internal const val CLASS_QUIET_NAN = 1
internal const val CLASS_NEGATIVE_INFINITY = 2
internal const val CLASS_NEGATIVE_NORMAL = 3
internal const val CLASS_NEGATIVE_SUBNORMAL = 4
internal const val CLASS_NEGATIVE_ZERO = 5
internal const val CLASS_POSITIVE_ZERO = 6
internal const val CLASS_POSITIVE_SUBNORMAL = 7
internal const val CLASS_POSITIVE_NORMAL = 8
internal const val CLASS_POSITIVE_INFINITY = 9

internal fun d128_ieeeClass(x: Decimal128): Int {
    if (d128_isSignaling(x)) {
        return CLASS_SIGNALING_NAN
    }
    if (d128_isQuietNaN(x)) {
        return CLASS_QUIET_NAN
    }
    if (d128_isInfinite(x)) {
        return if (d128_isSignMinus(x)) CLASS_NEGATIVE_INFINITY else CLASS_POSITIVE_INFINITY
    }
    if (d128_isZero(x)) {
        return if (d128_isSignMinus(x)) CLASS_NEGATIVE_ZERO else CLASS_POSITIVE_ZERO
    }
    if (d128_isSubnormal(x)) {
        return if (d128_isSignMinus(x)) CLASS_NEGATIVE_SUBNORMAL else CLASS_POSITIVE_SUBNORMAL
    }
    return if (d128_isSignMinus(x)) CLASS_NEGATIVE_NORMAL else CLASS_POSITIVE_NORMAL
}

// ----- Non-finite factories -----

private const val D128_NON_FINITE_BIAS: Long = 0x1_F000_0000_0000L
private const val D128_INF_HI64: Long = 14L shl 59
private const val D128_NAN_HI64: Long = 15L shl 59

internal fun d128_infinity(sign: Boolean): Decimal128 {
    val signBit = (if (sign) 1L else 0L) shl 49
    return Decimal128(0, D128_INF_HI64 or signBit or D128_NON_FINITE_BIAS)
}

internal fun d128_nan_64x64(sign: Boolean, signaling: Boolean, payloadDw0: Long, payloadDw1: Long): Decimal128 {
    val payload110Lo: Long
    val payload110Hi: Long
    if (cmp_int_128x128_pow10(payloadDw0, payloadDw1, 33) >= 0) {
        payload110Lo = 0L
        payload110Hi = 0L
    } else {
        payload110Lo = payloadDw0
        payload110Hi = payloadDw1
    }
    val payloadLo64 = payload110Lo
    val payloadHi46 = payload110Hi
    val payloadHi2 = ushr_64_64(payloadHi46, 44)
    val payloadMid44 = payloadHi46 and ((1L shl 44) - 1)
    val payloadMid44Biased = D128_NON_FINITE_BIAS + payloadMid44
    verify("") { payloadMid44Biased < (1L shl 49) }
    val signBit = (if (sign) 1L else 0L) shl 49
    val payloadQBits = payloadHi2 shl 50
    val snanBit = (if (signaling) 1L else 0L) shl 58
    val ubdHi = D128_NAN_HI64 or snanBit or payloadQBits or signBit or payloadMid44Biased
    return Decimal128(payloadLo64, ubdHi)
}

internal val D128_QNAN0: Decimal128 = d128_nan_64x64(false, false, 0, 0)
internal val D128_SNAN0: Decimal128 = d128_nan_64x64(false, true, 0, 0)
internal val D128_POS_INFINITY: Decimal128 = d128_infinity(false)
internal val D128_NEG_INFINITY: Decimal128 = d128_infinity(true)

internal fun d128_nanPayload(x: Decimal128): U128 {
    if (!d128_isNaN(x)) {
        return U128(0, 0)
    }
    val ubdHi = x.ubdHi64
    val payloadMid44Biased = ubdHi and ((1L shl 49) - 1)
    verify("") { payloadMid44Biased >= D128_NON_FINITE_BIAS }
    val payloadMid44 = payloadMid44Biased - D128_NON_FINITE_BIAS
    val payloadHi2 = ushr_64_64(ubdHi, 50) and 0x03
    val payloadHi46 = (payloadHi2 shl 44) or payloadMid44
    return fromLoHi_128_64x64(x.ubdLo64, payloadHi46)
}

internal fun d128_quieted(x: Decimal128): Decimal128 {
    verify("") { d128_isNaN(x) }
    return Decimal128(x.ubdLo64, x.ubdHi64 and (1L shl 58).inv())
}

// ----- Finite factories -----

// Flyweight pools for the highest-frequency values. A JVM Decimal128 is a heap
// object (unlike the value-type native ports), so the hot factory paths intern
// their common results here instead of allocating. Entries are built with the
// raw constructors — NOT via d128_zero/d128_fromInt64 — so pool construction
// does not recurse back through the cache-checking factories.

// Positive zeros at qExp 0, -1, … -15 (0, 0.0, 0.00, …). Size is a power of two
// so the qExp→index map is a mask, which the JIT uses to elide the bounds check.
private const val ZEROS_CACHE_SIZE = 16
private const val ZEROS_CACHE_MASK = ZEROS_CACHE_SIZE - 1
private val ZEROS_CACHE: Array<Decimal128> = buildZerosCache()

private fun buildZerosCache(): Array<Decimal128> {
    val cache = arrayOfNulls<Decimal128>(ZEROS_CACHE_SIZE)
    var i = 0
    while (i < ZEROS_CACHE_SIZE) {
        cache[i] = Decimal128(false, -i, U128(0, 0))
        i += 1
    }
    @Suppress("UNCHECKED_CAST")
    return cache as Array<Decimal128>
}

// Small non-negative integers 0..12 at qExp 0 (12 picks up the months in a year;
// size is unmeasured — revisit with real-world instrumentation). Index 0 aliases
// the canonical zero.
private val SMALL_POS_INT_CACHE: Array<Decimal128> = buildSmallPosIntCache()

private fun buildSmallPosIntCache(): Array<Decimal128> {
    val cache = arrayOfNulls<Decimal128>(13)
    cache[0] = ZEROS_CACHE[0]
    var i = 1
    while (i < 13) {
        cache[i] = Decimal128(i.toLong(), 0L)
        i += 1
    }
    @Suppress("UNCHECKED_CAST")
    return cache as Array<Decimal128>
}

// Canonical positive zero at qExp 0 — the engine's shared instance, aliased
// publicly as Decimal128.ZERO. Prefer this over inline d128_zero(false, 0).
internal val D128_ZERO: Decimal128 = ZEROS_CACHE[0]

internal fun d128_zero(sign: Boolean, qExp: Int): Decimal128 {
    // Common case: positive zero with qExp in -15..0 → shared instance, no alloc.
    if (!sign && qExp <= 0 && qExp > -ZEROS_CACHE_SIZE) {
        return ZEROS_CACHE[(-qExp) and ZEROS_CACHE_MASK]
    }
    val qClamped = minOf(maxOf(qExp, -6176), 6111)
    return Decimal128(sign, qClamped, U128(0, 0))
}

internal fun decimalFNZ_128(sign: Boolean, qExp: Int, coeff: U128): Decimal128 {
    verify("") { qExp >= -6176 && qExp <= 6111 }
    verify("") { !isZero_bool_128(coeff.dw0, coeff.dw1) }
    return Decimal128(sign, qExp, coeff)
}

// Limb-native FNZ: pack the Decimal128 straight from the coefficient dwords, without
// building a U128.
internal fun decimalFNZ_64x64(sign: Boolean, qExp: Int, dw0: Long, dw1: Long): Decimal128 {
    // Lets callers avoid constructing a U128 on the heap.
    verify("") { qExp >= -6176 && qExp <= 6111 }
    verify("") { !isZero_bool_128(dw0, dw1) }
    verify("") { isLt_pow10_34_bool_128(dw0, dw1) }
    val qExpAndSignBit = (qExp.toLong() shl 50) or ((if (sign) 1L else 0L) shl 49)
    return Decimal128(dw0, qExpAndSignBit or dw1)
}

internal fun d128_bitwiseEQ(x: Decimal128, y: Decimal128): Boolean {
    return (x.ubdLo64 == y.ubdLo64) && (x.ubdHi64 == y.ubdHi64)
}

internal fun d128_fromInt64(n: Long): Decimal128 {
    if (n >= 0L && n < SMALL_POS_INT_CACHE.size.toLong()) {
        return SMALL_POS_INT_CACHE[n.toInt()]
    }
    val mask = n shr 63
    val abs = (n xor mask) - mask
    val signBit = mask and (1L shl 49)
    return Decimal128(abs, signBit)
}

internal fun d128_fromUInt64(u: Long): Decimal128 {
    if (u >= 0L && u < SMALL_POS_INT_CACHE.size.toLong()) {
        return SMALL_POS_INT_CACHE[u.toInt()]
    }
    return Decimal128(u, 0)
}
