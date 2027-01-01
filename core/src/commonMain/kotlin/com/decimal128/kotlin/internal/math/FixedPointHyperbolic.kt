// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.bitLen_u64
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.primitive.unsignedLT

// sinh, cosh and tanh on the fixed-point e^x of FixedPointExpLog (expCore), asinh, acosh and
// atanh on its ln(1 + v) (lnCore), with short series near 0 and a 4-word binary floating point
// (Base2FloatArithmetic) between them. Like FixedPointElementary's functions, each returns
// the correctly rounded result, with its flags in ctxnull, when its error bound decides the
// rounding, and null, with no result and no flags, when it does not; the caller then takes the
// base-2 float kernel (Base2FloatKernel). A port of decimal128-c's FixedPointHyperbolic.c.
//
// Error bounds. A value v with a relative error below 2^-R, rounded to 34 digits (v below 10^34
// units, 10^34 < 2^113), is off by less than 2^(113 - R) of a unit: fixedDecimal's window is R -
// 114. expCore's e^|x| = y 10^k has y in [1, 10) and an error below 6 of its 188 fraction bits, a
// relative error below 2^-185.4; the 4-word arithmetic adds a few in 2^-250 at each step. lnCore's
// s = ln v has an absolute error below 6 of its 192 fraction bits, 2^-189.4, all told.

/**
 * The borrow out of a - b - c (c 0 or 1), whose 64-bit difference is difference (the C's
 * subBorrow64).
 */
private fun borrowOfDifference(a: Long, b: Long, difference: Long): Long {
    return ((a.inv() and b) or ((a xor b).inv() and difference)) ushr 63
}

/** The word count of the floating point here, the C's BN. */
private const val BN: Int = 4

/** |x| = c 10^q as a 4-word number, from c times or divided by 19 digits at a time: |q| at most 76. */
private fun decimalValue(cLo: Long, cHi: Long, q: Int): Base2Float {
    return Base2Float.of128(BN, cLo, cHi).pow10(q)
}

/** y 10^k from expCore: y has 188 fraction bits. */
private fun expValue(y: LongArray, k: Int): Base2Float {
    val w = longArrayOf(0L, 0L, y[0], y[1], y[2])
    return Base2Float.norm(BN, w, 5, 4, false).pow10(k)
}

/** v, at least 10^-42 and below 2^128, rounded, its error being below 2^-window of a unit. */
private fun roundValue(v: Base2Float, window: Int, neg: Boolean, rounding: Int, ctxnull: Context?): Decimal128? {
    if (window < 20) {
        return null
    }
    val m = longArrayOf(0L, v.w[0], v.w[1], v.w[2], v.w[3]) // v = m / 2^(320 - v.e)
    val guess = floorToInt((v.e.toDouble() - 1) * 0.30102999566398120)
    val r = fixedDecimal(m, 5, 320 - v.e, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33, rounding, ctxnull)
}

/** s = ln v, for v at least 1: 192 fraction bits and a whole word. */
private fun lnOfValue(s: LongArray, v: Base2Float) {
    // v = 2^(e - 1) (1 + f), f being the 192 bits after the first
    val f = longArrayOf(
        (v.w[1] shl 1) or (v.w[0] ushr 63), (v.w[2] shl 1) or (v.w[1] ushr 63), (v.w[3] shl 1) or (v.w[2] ushr 63),
    )
    s[0] = 0L
    s[1] = 0L
    s[2] = 0L
    s[3] = 0L
    addMultiple(s, FIXED_LN2, 0L, v.e - 1)
    lnCore(f, s)
}

/**
 * s = ln 2|x| for |x| = c 10^q at least 10^30, which is asinh |x| and acosh |x| but for
 * 1/(4x^2), below 2^-199.
 */
private fun lnOfTwice(s: LongArray, cLo: Long, cHi: Long, q: Int) {
    val e = (if (cHi != 0L) 64 + bitLen_u64(cHi) else bitLen_u64(cLo)) - 1
    // cf = c << (128 - e), 0 when e is 0: c = 2^e (1 + v)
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
    s[0] = 0L
    s[1] = 0L
    s[2] = 0L
    s[3] = 0L
    addMultiple(s, FIXED_LN10, 2L, q)
    addMultiple(s, FIXED_LN2, 0L, e + 1)
    lnCore(v, s)
}

/**
 * s, a logarithm with an absolute error below 2^-189.4 and at least 2^-190, or, when halve,
 * half of it, rounded.
 */
private fun roundLog(s: LongArray, halve: Boolean, neg: Boolean, rounding: Int, ctxnull: Context?): Decimal128? {
    var top = 3
    while ((top > 0) && (s[top] == 0L)) {
        top--
    }
    var b = 64 * top + bitLen_u64(s[top]) // s is in [2^(b - 193), 2^(b - 192)): R = b - 4
    if (halve) {
        for (i in 0 until 3) {
            s[i] = (s[i] ushr 1) or (s[i + 1] shl 63)
        }
        s[3] = s[3] ushr 1
        b--
    }
    var window = b - 118
    if (window < 20) {
        return null
    }
    if (window > 100) {
        window = 100
    }
    val guess = floorToInt((b - 193).toDouble() * 0.30102999566398120)
    val r = fixedDecimal(s, 4, 192, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33, rounding, ctxnull)
}

/**
 * The odd series near 0, for |x| below 2^-16: seven terms leave out less than 2^-224 of it.
 * sinh x / x = 1 + x^2/3! + x^4/5! + ...
 */
private fun sinhOverX(x2: Base2Float): Base2Float {
    val one = Base2Float.of(BN, 1)
    var s = one
    for (n in 7L downTo 1L) {
        s = one.add(x2.mul(s).divw((2 * n) * (2 * n + 1)))
    }
    return s
}

/** cosh x = 1 + x^2/2! + x^4/4! + ... */
private fun coshSeries(x2: Base2Float): Base2Float {
    val one = Base2Float.of(BN, 1)
    var s = one
    for (n in 7L downTo 1L) {
        s = one.add(x2.mul(s).divw((2 * n - 1) * (2 * n)))
    }
    return s
}

/** asinh x / x = 1 - x^2/6 + 3x^4/40 - ..., the ratio of the terms being -x^2 (2n - 1)^2 / (2n (2n + 1)) */
private fun asinhOverX(x2: Base2Float): Base2Float {
    val one = Base2Float.of(BN, 1)
    var s = one
    for (n in 7L downTo 1L) {
        s = one.sub(x2.mul(s).mulw((2 * n - 1) * (2 * n - 1)).divw((2 * n) * (2 * n + 1)))
    }
    return s
}

/** atanh x / x = 1 + x^2/3 + x^4/5 + ..., the ratio of the terms being x^2 (2n - 1) / (2n + 1) */
private fun atanhOverX(x2: Base2Float): Base2Float {
    val one = Base2Float.of(BN, 1)
    var s = one
    for (n in 7L downTo 1L) {
        s = one.add(x2.mul(s).mulw(2 * n - 1).divw(2 * n + 1))
    }
    return s
}

/**
 * The series near 0. Each 4-word step is low by less than 2^-255 of its value, and the series
 * leave out less than 2^-224: R is above 244, so the window can be 130. It must be that wide for
 * a short x, whose first terms can be exact in 34 digits: cosh 4E-16 = 1 + 8E-32 + 6.7E-64.
 */
private fun nearZero(fn: Int, neg: Boolean, x: Base2Float, rounding: Int, ctxnull: Context?): Decimal128? {
    val x2 = x.sqr()
    val v = when (fn) {
        HYPERBOLIC_FUNCTION_SINH -> x.mul(sinhOverX(x2))
        HYPERBOLIC_FUNCTION_COSH -> coshSeries(x2)
        HYPERBOLIC_FUNCTION_TANH -> x.mul(sinhOverX(x2)).div(coshSeries(x2))
        HYPERBOLIC_FUNCTION_ASINH -> x.mul(asinhOverX(x2))
        else -> x.mul(atanhOverX(x2)) // atanh
    }
    return roundValue(v, 130, neg, rounding, ctxnull)
}

/** sinh, cosh and tanh */
private fun expBased(fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val o = LongArray(5)
    ofDecimal_fixed64_256(o, cLo, cHi, q) // |x|, below 10^5 here, and at least 10^-20
    if ((o[4] == 0L) && ((o[3] ushr 48) == 0L)) { // below 2^-16
        return nearZero(fn, neg, decimalValue(cLo, cHi, q), rounding, ctxnull)
    }
    if (fn == HYPERBOLIC_FUNCTION_TANH) {
        if (!unsignedLT(o[4], 40L)) { // 1 - 2e^-2|x| (1 - ...), and 2e^-80 is below half a unit below 1
            return fixedNudge(neg, 1L, 0L, 0, false, rounding, ctxnull)
        }
        // tanh |x| = 1 - 2 / (e^2|x| + 1). With t its value, the error is below 2^-185.3 (1 - t):
        // R = 184.3 + t.e.
        for (i in 4 downTo 1) {
            o[i] = (o[i] shl 1) or (o[i - 1] ushr 63)
        }
        o[0] = o[0] shl 1
        val y = LongArray(3)
        val k = expCore(y, o, false)
        if (k == NO_EXPONENT) {
            return null
        }
        val one = Base2Float.of(BN, 1)
        val t = one.sub(expValue(y, k.toInt()).add(one).inv().scale(1))
        return roundValue(t, 69 + t.e, neg, rounding, ctxnull)
    }
    if (!unsignedLT(o[4], 70L)) { // e^|x| / 2 = e^(|x| - ln 2): e^-|x| is below 2^-89 of a unit, and expFixed's error 2^-75
        if (!unsignedLT(o[4], 14200L)) { // e^14200 / 2 is above 10^6166
            return finalizeOverflow_ctxnull(neg, rounding, ctxnull)
        }
        var b = 0L
        for (i in 0 until 4) {
            val d = o[i] - FIXED_LN2[i] - b
            b = borrowOfDifference(o[i], FIXED_LN2[i], d)
            o[i] = d
        }
        o[4] -= b
        val r = expFixed(o, false, 0, false, 74) ?: return null
        return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.e10, rounding, ctxnull)
    }
    // (e^|x| -+ e^-|x|) / 2. The error of each is below 2^-185.4 of it: for the difference d and
    // the sum s, below 2^-185.4 s, so R = 184.4 - (s.e - d.e).
    val o2 = o.copyOf()
    val y1 = LongArray(3)
    val y2 = LongArray(3)
    val k1 = expCore(y1, o, false)
    if (k1 == NO_EXPONENT) {
        return null
    }
    val k2 = expCore(y2, o2, true)
    if (k2 == NO_EXPONENT) {
        return null
    }
    val e1 = expValue(y1, k1.toInt())
    val e2 = expValue(y2, k2.toInt())
    val sum = e1.add(e2)
    if (fn == HYPERBOLIC_FUNCTION_COSH) {
        return roundValue(sum.scale(-1), 69, false, rounding, ctxnull)
    }
    val d = e1.sub(e2)
    return roundValue(d.scale(-1), 69 - (sum.e - d.e), neg, rounding, ctxnull)
}

/** asinh, acosh and atanh */
private fun lnBased(fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val sci = q + digitLen_u128(cLo, cHi) - 1
    val s = LongArray(4)
    if (sci >= 30) { // asinh or acosh: ln 2|x|
        lnOfTwice(s, cLo, cHi, q)
        return roundLog(s, false, neg, rounding, ctxnull)
    }
    val x = decimalValue(cLo, cHi, q)
    val one = Base2Float.of(BN, 1)
    if ((fn != HYPERBOLIC_FUNCTION_ACOSH) && (x.e <= -16)) { // below 2^-16
        return nearZero(fn, neg, x, rounding, ctxnull)
    }
    if (fn == HYPERBOLIC_FUNCTION_ASINH) {
        lnOfValue(s, x.add(x.sqr().add(one).sqrt())) // ln(|x| + sqrt(x^2 + 1))
        return roundLog(s, false, neg, rounding, ctxnull)
    }
    // |x - 1|, exactly when q is from -34 to 0
    var less = if ((q <= 0) && (q >= -34)) {
        val tLo = powerOfTen128Lo(-q)
        val tHi = powerOfTen128Hi(-q)
        if (isBelow128(cLo, cHi, tLo, tHi)) {
            decimalValue(tLo - cLo, tHi - cHi - (if (unsignedLT(tLo, cLo)) 1L else 0L), q)
        } else {
            decimalValue(cLo - tLo, cHi - tHi - (if (unsignedLT(cLo, tLo)) 1L else 0L), q)
        }
    } else {
        x.sub(one)
    }
    less = less.withSign(false)
    if ((fn == HYPERBOLIC_FUNCTION_ACOSH) && (less.e <= -16)) { // d = x - 1 below 2^-16: 2 asinh sqrt(d/2), as nearZero
        val half = less.scale(-1)
        val y = half.sqrt()
        return roundValue(y.mul(asinhOverX(half)).scale(1), 130, false, rounding, ctxnull)
    }
    if (fn == HYPERBOLIC_FUNCTION_ACOSH) { // ln(1 + d + sqrt(d (d + 2))), d = x - 1
        lnOfValue(s, one.add(less.add(less.mul(less.add(Base2Float.of(BN, 2))).sqrt())))
        return roundLog(s, false, false, rounding, ctxnull)
    }
    lnOfValue(s, one.add(x).div(less)) // atanh: ln((1 + |x|) / (1 - |x|)) / 2
    return roundLog(s, true, neg, rounding, ctxnull)
}

/**
 * fn of x = (-1)^neg c 10^q, for the x that base2FloatHyperbolic takes and with |x| at least
 * 10^-20 (D128Hyperbolic nudges smaller ones); tanh's |x| is below 100 (the C's
 * fixedPointHyperbolic).
 */
internal fun fixedPointHyperbolic(
    fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    if ((fn == HYPERBOLIC_FUNCTION_SINH) || (fn == HYPERBOLIC_FUNCTION_COSH) || (fn == HYPERBOLIC_FUNCTION_TANH)) {
        return expBased(fn, neg, cLo, cHi, q, rounding, ctxnull)
    }
    return lnBased(fn, neg, cLo, cHi, q, rounding, ctxnull)
}
