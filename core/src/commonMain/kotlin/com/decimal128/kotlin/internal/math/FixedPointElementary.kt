// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.bitLen_u64
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.pow10w
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT

// Ported from decimal128-c-libbid 4003c4c: d128bid_exp, d128bid_exp10, d128bid_expm1 and
// expm1Near0 (src/bid128_exp.c); logAny, logNear1, firstDigit, d128bid_log1p, divideByLn2 and
// divideByLn10 (src/bid128_log.c); d128bid_fixed_decimal and d128bid_fixed_round
// (src/bid_fixed.c). A port of decimal128-c's FixedPointElementary.c. Where c-libbid goes on
// to its 512-bit series or its wide path, or nudges a short number, these return null and the
// caller's multiple-precision path decides, except that the log of 1 + x nudges a tiny x as
// d128bid_log1p does (d128bid_nudge, src/bid_wide.c). 2^x is d128bid_exp2 (src/bid128_exp.c,
// 7180e91) without its whole numbers, which the caller takes. 2^x - 1, 10^x - 1 and the logs
// of 1 + x in bases 2 and 10, which c-libbid does not have, are its e^x - 1 on x ln 2 and x ln
// 10 and its ln(1 + x) divided as its log2 and log10 divide ln x.
//
// exp, exp2, exp10, e^x - 1, 2^x - 1, 10^x - 1, ln, log2, log10 and ln(1 + x) in its three
// bases in fixed
// point: e^x as 10^k e^r with e^r from tables and a short series in 192 bits, ln x as k ln 10
// + e ln 2 + ln(1 + v) from tables and a short series in 256 bits. The error is far below a
// unit in the last place, so it decides the rounding of nearly every result.
//
// Each returns the correctly rounded result, with its flags (inexact) in ctxnull, when the
// fixed-point value decides the rounding. It returns null, with no flags, when it does not:
// an exact result (which takes the preferred exponent), one within the error of half way
// between two decimal128 values, or an input outside the range it covers (near the ends of
// the exponent range, or so near 0 or 1 that the result is a short number nudged). The
// caller then computes the result in multiple precision (MultiPrecisionElementary), as
// before.

/** The bases of the logarithms. They are the values D128LogP1ExpM1's LOGP1_BASE_* use. */
internal const val FIXED_POINT_BASE_E: Int = 0
internal const val FIXED_POINT_BASE_2: Int = 2
internal const val FIXED_POINT_BASE_10: Int = 10

/** The high four words of FIXED_INVLN2_511 and FIXED_INVLN10_512 (the C's + 4). */
private val FIXED_INVLN2_HIGH: LongArray = FIXED_INVLN2_511.copyOfRange(4, 8)
private val FIXED_INVLN10_HIGH: LongArray = FIXED_INVLN10_512.copyOfRange(4, 8)

// MARK: - Rounding

/**
 * The result of fixedDecimal: its 34 digits z (zHi:zLo), the power of ten of its first
 * digit, and whether the fraction after z is above a half.
 */
internal value class FixedDecimalResult(val zLo: Long, val zHi: Long, val firstDigit: Int, val aboveHalf: Boolean)

/**
 * m / 2^sh (m has n words, at most 9, sh at least 192) as its 34 digits z * 10^(firstDigit -
 * 33), firstDigit being the power of ten of the first digit, guessed as guess and corrected
 * up to three times, and whether the fraction after z is above a half. null when the
 * fraction is within 2^-window (window at most 256) of 0 or of a half, so that an error below
 * that might change the rounding (the C's fixedDecimal).
 */
internal fun fixedDecimal(m: LongArray, n: Int, sh: Int, guess: Int, window: Int): FixedDecimalResult? {
    var d = guess
    val p = LongArray(14)
    val o = LongArray(7) // 256 fraction bits, then 192 integer bits
    val t = LongArray(4)
    val t33Lo = fixedPowerOfTenLow(33)
    val t33Hi = fixedPowerOfTenHigh(33)
    val t34Lo = fixedPowerOfTenLow(34)
    val t34Hi = fixedPowerOfTenHigh(34)
    var zLo: Long
    var zHi: Long
    var tries = 0
    while (true) {
        if ((tries == 4) || (d > 33) || (d < -42)) {
            return null
        }
        for (i in 0 until 4) {
            t[i] = pow10w(33 - d, i)
        }
        mul_u64Array(p, 1, m, n, t, 4) // and 64 more fraction bits, so that sh + 64 >= 256
        shr_u64Array(o, 7, p, n + 5, sh - 192)
        zLo = o[4]
        zHi = o[5]
        if ((o[6] != 0L) || !isBelow128(zLo, zHi, t34Lo, t34Hi)) {
            d++
        } else if (isBelow128(zLo, zHi, t33Lo, t33Hi)) {
            d--
        } else {
            break
        }
        tries++
    }
    // The fraction is within the window of 0, a half or 1 when its bits after the first, up
    // to the window, are all equal.
    val f = longArrayOf(
        o[0] shl 1, (o[1] shl 1) or (o[0] ushr 63), (o[2] shl 1) or (o[1] ushr 63), (o[3] shl 1) or (o[2] ushr 63),
    )
    var all0 = 0L
    var all1 = -1L
    var left = window - 1
    var i = 3
    while (left > 0) {
        val mask = if (left >= 64) -1L else (-1L ushr left).inv()
        all0 = all0 or (f[i] and mask)
        all1 = all1 and (f[i] or mask.inv())
        left -= 64
        i--
    }
    if ((all0 == 0L) || (all1 == -1L)) {
        return null
    }
    return FixedDecimalResult(zLo, zHi, d, o[3] < 0)
}

/** z * 10^e10 and a fraction after it that is neither 0 nor a half, rounded (the C's roundFixed). */
internal fun roundFixed(
    neg: Boolean, zLo: Long, zHi: Long, aboveHalf: Boolean, e10: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    return finalize_128_ctxnull(
        neg, e10, fromLoHi_128_64x64(zLo, zHi), if (aboveHalf) RESIDUE_GT_HALF else RESIDUE_LT_HALF, rounding,
        ctxnull,
    )
}

/**
 * A result very slightly above (or, when !above, below) c * 10^q in magnitude, c nonzero, by
 * less than a tenth of a unit in the 34th digit, rounded (inexact): for an f(x) that differs
 * from x, or from 1, by far less than that. d128bid_nudge (decimal128-c-libbid
 * src/bid_wide.c) (the C's fixedNudge).
 */
internal fun fixedNudge(
    neg: Boolean, cLo0: Long, cHi0: Long, q0: Int, above: Boolean, rounding: Int, ctxnull: Context?,
): Decimal128 {
    var cLo = cLo0
    var cHi = cHi0
    val pad = 34 - digitLen_u128(cLo, cHi)
    var k = pad
    while (k > 0) { // c * 10^pad < 10^34, so no step overflows
        val t = fixedPowerOfTenLow(if (k < 19) k else 19)
        cHi = umulHi_64_64x64(cLo, t) + cHi * t
        cLo *= t
        k -= 19
    }
    var q = q0 - pad
    if (above) {
        return roundFixed(neg, cLo, cHi, false, q, rounding, ctxnull)
    }
    // 10^33 less a little is 10^34 - 1 tenths and a little
    if ((cHi == fixedPowerOfTenHigh(33)) && (cLo == fixedPowerOfTenLow(33))) {
        cLo = fixedPowerOfTenLow(34)
        cHi = fixedPowerOfTenHigh(34)
        q--
    }
    return roundFixed(neg, cLo - 1, cHi - (if (cLo == 0L) 1L else 0L), true, q, rounding, ctxnull)
}

/** fixedDecimal, then rounded (the C's fixedRound). */
private fun fixedRound(
    m: LongArray, n: Int, sh: Int, guess: Int, neg: Boolean, window: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val r = fixedDecimal(m, n, sh, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33, rounding, ctxnull)
}

/**
 * The sign, the coefficient (cHi:cLo), the exponent and the power of ten of the first digit
 * of a finite x (the C's FixedOperand).
 */
private value class FixedOperand(val neg: Boolean, val cLo: Long, val cHi: Long, val q: Int, val sci: Int)

/** The FixedOperand of a finite x (the C's fixedOperand). */
private fun fixedOperand(x: Decimal128): FixedOperand {
    val c = d128_u128(x)
    val q = d128_qExp(x)
    return FixedOperand(d128_signFlag(x), c.dw0, c.dw1, q, q + digitLen_u128(c.dw0, c.dw1) - 1)
}

// MARK: - exp and exp10

/** wholeNumber's result when c * 10^q is not a whole number. */
private const val NOT_A_WHOLE_NUMBER: Long = -1L

/**
 * c * 10^q, at least 1 and below 10^4, when it is a whole number; NOT_A_WHOLE_NUMBER when it
 * is not (the C's wholeNumber).
 */
private fun wholeNumber(cLo: Long, cHi: Long, q: Int): Long {
    if (q >= 0) {
        return cLo * fixedPowerOfTenLow(q)
    }
    if ((cLo and ((1L shl (if (-q < 31) -q else 31)) - 1L)) != 0L) { // 2^-q divides c
        return NOT_A_WHOLE_NUMBER
    }
    var lo = cLo
    var hi = cHi
    var k = -q
    while (k > 0) { // c / 10^-q, 19 digits at a time, while nothing is left over
        val step = if (k < 19) k else 19
        val d = fixedPowerOfTenLow(step)
        val qHi = udiv128Pow10(0L, hi, step)
        val qLo = udiv128Pow10(hi - qHi * d, lo, step)
        if (lo - qLo * d != 0L) {
            return NOT_A_WHOLE_NUMBER
        }
        lo = qLo
        hi = qHi
        k -= step
    }
    return lo
}

/** e^x for a finite nonzero x (the C's fixedPointExp). */
internal fun fixedPointExp(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128? {
    val a = fixedOperand(x)
    if ((a.sci > 4) || (a.sci < -35)) {
        return null
    }
    val o = LongArray(5)
    ofDecimal_fixed64_256(o, a.cLo, a.cHi, a.q)
    if (unsignedLT(14200L, o[4])) {
        return null
    }
    val r = expFixed(o, a.neg, 0, false, 74) ?: return null
    return roundFixed(false, r.zLo, r.zHi, r.aboveHalf, r.e10, rounding, ctxnull)
}

/**
 * 10^x for a finite nonzero x (the C's fixedPointExp10). A whole x gives its exact power of
 * ten, with the preferred exponent 0 (IEEE 754-2019 9.2.2) or as near to it as 34 digits
 * allow.
 */
internal fun fixedPointExp10(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128? {
    val a = fixedOperand(x)
    if ((a.sci > 3) || (a.sci < -35)) {
        return null
    }
    // A whole x is the only exact one, and there is no half way.
    if (a.sci >= 0) {
        val w = wholeNumber(a.cLo, a.cHi, a.q)
        if (w != NOT_A_WHOLE_NUMBER) {
            val n = if (a.neg) -w.toInt() else w.toInt()
            if ((n < -6176) || (n > 6144)) {
                return null
            }
            // The preferred exponent is 0 (IEEE 754-2019 9.2.2); this is as near as 34 digits allow.
            val zeros = if (n <= 0) 0 else (if (n < 33) n else 33)
            return Decimal128(false, n - zeros, U128(fixedPowerOfTenLow(zeros), fixedPowerOfTenHigh(zeros)))
        }
    }
    val o = LongArray(5)
    ofDecimal_fixed64_256(o, a.cLo, a.cHi, a.q)
    // x = n + the fraction, which is then at least 0
    var n = o[4].toInt()
    if (a.neg) {
        n = -n - (if ((o[0] or o[1] or o[2] or o[3]) != 0L) 1 else 0)
        neg_u64Array(o, 4)
    }
    if ((n > 6144) || (n < -6144)) {
        return null
    }
    // Times ln 10, into u. The error is below 2^-240.
    val p = LongArray(8)
    val u = LongArray(5)
    mul_u64Array(p, 0, o, 4, FIXED_LN10, 4)
    var carry = 0L
    for (i in 0 until 4) { // FIXED_LN10 is ln 10 - 2
        val pi = p[i + 4]
        var hi = o[i] ushr 63
        val s = (o[i] shl 1) + pi
        hi += carryOf(s, pi)
        val s2 = s + carry
        hi += carryOf(s2, carry)
        u[i] = s2
        carry = hi
    }
    u[4] = carry
    val r = expFixed(u, false, n, false, 74) ?: return null
    return roundFixed(false, r.zLo, r.zHi, r.aboveHalf, r.e10, rounding, ctxnull)
}

/** The carry out of a 64-bit sum s = a + b (no carry in). */
private fun carryOf(s: Long, b: Long): Long {
    return if (unsignedLT(s, b)) 1L else 0L
}

/**
 * o = o ln 2, o having 256 fraction bits and an integer word. It is low by less than 2^-240
 * (the C's timesLn2).
 */
private fun timesLn2(o: LongArray) {
    val p = LongArray(9)
    mul_u64Array(p, 0, o, 5, FIXED_LN2, 4)
    for (i in 0 until 5) {
        o[i] = p[i + 4]
    }
}

/**
 * 2^x for a finite nonzero x that is not a whole number (the caller takes those: 2^n is
 * pown) (the C's fixedPointExp2).
 */
internal fun fixedPointExp2(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128? {
    val a = fixedOperand(x)
    if ((a.sci > 4) || (a.sci < -35)) {
        return null
    }
    // |x| ln 2. It is low by less than 2^-240.
    val o = LongArray(5)
    ofDecimal_fixed64_256(o, a.cLo, a.cHi, a.q)
    timesLn2(o)
    if (unsignedLT(14200L, o[4])) {
        return null
    }
    val r = expFixed(o, a.neg, 0, false, 74) ?: return null
    return roundFixed(false, r.zLo, r.zHi, r.aboveHalf, r.e10, rounding, ctxnull)
}

// MARK: - e^x - 1, 2^x - 1 and 10^x - 1

/**
 * o = o ln 10, o having 256 fraction bits and an integer word. It is low by less than
 * 2^-240 (the C's timesLn10).
 */
private fun timesLn10(o: LongArray) {
    val p = LongArray(9)
    mul_u64Array(p, 0, o, 5, FIXED_LN10, 4)
    var carry = 0L
    for (i in 0 until 5) { // FIXED_LN10 is ln 10 - 2; the integer word stays below 2^15
        val pi = p[i + 4]
        var hi = o[i] ushr 63
        val s = (o[i] shl 1) + pi
        hi += carryOf(s, pi)
        val s2 = s + carry
        hi += carryOf(s2, carry)
        o[i] = s2
        carry = hi
    }
}

/**
 * e^u - 1 for |u| = p / 2^sh below 2^-16 (p has n words, at most 12): the series, with 192
 * bits kept after the leading zeros. The error is below 2^-187 of the result (the C's
 * expMinusOneNear0).
 */
private fun expMinusOneNear0(
    neg: Boolean, p: LongArray, n: Int, sh: Int, guess: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    var top = n - 1
    while (p[top] == 0L) {
        top--
    }
    val cut = 64 * top + bitLen_u64(p[top]) - 192
    val z = LongArray(3) // |u| = z / 2^(192 + g), and the same as a fraction
    val f = LongArray(3)
    shr_u64Array(z, 3, p, n, cut)
    val g = sh - cut - 192
    shr_u64Array(f, 3, z, 3, g)
    val h = FIXED_FACT[13].copyOf()
    val t = LongArray(3)
    for (k in 12 downTo 2) {
        mul_fixed192(t, h, f)
        if (neg) {
            sub_fixed192(h, FIXED_FACT[k], t)
        } else {
            add_fixed192(h, FIXED_FACT[k], t)
        }
    }
    mul_fixed192(t, f, h)
    mul_fixed192(t, z, t)
    val y = LongArray(3)
    var carry = 0L
    if (neg) {
        sub_fixed192(y, z, t)
    } else {
        carry = add_fixed192(y, z, t)
    }
    val m = longArrayOf(y[0], y[1], y[2], carry)
    return fixedRound(m, 4, 192 + g, guess, neg, 70, rounding, ctxnull)
}

/**
 * base^x - 1, for base FIXED_POINT_BASE_E, _2 or _10, for a finite nonzero x (the C's
 * fixedPointExpMinusOne).
 */
internal fun fixedPointExpMinusOne(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val a = fixedOperand(x)
    if ((a.sci > (if (base == FIXED_POINT_BASE_10) 3 else 4)) || (a.sci < -35)) {
        return null
    }
    val o = LongArray(5)
    ofDecimal_fixed64_256(o, a.cLo, a.cHi, a.q)
    if (base == FIXED_POINT_BASE_10) {
        timesLn10(o)
    }
    if (base == FIXED_POINT_BASE_2) {
        timesLn2(o)
    }
    if ((o[4] == 0L) && ((o[3] ushr 48) == 0L)) {
        // |u| below 2^-16, which makes x below 1, so q < 0: |x| = p / 2^sh exactly, and for
        // 2^x - 1 and 10^x - 1, |u| = |x| ln base = p (ln base) / 2^(sh + 256), FIXED_LN2 being
        // ln 2 and FIXED_LN10 ln 10 - 2.
        val p = LongArray(7)
        val sh = ofDecimal_u64Array(p, a.cLo, a.cHi, a.q)
        if (base == FIXED_POINT_BASE_E) {
            return expMinusOneNear0(a.neg, p, 7, sh, a.sci, rounding, ctxnull)
        }
        val ln = longArrayOf(FIXED_LN2[0], FIXED_LN2[1], FIXED_LN2[2], FIXED_LN2[3], 0L)
        if (base == FIXED_POINT_BASE_10) {
            for (i in 0 until 4) {
                ln[i] = FIXED_LN10[i]
            }
            ln[4] = 2L
        }
        val w = LongArray(12)
        mul_u64Array(w, 0, p, 7, ln, 5)
        return expMinusOneNear0(a.neg, w, 12, sh + 256, a.sci, rounding, ctxnull)
    }
    if (if (a.neg) (o[4] >= 85L) else (o[4] >= 77L)) {
        if (a.neg) { // e^-85 < 10^-36: -1 and less than a half unit above it
            val t34Lo = fixedPowerOfTenLow(34)
            val t34Hi = fixedPowerOfTenHigh(34)
            val zLo = t34Lo - 1L
            val zHi = t34Hi - (if (t34Lo == 0L) 1L else 0L)
            return roundFixed(true, zLo, zHi, true, -34, rounding, ctxnull)
        }
        if (unsignedLT(14200L, o[4])) {
            return null
        }
        val r = expFixed(o, false, 0, true, 74) ?: return null
        return roundFixed(false, r.zLo, r.zHi, r.aboveHalf, r.e10, rounding, ctxnull)
    }
    val y = LongArray(3)
    val kk = expCore(o, a.neg, y)
    if (kk == NO_EXPONENT) {
        return null
    }
    val k = kk.toInt()
    // |e^u - 1|, 192 fraction bits. The error is below 2^-185 (e^u), and |u| is at least 2^-16,
    // so that is below 2^-55 of a unit in the last place.
    val m = LongArray(6)
    val guess: Int
    if (k >= 0) {
        val ten = longArrayOf(fixedPowerOfTenLow(k), fixedPowerOfTenHigh(k))
        val w = LongArray(5)
        mul_u64Array(w, 0, y, 3, ten, 2)
        for (i in 0 until 6) {
            m[i] = (if (i < 5) (w[i] shl 4) else 0L) or (if (i > 0) (w[i - 1] ushr 60) else 0L)
        }
        // m[4]:m[3] -= 1
        m[4] -= if (m[3] == 0L) 1L else 0L
        m[3] -= 1L
        guess = if (k > 0) k else (if (a.sci < 0) a.sci else 0)
    } else {
        val j = (15 - k) shr 4
        val unit = longArrayOf(fixedPowerOfTenLow(16 * j + k))
        val scaled = LongArray(4)
        val w = LongArray(8)
        mul_u64Array(scaled, 0, y, 3, unit, 1)
        mul_u64Array(w, 0, scaled, 4, FIXED_P10[j], 4)
        shr_u64Array(m, 3, w, 8, 188 + FIXED_P10_SHIFT[j] - 192)
        neg_u64Array(m, 3) // 1 - e^u
        guess = if (a.sci < 0) a.sci else -1
    }
    return fixedRound(m, 6, 192, guess, a.neg, 55, rounding, ctxnull)
}

// MARK: - Logarithms

/** s = s / ln 2, half as large: 1 / ln 2 < 2, taken with 255 fraction bits (the C's divideByLn2). */
private fun divideByLn2(s: LongArray) {
    val p = LongArray(8)
    mul_u64Array(p, 0, s, 4, FIXED_INVLN2_HIGH, 4)
    for (i in 0 until 4) {
        s[i] = p[i + 4]
    }
}

/** s = s / ln 10 (the C's divideByLn10). */
private fun divideByLn10(s: LongArray) {
    val p = LongArray(8)
    mul_u64Array(p, 0, s, 4, FIXED_INVLN10_HIGH, 4)
    for (i in 0 until 4) {
        s[i] = p[i + 4]
    }
}

/** s = s / ln base, for s with 192 fraction bits (the C's divideByLnBase). */
private fun divideByLnBase(s: LongArray, base: Int) {
    if (base == FIXED_POINT_BASE_10) {
        divideByLn10(s)
    } else if (base == FIXED_POINT_BASE_2) {
        divideByLn2(s)
        s[3] = (s[3] shl 1) or (s[2] ushr 63) // and not half as large
        s[2] = (s[2] shl 1) or (s[1] ushr 63)
        s[1] = (s[1] shl 1) or (s[0] ushr 63)
        s[0] = s[0] shl 1
    }
}

/** The power of ten of the first digit of s, which has 192 fraction bits; not below -6 (the C's firstDigit). */
private fun firstDigit(s: LongArray): Int {
    var d = if (!unsignedLT(s[3], 1000L)) 3 else (if (!unsignedLT(s[3], 100L)) 2 else (if (!unsignedLT(s[3], 10L)) 1 else 0))
    var t = s[2]
    while ((s[3] == 0L) && (d > -6)) { // after the point
        val hi = umulHi_64_64x64(t, 10L)
        d--
        if (hi != 0L) {
            break
        }
        t *= 10L
    }
    return d
}

/**
 * The log of 1 + d * 10^q or, when neg, of 1 - d * 10^q, both below 2^-16: the series, with
 * 192 bits kept after the leading zeros. The error is below 2^-187 of the result (the C's
 * logNear1).
 */
private fun logNear1(
    base: Int, dLo: Long, dHi: Long, q: Int, neg: Boolean, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val m = LongArray(4)
    var shift = lnNear1(dLo, dHi, q, neg, m)
    val guess = q + digitLen_u128(dLo, dHi) - 1
    if (base == FIXED_POINT_BASE_2) {
        divideByLn2(m)
        shift--
    } else if (base == FIXED_POINT_BASE_10) {
        divideByLn10(m)
    }
    return fixedRound(m, 4, shift, guess, neg, 70, rounding, ctxnull)
}

/**
 * s, the log of x, rounded. Below 6 last bits of error, and 10 in base 2. |ln x| >= 2^-17
 * here, so that is below 2^-62 of a unit in the last place. In base 10 both are smaller by
 * ln 10, but for the last bit lost by the division (the C's roundLog).
 */
private fun roundLog(s: LongArray, base: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val neg = s[3] < 0L
    if (neg) {
        neg_u64Array(s, 4)
    }
    divideByLnBase(s, base)
    return fixedRound(s, 4, 192, firstDigit(s), neg, 58, rounding, ctxnull)
}

/** The log of x in base FIXED_POINT_BASE_*, for a finite x above zero (the C's fixedPointLog). */
internal fun fixedPointLog(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val a = fixedOperand(x)
    val cLo = a.cLo
    val cHi = a.cHi
    if ((a.q <= 0) && (a.q >= -34)) {
        val oneLo = fixedPowerOfTenLow(-a.q)
        val oneHi = fixedPowerOfTenHigh(-a.q)
        val below = isBelow128(cLo, cHi, oneLo, oneHi)
        val dLo: Long
        val dHi: Long
        if (below) {
            dLo = oneLo - cLo
            dHi = oneHi - cHi - (if (unsignedLT(oneLo, cLo)) 1L else 0L)
        } else {
            dLo = cLo - oneLo
            dHi = cHi - oneHi - (if (unsignedLT(cLo, oneLo)) 1L else 0L)
        }
        if ((dLo or dHi) == 0L) {
            return null // x = 1
        }
        if (isBelow128(dLo, dHi, (oneLo ushr 16) or (oneHi shl 48), oneHi ushr 16)) {
            return logNear1(base, dLo, dHi, a.q, below, rounding, ctxnull)
        }
    }
    // x = 10^q 2^e (1 + v)
    val e = (if (cHi != 0L) 64 + bitLen_u64(cHi) else bitLen_u64(cLo)) - 1
    // cf = c << (128 - e), 0 when e is 0
    var cfLo = 0L
    var cfHi = 0L
    if (e != 0) {
        val sh = 128 - e // 1 to 127
        if (sh >= 64) {
            cfHi = cLo shl (sh - 64)
        } else {
            cfHi = (cHi shl sh) or (cLo ushr (64 - sh))
            cfLo = cLo shl sh
        }
    }
    val v = longArrayOf(0L, cfLo, cfHi)
    val s = LongArray(4)
    addMultiple(s, FIXED_LN10, 2L, a.q)
    addMultiple(s, FIXED_LN2, 0L, e)
    lnCore(v, s)
    return roundLog(s, base, rounding, ctxnull)
}

/**
 * The log of 1 + x in base FIXED_POINT_BASE_*, for a finite nonzero x above -1 (the C's
 * fixedPointLogOnePlus).
 */
internal fun fixedPointLogOnePlus(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val a = fixedOperand(x)
    if (a.sci < -35) { // ln(1 + x) is x - x^2 / 2: x nudged; in base 2 or 10 it is not
        if (base != FIXED_POINT_BASE_E) {
            return null
        }
        return fixedNudge(a.neg, a.cLo, a.cHi, a.q, a.neg, rounding, ctxnull)
    }
    var q = a.q
    val w = LongArray(7) // 1 + x = w * 10^q, exactly
    w[0] = a.cLo
    w[1] = a.cHi
    if (q < -38) { // so |x| is below 10^-5
        return logNear1(base, a.cLo, a.cHi, q, a.neg, rounding, ctxnull)
    }
    if (q < 0) {
        val oneLo = fixedPowerOfTenLow(-q)
        val oneHi = fixedPowerOfTenHigh(-q)
        if (isBelow128(a.cLo, a.cHi, (oneLo ushr 16) or (oneHi shl 48), oneHi ushr 16)) {
            return logNear1(base, a.cLo, a.cHi, q, a.neg, rounding, ctxnull)
        }
        if (a.neg && !isBelow128(a.cLo, a.cHi, oneLo, oneHi)) {
            return null // x <= -1: the caller's
        }
        if (a.neg) {
            w[0] = oneLo - a.cLo
            w[1] = oneHi - a.cHi - (if (unsignedLT(oneLo, a.cLo)) 1L else 0L)
        } else {
            w[0] = oneLo + a.cLo
            w[1] = oneHi + a.cHi + carryOf(w[0], a.cLo)
        }
    } else if (a.neg) {
        return null // x <= -1: the caller's
    } else if (a.sci < 57) { // and beyond that, 1 is too small to matter
        val t = LongArray(4)
        for (i in 0 until 4) {
            t[i] = pow10w(q, i)
        }
        mul_u64Array(w, 0, longArrayOf(a.cLo, a.cHi), 2, t, 4)
        var b = 1L
        for (i in 0 until 3) {
            val s = w[i] + b
            b = carryOf(s, b)
            w[i] = s
        }
        q = 0
    }
    // w = 2^e (1 + v), w below 2^192
    var top = 2
    while (w[top] == 0L) {
        top--
    }
    val e = 64 * top + bitLen_u64(w[top]) - 1
    val v = LongArray(3)
    val wide = longArrayOf(0L, 0L, 0L, w[0], w[1], w[2])
    shr_u64Array(v, 3, wide, 6, e)
    val s = LongArray(4)
    addMultiple(s, FIXED_LN10, 2L, q)
    addMultiple(s, FIXED_LN2, 0L, e)
    lnCore(v, s)
    return roundLog(s, base, rounding, ctxnull) // the error is as for the log of x
}
