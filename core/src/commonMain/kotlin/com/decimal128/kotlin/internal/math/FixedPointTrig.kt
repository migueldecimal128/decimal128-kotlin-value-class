// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.bitLen_u64
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import kotlin.math.floor
import kotlin.math.sqrt

// The trigonometric functions in fixed point: a port of decimal128-c 853412f's FixedPointTrig.c.
// Like FixedPointHyperbolic's function, each returns the correctly rounded result, with its flags
// in ctxnull, when its error bound decides the rounding, and null, with no result and no flags,
// when it does not; the caller then takes the base-2 float kernel (Base2FloatKernel).
//
// The half-revolution kernels: sin and cos of pi g from a table of step 1/1024 and short series
// in 192 bits; for g below 2^-12 the series alone, on pi g normalized; tan and cot as sin times a
// Newton reciprocal of cos, and the reverse. The inverse functions: the angle of a point (x, y)
// from a table of atan((2j + 1)/128), j from 0 to 63, one division and a short series; for y/x
// below 2^-11 the series alone; asin and acos through the root of 1 - a^2 by a Newton reciprocal
// root.
//
// A three-word fraction (the C's FixedThreeWords) is a LongArray(3), as in FixedPointExpLog; the helpers here
// return a new one. The 4-word binary floating point is Base2FloatArithmetic's BASE2_FLOAT_256.

private val W4: Base2FloatArithmetic = BASE2_FLOAT_256

/** 2^-64 and 2^64, the C's 0x1p-64 and 0x1p64. */
private val TRIG_TWO_TO_MINUS_64: Double = Double.fromBits((1023L - 64L) shl 52)
private val TRIG_TWO_TO_MINUS_128: Double = Double.fromBits((1023L - 128L) shl 52)
private val TRIG_TWO_TO_64: Double = Double.fromBits((1023L + 64L) shl 52)
private val TRIG_TWO_TO_63: Double = Double.fromBits((1023L + 63L) shl 52)

/** The C's (uint64_t) of a double v in [0, 2^64): v rounded toward zero. */
private fun doubleToUnsigned(v: Double): Long {
    if (v < TRIG_TWO_TO_63) {
        return v.toLong()
    }
    return (v - TRIG_TWO_TO_63).toLong() xor Long.MIN_VALUE
}

private fun f3(w0: Long, w1: Long, w2: Long): LongArray {
    return longArrayOf(w0, w1, w2)
}

private fun f3Zero(): LongArray {
    return LongArray(3)
}

private fun mul(a: LongArray, b: LongArray): LongArray {
    val r = LongArray(3)
    fixedMultiply(r, a, b)
    return r
}

/** a squared: the specialized square, fixedSquare (the C's fixedSquare). */
private fun sqr(a: LongArray): LongArray {
    val r = LongArray(3)
    fixedSquare(r, a)
    return r
}

private fun add(a: LongArray, b: LongArray): LongArray {
    val r = LongArray(3)
    fixedAdd(r, a, b)
    return r
}

private fun sub(a: LongArray, b: LongArray): LongArray {
    val r = LongArray(3)
    fixedSubtract(r, a, b)
    return r
}

private fun isTopBitSet(a: LongArray): Boolean {
    return a[2] < 0L
}

/**
 * v times 10^e10, v at least 10^-42 and below 2^128, rounded, its relative error being below
 * 2^-(window + 114) (a 34-digit value is below 2^113 units).
 */
private fun roundValue(v: Base2Float, e10: Int, window: Int, neg: Boolean, rounding: Int, ctxnull: Context?): Decimal128? {
    val m = longArrayOf(0L, v.w[0], v.w[1], v.w[2], v.w[3]) // v = m / 2^(320 - v.e)
    val guess = floor((v.e.toDouble() - 1) * 0.30102999566398120).toInt()
    val r = fixedDecimal(m, 5, 320 - v.e, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33 + e10, rounding, ctxnull)
}

/** sin t / t = 1 - t^2/3! + t^4/5! - ..., for t below 2^-9.9: ten terms leave out less than 2^-250. */
private fun sinOverT(t2: Base2Float): Base2Float {
    val one = W4.of(1)
    var s = one
    for (n in 10L downTo 1L) {
        s = W4.sub(one, W4.divw(W4.mul(t2, s), (2 * n) * (2 * n + 1)))
    }
    return s
}

/** cos t = 1 - t^2/2! + t^4/4! - ... */
private fun cosSeries(t2: Base2Float): Base2Float {
    val one = W4.of(1)
    var s = one
    for (n in 10L downTo 1L) {
        s = W4.sub(one, W4.divw(W4.mul(t2, s), (2 * n - 1) * (2 * n)))
    }
    return s
}

/** The 192-bit fraction a shifted left by 2, its top 2 bits being 0. */
private fun fixedShiftLeft2(a: LongArray): LongArray {
    return f3(a[0] shl 2, (a[1] shl 2) or (a[0] ushr 62), (a[2] shl 2) or (a[1] ushr 62))
}

private fun fixedShiftLeft1(a: LongArray): LongArray {
    return f3(a[0] shl 1, (a[1] shl 1) or (a[0] ushr 63), (a[2] shl 1) or (a[1] ushr 63))
}

/** a shifted left by z, 0 <= z < 64, its top z bits being 0. */
private fun fixedShiftLeft(a: LongArray, z: Int): LongArray {
    if (z == 0) {
        return a
    }
    return f3(a[0] shl z, (a[1] shl z) or (a[0] ushr (64 - z)), (a[2] shl z) or (a[1] ushr (64 - z)))
}

/** a shifted right by s, s at least 0. */
private fun fixedShiftRight(a: LongArray, s: Int): LongArray {
    val r = LongArray(3)
    wordsShiftRight(r, 3, a, 3, s)
    return r
}

/**
 * 1/(2d) for d in [0.5, 1), in (0.5, 1): two Newton steps from a double, 53 -> 106 -> 212 bits.
 * Each step is at most the true value (1/d (1 - (1 - dY)^2)), and the products are low, so Y
 * never passes 1. The result is low by below 4 last bits.
 */
private fun halfReciprocal(d: LongArray): LongArray {
    val y = 0.5 / (unsignedToDouble(d[2]) * TRIG_TWO_TO_MINUS_64 + unsignedToDouble(d[1]) * TRIG_TWO_TO_MINUS_128)
    var r = f3(0L, 0L, if (y >= 1) -1L else doubleToUnsigned(y * TRIG_TWO_TO_64))
    val half = f3(0L, 0L, Long.MIN_VALUE)
    for (i in 0 until 2) { // r += 2 r (1/2 - d r)
        val p = mul(d, r)
        r = if (isTopBitSet(p)) {
            sub(r, fixedShiftLeft1(mul(r, sub(p, half))))
        } else {
            add(r, fixedShiftLeft1(mul(r, sub(half, p))))
        }
    }
    return r
}

/**
 * From s2 = s^2, below 2^-16.7: p = 1/3! - s^2/5! + ... + s^14/17! and q = 1/2! - s^2/4! + ... +
 * s^14/16!, so that sin s = s - s s^2 p and vers s = 1 - cos s = s^2 q. They leave out s^19/19!
 * and s^18/18!, below 2^-215 and 2^-202, and are low by below 4 last bits. Returns {p, q}.
 */
private fun sinVersSeries(s2: LongArray): Array<LongArray> {
    var p = FIXED_FACT[17]
    var q = FIXED_FACT[16]
    for (i in 15 downTo 3 step 2) {
        p = sub(FIXED_FACT[i], mul(s2, p))
    }
    for (i in 14 downTo 2 step 2) {
        q = sub(FIXED_FACT[i], mul(s2, q))
    }
    return arrayOf(p, q)
}

/**
 * The rotation by an angle A of the table: from sin s and vers s = 1 - cos s to sin(A + s) and
 * vers(A + s), with sin A and vers A from the table. Returns {sin, vers}.
 *   sin(A + s) = sin A - sin A vers s + sin s - vers A sin s
 *   vers(A + s) = vers A + vers s - vers A vers s + sin A sin s
 * Every term is in [0, 1), and the sums are too; FixedThreeWords arithmetic wraps, so the order is free.
 */
private fun rotate(sa: LongArray, va: LongArray, sn: LongArray, vs: LongArray): Array<LongArray> {
    val s = add(sub(sa, mul(sa, vs)), sub(sn, mul(va, sn)))
    val v = add(sub(add(va, vs), mul(va, vs)), mul(sa, sn))
    return arrayOf(s, v)
}

/**
 * m / 2^sh times 10^e10, m three words, rounded: sh at least 0 is made at least 192 by three
 * words below m. A negative sh (from a large tan or cot) leaves m / 2^sh a whole number, with no
 * fraction bits to round by: fixedDecimal, which cannot take that shift, would decline it, below
 * 10^34 as within any window of 0 and above it as more than 34 digits. It is declined here.
 */
private fun roundWords(
    m: LongArray, sh: Int, e10: Int, window: Int, neg: Boolean, rounding: Int, ctxnull: Context?,
): Decimal128? {
    if (sh < 0) {
        return null
    }
    val w = longArrayOf(0L, 0L, 0L, m[0], m[1], m[2])
    val top = if (m[2] != 0L) 128 + bitLen_u64(m[2]) else if (m[1] != 0L) 64 + bitLen_u64(m[1]) else bitLen_u64(m[0])
    val guess = floor((top - sh - 1).toDouble() * 0.30102999566398120).toInt()
    val r = fixedDecimal(w, 6, sh + 192, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33 + e10, rounding, ctxnull)
}

/**
 * fn of pi g for the g that base2FloatTrigPi takes, g = n 10^-k / 2^a, n = (nHi:nLo): for
 * cos, at least 10^-18 (the C's fixedPointTrigPi).
 */
internal fun fixedPointTrigPi(
    fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, a: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val sci = digitLen_u128(nLo, nHi) - k // g is below 10^sci
    if (sci <= -40) { // the series' second term is below 10^-79 of the first
        if ((fn != TRIG_PI_FUNCTION_SIN) && (fn != TRIG_PI_FUNCTION_TAN)) {
            return null // not taken: see the caller
        }
        // pi n / 2^a / 100, times 10^(2 - k), below 10^33 for fixedDecimal: sin a little below,
        // tan a little above
        val v = W4.divPow10w(W4.scale(W4.mul(W4.load(BASE2_FLOAT_PI, 2), W4.of128(nLo, nHi)), -a), 2)
        return roundValue(v, 2 - k, 130, neg, rounding, ctxnull)
    }
    val o = LongArray(7)
    val sh = wordsDecimal(o, nLo, nHi, -k) + a // g = o / 2^sh, o at least 2^255
    return trigPiOfWords(fn, neg, o, 7, sh, 250, rounding, ctxnull)
}

/**
 * fn of pi g, g = o / 2^sh in (0, 1/4], o of no words (at most 10) and at least 2^255, its
 * relative error below 2^-rel.
 */
private fun trigPiOfWords(
    fn: Int, neg: Boolean, o: LongArray, no: Int, sh: Int, rel: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    // sin pi g = sn / 2^(192 + zs), vers pi g = vs / 2^192
    var sn: LongArray
    var vs: LongArray
    val zs: Int
    var top = no - 1
    while (o[top] == 0L) {
        top--
    }
    val bits = 64 * top + bitLen_u64(o[top]) // g in [2^(bits - 1 - sh), 2^(bits - sh))
    val zg = sh - bits // g = G 2^-zg, G in [1/2, 1)
    if ((fn == TRIG_PI_FUNCTION_COS) && (zg >= 61)) { // 1 - (pi g)^2/2, below a tenth of a unit from 1
        return fixedNudge(neg, 1L, 0L, 0, false, rounding, ctxnull)
    }
    if (zg >= 13) { // g below 2^-12: t = pi g = T 2^(2 - zg), T = (pi/4) G in [0.39, 0.79)
        val gw = LongArray(3)
        wordsShiftRight(gw, 3, o, no, bits - 192) // G's 192 bits, low by below 1
        val t = mul(TRIG_PI_OVER_4, gw)
        val tt = sqr(t) // t^2 = tt 2^(4 - 2 zg), 2 zg - 4 at least 22
        val t2 = LongArray(3)
        wordsShiftRight(t2, 3, tt, 3, 2 * zg - 4)
        val pq = sinVersSeries(t2)
        sn = sub(t, mul(t, mul(t2, pq[0])))
        vs = mul(t2, pq[1])
        zs = zg - 2
    } else {
        // g = j/1024 + h, h below 2^-10, and s = pi h below 2^-8.3
        val f = LongArray(4)
        wordsShiftRight(f, 4, o, no, sh - 256) // g's 256 fraction bits
        val j = (f[3] ushr 54).toInt()
        val h = f3(f[1], f[2], f[3] and ((1L shl 54) - 1))
        val s = mul(TRIG_PI_OVER_4, fixedShiftLeft2(h))
        val s2 = sqr(s)
        val pq = sinVersSeries(s2)
        sn = sub(s, mul(s, mul(s2, pq[0])))
        vs = mul(s2, pq[1])
        val rotated = rotate(TRIG_SIN[j], TRIG_VERS[j], sn, vs)
        sn = rotated[0]
        vs = rotated[1]
        zs = 0
    }
    // Error. Table: g's 192 bits are low by below 1 last bit (2^-192), so s is by below 1 + pi/4
    // + 1; the series are low by below 4; the rotation adds 0.5 for each table value and below 1
    // for each product: sin and vers are within 16 last bits, 2^-188, and sin is at least
    // sin(pi 2^-12), above 2^-10.4: within 2^-177.6 of it. Series: T is within 3 of its last bits
    // and T at least 0.39, so sin is within 2^-188 of it, vers within 2^-190. cos = 1 - vers is
    // at least cos(pi/4), above 2^-0.6: within 2^-187.4 of it. The reciprocals are low by below 4
    // last bits of 1/2 and the products by 1: tan and cot are within 2^-177.4 of them.
    // Windows: R - 114, R being 177 or 187. An error of g below 2^-rel of it adds below 2^(1 - rel)
    // to each result (sin pi g, cos pi g, tan pi g and cot pi g change by at most 1.6 times as much
    // as g, relatively, for g in (0, 1/4]): the windows are at most rel - 116.
    val cap = rel - 116
    if (cap < 20) {
        return null
    }
    // 1 - vers; for a g below about 2^-96 vers is 0 in 192 bits, and 1 - 2^-192 stands for 1
    val c = if ((vs[0] or vs[1] or vs[2]) == 0L) f3(-1L, -1L, -1L) else sub(f3Zero(), vs)
    return when (fn) {
        TRIG_PI_FUNCTION_SIN -> roundWords(sn, 192 + zs, 0, if (cap < 62) cap else 62, neg, rounding, ctxnull)
        TRIG_PI_FUNCTION_COS -> roundWords(c, 192, 0, if (cap < 72) cap else 72, neg, rounding, ctxnull)
        TRIG_PI_FUNCTION_TAN -> // sin / cos = 2 sin (1/(2 cos))
            roundWords(mul(sn, halfReciprocal(c)), 191 + zs, 0, if (cap < 62) cap else 62, neg, rounding, ctxnull)
        else -> { // cos / sin, sin normalized to [1/2, 1) by z
            val z = 64 - bitLen_u64(sn[2])
            roundWords(
                mul(c, halfReciprocal(fixedShiftLeft(sn, z))), 191 - z - zs, 0, if (cap < 62) cap else 62, neg, rounding, ctxnull,
            )
        }
    }
}

/**
 * c mod 10^k into out {low, high}, and whether c / 10^k, rounded down, is odd (the return
 * value): k from 1 to 34, c = (cHi:cLo) below 10^34 (the C's fixedFractionOfTen).
 */
internal fun fixedFractionOfTen(out: LongArray, cLo: Long, cHi: Long, k: Int): Boolean {
    val kt = if (k < 19) k else 19
    val t = fixedPowerOfTenLow(kt)
    val q = LongArray(2)
    unsignedDividePow10(q, cLo, cHi, kt)
    val r = cLo - q[0] * t // below t, so its low word is all of it
    if (k <= 19) {
        out[0] = r
        out[1] = 0L
        return (q[0] and 1L) != 0L
    }
    val q2 = udiv128Pow10(0L, q[0], k - 19) // q is below 10^15
    val m = q[0] - q2 * fixedPowerOfTenLow(k - 19)
    val lo = m * t
    val hi = umulHi_64_64x64(m, t)
    val sum = lo + r
    out[0] = sum
    out[1] = hi + (if (unsignedLT(sum, lo)) 1L else 0L)
    return (q2 and 1L) != 0L
}

// Ten-word numbers, least significant word first.

private fun tenWordsShiftLeft1(r: LongArray, a: LongArray) {
    for (i in 9 downTo 1) {
        r[i] = (a[i] shl 1) or (a[i - 1] ushr 63)
    }
    r[0] = a[0] shl 1
}

private fun tenWordsLess(a: LongArray, b: LongArray): Boolean {
    for (i in 9 downTo 0) {
        if (a[i] != b[i]) {
            return unsignedLT(a[i], b[i])
        }
    }
    return false
}

private fun tenWordsSubtract(r: LongArray, a: LongArray, b: LongArray) {
    var borrow = 0L
    for (i in 0 until 10) {
        val ai = a[i]
        val bi = b[i]
        val d = ai - bi
        val d2 = d - borrow
        borrow = (if (unsignedLT(ai, bi)) 1L else 0L) + (if (unsignedLT(d, borrow)) 1L else 0L)
        r[i] = d2
    }
}

/**
 * fn of pi g for g = G / (2^(512 + a) 10^k), G of ten words, whose error is below 2^(128 + a) of
 * its last places: G scaled by 10^-k as wordsDecimal does (FixedPointExpLog), its relative error
 * then 2^-250 more.
 */
private fun trigPiOfFraction(
    fn: Int, neg: Boolean, g: LongArray, a: Int, k: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    var top = 9
    while ((top >= 0) && (g[top] == 0L)) {
        top--
    }
    if (top < 0) {
        return null
    }
    val bits = 64 * top + bitLen_u64(g[top])
    if (bits < 256) {
        return null // too near a multiple of pi/2 for 192 bits
    }
    var rel = bits - 1 - 128 - a
    if (rel > 250) {
        rel = 250
    }
    val a4 = LongArray(4)
    wordsShiftRight(a4, 4, g, 10, bits - 256) // the top 256 bits, low by below 2^-255 of them
    if (k == 0) {
        return trigPiOfWords(fn, neg, a4, 4, 768 + a - bits, rel, rounding, ctxnull)
    }
    val j = (15 + k) shr 4
    val m = fixedPowerOfTenLow(16 * j - k)
    val t5 = LongArray(5)
    val o = LongArray(9)
    wordsMultiply(t5, 0, a4, 4, longArrayOf(m), 1)
    wordsMultiply(o, 0, t5, 5, FIXED_P10[j], 4)
    return trigPiOfWords(fn, neg, o, 9, FIXED_P10_SHIFT[j] + 768 + a - bits, rel, rounding, ctxnull)
}

/**
 * sin, cos or tan of x = (-1)^xneg c 10^q, |x| at least 10^-20 and, for q above 0, c 10^q below
 * 2^128: |x| / pi with 512 bits of 1/pi, its integer part split off exactly and its fraction
 * folded as fixedPointTrigPi's caller does, then the same kernels. The bits a fraction loses near
 * a multiple of pi/2 narrow the rounding window, so that a result it cannot decide goes to the
 * base-2 float kernel (base2FloatTrig) (the C's fixedPointTrig).
 */
internal fun fixedPointTrig(
    fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    // |x| / pi = c 10^q / pi = y / (2^512 10^k): y low by below X 2^-512 of a unit, below 2^128
    // last places.
    var xLo = cLo
    var xHi = cHi
    var i = q
    while (i > 0) {
        val t = fixedPowerOfTenLow(if (i < 19) i else 19)
        val lo = xLo * t
        xHi = umulHi_64_64x64(xLo, t) + xHi * t
        xLo = lo
        i -= 19
    }
    val k = if (q < 0) -q else 0
    val y = LongArray(10)
    wordsMultiply(y, 0, TRIG_INV_PI, 8, longArrayOf(xLo, xHi), 2)
    if (k > 34) { // |x| below 1/10: g = |x| / pi
        val kn = if (fn == TRIG_FUNCTION_SIN) TRIG_PI_FUNCTION_SIN else if (fn == TRIG_FUNCTION_COS) TRIG_PI_FUNCTION_COS else TRIG_PI_FUNCTION_TAN
        return trigPiOfFraction(kn, if (fn == TRIG_FUNCTION_COS) false else xneg, y, 0, k, rounding, ctxnull)
    }
    // |x| / pi = m + N / D, D = 10^k 2^512, m odd or even: the integer part of y, below 2^112,
    // split exactly by 10^k
    val odd: Boolean
    val ri = LongArray(2)
    if (k == 0) {
        odd = (y[8] and 1L) != 0L
    } else {
        odd = fixedFractionOfTen(ri, y[8], y[9], k)
    }
    val n = longArrayOf(y[0], y[1], y[2], y[3], y[4], y[5], y[6], y[7], ri[0], ri[1])
    val d = longArrayOf(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, fixedPowerOfTenLow(k), fixedPowerOfTenHigh(k))
    val n2 = LongArray(10)
    val n4 = LongArray(10)
    val g = LongArray(10)
    // sin pi (m + f) = (-1)^m sin pi f, cos likewise; tan has the period 1
    var neg = if (fn == TRIG_FUNCTION_SIN) (xneg != odd) else if (fn == TRIG_FUNCTION_COS) odd else xneg
    tenWordsShiftLeft1(n2, n)
    if (tenWordsLess(d, n2)) { // f above 1/2: sin pi (1 - f) = sin pi f, cos and tan change sign
        tenWordsSubtract(n, d, n)
        tenWordsShiftLeft1(n2, n)
        if (fn != TRIG_FUNCTION_SIN) {
            neg = !neg
        }
    }
    tenWordsShiftLeft1(n4, n2)
    val near = !tenWordsLess(d, n4) // f at most 1/4
    val kn = when (fn) {
        TRIG_FUNCTION_SIN -> if (near) TRIG_PI_FUNCTION_SIN else TRIG_PI_FUNCTION_COS
        TRIG_FUNCTION_COS -> if (near) TRIG_PI_FUNCTION_COS else TRIG_PI_FUNCTION_SIN
        else -> if (near) TRIG_PI_FUNCTION_TAN else TRIG_PI_FUNCTION_COT
    }
    if (near) {
        return trigPiOfFraction(kn, neg, n, 0, k, rounding, ctxnull)
    }
    tenWordsSubtract(g, d, n2) // 1/2 - f, times 2
    return trigPiOfFraction(kn, neg, g, 1, k, rounding, ctxnull)
}

/**
 * The same for |x| from 10^-20 to below 10^-3, in a 4-word binary floating point and a window of
 * 130 bits, for the short x whose series' first terms are exact in 34 digits and so leave the
 * result too near a rounding boundary for fixedPointTrig (the C's fixedPointTrigNearZero).
 */
internal fun fixedPointTrigNearZero(
    fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    // The series in x itself, each 4-word step within 2^-252 of it: R above 244, so the window
    // can be 130, as for the hyperbolic functions near 0. It must be that wide for a short x,
    // whose first terms can be exact in 34 digits: cos 1E-15 = 1 - 5E-31 + 4.2E-62.
    val x = W4.pow10(W4.of128(cLo, cHi), q)
    val x2 = W4.sqr(x)
    val v = when (fn) {
        TRIG_FUNCTION_SIN -> W4.mul(x, sinOverT(x2))
        TRIG_FUNCTION_COS -> cosSeries(x2)
        else -> W4.div(W4.mul(x, sinOverT(x2)), cosSeries(x2))
    }
    return roundValue(v, 0, 130, if (fn == TRIG_FUNCTION_COS) false else xneg, rounding, ctxnull)
}

// MARK: - The inverse functions: the angle of a point (x, y), from atan((2j + 1)/128) and one division.

// The terms of the arctangent series: for r below 2^-6.9 (the table's steps), 14 leave out below
// r^31/31 < 2^-216 of r; for t below 2^-11 (the small arguments), 9 leave out below t^20 < 2^-220.
private const val ATAN_TABLE_TERMS: Int = 14
private const val ATAN_SMALL_TERMS: Int = 9

/** atan r = r - r r^2 (1/3 - r^2/5 + ...), from r and r^2, low by below 4 last bits. */
private fun atanSeries(r: LongArray, r2: LongArray, terms: Int): LongArray {
    var p = TRIG_ODD_INV[terms]
    for (k in terms - 1 downTo 1) {
        p = sub(TRIG_ODD_INV[k], mul(r2, p))
    }
    return sub(r, mul(r, mul(r2, p)))
}

/**
 * c 10^q, c = (cHi:cLo) nonzero and q from -80 to 76, as m 2^(e - 192), m's top bit set: within
 * 2^-189 of it. m into the given array; returns e (the C's decimalToBinary).
 */
private fun decimalToBinary(cLo: Long, cHi: Long, q: Int, m: LongArray): Int {
    if (q < 0) { // c 10^q = p / 2^sh, p at least 2^255 (c at least 1, 10^q's words normalized)
        val p = LongArray(7)
        val sh = wordsDecimal(p, cLo, cHi, q)
        var top = 6
        while (p[top] == 0L) {
            top--
        }
        val bits = 64 * top + bitLen_u64(p[top])
        wordsShiftRight(m, 3, p, 7, bits - 192)
        return bits - sh
    }
    if ((q == 0) && (cHi == 0L) && (cLo == 1L)) { // 1, as atan's x
        m[0] = 0L
        m[1] = 0L
        m[2] = Long.MIN_VALUE
        return 1
    }
    val w = LongArray(9) // the value is w / 2^192: three zero words, then c 10^q
    val q1 = if (q < 38) q else 38
    wordsMultiply(w, 3, longArrayOf(cLo, cHi), 2, longArrayOf(fixedPowerOfTenLow(q1), fixedPowerOfTenHigh(q1)), 2)
    if (q > 38) {
        val u = longArrayOf(w[3], w[4], w[5], w[6])
        wordsMultiply(w, 3, u, 4, longArrayOf(fixedPowerOfTenLow(q - 38), fixedPowerOfTenHigh(q - 38)), 2)
    }
    var top = 8
    while (w[top] == 0L) {
        top--
    }
    val bits = 64 * top + bitLen_u64(w[top])
    wordsShiftRight(m, 3, w, 9, bits - 192)
    return bits - 192
}

/**
 * atan(y/x) for y/x from 2^-12 to 1 (and a little beyond, from a rounded y or x), x in [1/4, 1/2)
 * and y at most x, in 192 fraction bits: j from the doubles of y/x, c = (2j + 1)/128 and
 * atan(y/x) = atan c + atan r, r = (y - c x)/(x + c y), |r| at most 1/128 and a little.
 */
private fun atanOfTable(y: LongArray, x: LongArray): LongArray {
    val t = (unsignedToDouble(y[2]) + unsignedToDouble(y[1]) * TRIG_TWO_TO_MINUS_64) /
        (unsignedToDouble(x[2]) + unsignedToDouble(x[1]) * TRIG_TWO_TO_MINUS_64)
    var j = (t * 64).toInt()
    if (j > 63) {
        j = 63
    }
    val c = f3(0L, 0L, (2L * j + 1) shl 57)
    var num = sub(y, mul(c, x))
    val below = isTopBitSet(num) // y/x below c
    if (below) {
        num = sub(f3Zero(), num)
    }
    var den = add(x, mul(c, y)) // in [1/4, 1)
    var s = 1
    if (!isTopBitSet(den)) {
        den = fixedShiftLeft1(den)
        s = 2
    }
    val r = fixedShiftLeft(mul(num, halfReciprocal(den)), s)
    val a = atanSeries(r, sqr(r), ATAN_TABLE_TERMS)
    return if (below) sub(TRIG_ATAN_MID[j], a) else add(TRIG_ATAN_MID[j], a)
}

/** The top 192 bits of 1/pi, low by below 1 (the C's TRIG_INV_PI + 5). */
private val TRIG_INV_PI_192: LongArray = TRIG_INV_PI.copyOfRange(5, 8)

/**
 * The angle of the point (x, y) or, if left, (-x, y), x = xm 2^(ex - 192) and y = ym 2^(ey - 192)
 * above 0, xm and ym with their top bits set, each within 2^-186 of it; in radians, or divided by
 * pi if pi; times 10^e10, with the sign neg, rounded.
 */
private fun angleRound(
    pi: Boolean, neg: Boolean, left: Boolean, ym0: LongArray, ey0: Int, xm0: LongArray, ex0: Int, e10: Int,
    rounding: Int, ctxnull: Context?,
): Decimal128? {
    var ym = ym0
    var ey = ey0
    var xm = xm0
    var ex = ex0
    val swap = (ey > ex) || ((ey == ex) && (unsignedLT(xm[2], ym[2]) || ((ym[2] == xm[2]) && (unsignedLT(xm[1], ym[1]) ||
        ((ym[1] == xm[1]) && unsignedLT(xm[0], ym[0]))))))
    if (swap) { // the angle is pi/2 less atan(x/y)
        val tm = ym
        ym = xm
        xm = tm
        val te = ey
        ey = ex
        ex = te
    }
    val d = ey - ex // y/x below 2^(d + 1)
    val zt: Int
    val phi: LongArray // atan(y/x) = phi 2^-(192 + zt)
    if (d <= -12) { // below 2^-11: the series alone, on y/x normalized
        var t = mul(ym, halfReciprocal(xm)) // ym / (2 xm) in (1/4, 1)
        val s = if (isTopBitSet(t)) 0 else 1
        t = fixedShiftLeft(t, s)
        zt = s - d - 1 // y/x = t 2^-zt, zt at least 11
        phi = atanSeries(t, fixedShiftRight(sqr(t), 2 * zt), ATAN_SMALL_TERMS)
    } else {
        phi = atanOfTable(fixedShiftRight(ym, 1 - d), fixedShiftRight(xm, 1))
        zt = 0
    }
    var v: LongArray
    val sh: Int
    if (!swap && !left) {
        v = phi
        sh = 192 + zt
    } else { // 190 fraction bits: TRIG_PI_OVER_4 is pi in them
        val pi190 = TRIG_PI_OVER_4
        val p = fixedShiftRight(phi, zt + 2)
        v = if (swap) sub(fixedShiftRight(pi190, 1), p) else p
        if (left) {
            v = sub(pi190, v)
        }
        sh = 190
    }
    if (pi) {
        v = mul(v, TRIG_INV_PI_192) // 1/pi in 192 bits, low by below 1
    }
    // Error. y/x is within 2^-185 of it (each part within 2^-186), and atan changes relatively less
    // than its argument; the series and the reductions add below 8 last bits of 2^-192 and of the
    // table value, and phi is at least atan 2^-12 on the table: phi is within 2^-172.9 of it. After
    // a subtraction from pi/2 or pi, at least pi/4, below 2^-185; the product by 1/pi adds 2^-189:
    // R is at least 172, and the window, R - 114, 56 leaves a margin.
    return roundWords(v, sh, e10, 56, neg, rounding, ctxnull)
}

/**
 * The angle of the point (xc, yc 10^q) or, if left, (-xc, yc 10^q), yc and xc nonzero, in radians
 * or, if pi, in half-revolutions, times 10^e10, with the sign neg. q from -73 to 73 (the C's
 * fixedPointAngle).
 */
internal fun fixedPointAngle(
    pi: Boolean, neg: Boolean, left: Boolean, ycLo: Long, ycHi: Long, xcLo: Long, xcHi: Long, q: Int, e10: Int,
    rounding: Int, ctxnull: Context?,
): Decimal128? {
    val ym = LongArray(3)
    val xm = LongArray(3)
    val ey = decimalToBinary(ycLo, ycHi, q, ym)
    val ex = decimalToBinary(xcLo, xcHi, 0, xm)
    return angleRound(pi, neg, left, ym, ey, xm, ex, e10, rounding, ctxnull)
}

/**
 * 1/(2 sqrt v) for v in [1/4, 1), in (1/2, 1]: two Newton steps from a double, 53 -> 106 -> 212
 * bits, s += 2 s (1/4 - v s^2). Within 4 last bits.
 */
private fun halfRootReciprocal(v: LongArray): LongArray {
    val y = 0.5 / sqrt(unsignedToDouble(v[2]) * TRIG_TWO_TO_MINUS_64 + unsignedToDouble(v[1]) * TRIG_TWO_TO_MINUS_128)
    var s = f3(0L, 0L, if (y >= 1) -1L else doubleToUnsigned(y * TRIG_TWO_TO_64))
    val quarter = f3(0L, 0L, 1L shl 62)
    for (i in 0 until 2) {
        val e = sub(mul(v, sqr(s)), quarter) // v s^2 - 1/4, small
        s = if (isTopBitSet(e)) {
            add(s, fixedShiftLeft1(mul(s, sub(f3Zero(), e))))
        } else {
            sub(s, fixedShiftLeft1(mul(s, e)))
        }
    }
    return s
}

/**
 * asin (or acos, if acos) of a = (-1)^neg c 10^q, |a| from 10^-74 to below 1, in radians or, if
 * pi, in half-revolutions (the C's fixedPointArcSinCos).
 */
internal fun fixedPointArcSinCos(
    acos: Boolean, pi: Boolean, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val am = LongArray(3)
    val ea = decimalToBinary(cLo, cHi, q, am)
    // 1 - a^2 = vm 2^(ev - 192)
    var vm: LongArray
    var ev: Int
    if (q + digitLen_u128(cLo, cHi) == 0) { // a from 1/10 to 1: (1 - a)(1 + a), 1 - a exact
        val oneLo = fixedPowerOfTenLow(-q)
        val oneHi = fixedPowerOfTenHigh(-q)
        val um = LongArray(3)
        val wm = LongArray(3)
        val eu = decimalToBinary(oneLo - cLo, oneHi - cHi - (if (unsignedLT(oneLo, cLo)) 1L else 0L), q, um)
        val sumLo = oneLo + cLo
        val ew = decimalToBinary(sumLo, oneHi + cHi + (if (unsignedLT(sumLo, oneLo)) 1L else 0L), q, wm)
        vm = mul(um, wm)
        ev = eu + ew
        if (!isTopBitSet(vm)) {
            vm = fixedShiftLeft1(vm)
            ev--
        }
    } else { // a below 1/10, a^2 below 1/100; for an a below about 2^-96, a^2 is 0 in 192 bits,
        // and 1 - 2^-192 stands for 1
        val a2 = fixedShiftRight(sqr(am), -2 * ea)
        vm = if ((a2[0] or a2[1] or a2[2]) == 0L) f3(-1L, -1L, -1L) else sub(f3Zero(), a2)
        ev = 0
    }
    // its root, rm 2^(er - 192): v in [1/4, 1) times 2^(an even power)
    if ((ev and 1) != 0) {
        vm = fixedShiftRight(vm, 1)
        ev++
    }
    var rm = fixedShiftLeft1(mul(vm, halfRootReciprocal(vm))) // 2 v / (2 sqrt v), in [1/2, 1)
    var er = ev / 2
    if (!isTopBitSet(rm)) { // only for a v of 1/4 less its last bits
        rm = fixedShiftLeft1(rm)
        er--
    }
    // asin a = atan2(a, root), acos a = atan2(root, a)
    if (acos) {
        return angleRound(pi, false, neg, rm, er, am, ea, 0, rounding, ctxnull)
    }
    return angleRound(pi, neg, false, am, ea, rm, er, 0, rounding, ctxnull)
}

/**
 * asin (if asin) or atan of t = (yc / xc) 10^q, |t| from 10^-41 to below 10^-3, with the sign
 * neg, in a 4-word binary floating point and a window of 130 bits, for the short t that leave the
 * result too near a rounding boundary for fixedPointAngle and fixedPointArcSinCos (the C's
 * fixedPointArcNearZero).
 */
internal fun fixedPointArcNearZero(
    asin: Boolean, neg: Boolean, ycLo: Long, ycHi: Long, xcLo: Long, xcHi: Long, q: Int, rounding: Int,
    ctxnull: Context?,
): Decimal128? {
    // As fixedPointTrigNearZero: the series in t = y/x itself, for a short t whose first terms can
    // be exact in 34 digits (asin 6E-16 = 6E-16 + 3.6E-47 + ...). t below 10^-3: 13 terms leave out
    // below t^28 < 2^-279 of it; each 4-word step is within 2^-252, so R is above 244 and the window
    // 130.
    val t = W4.div(W4.pow10(W4.of128(ycLo, ycHi), q), W4.of128(xcLo, xcHi))
    val t2 = W4.sqr(t)
    val one = W4.of(1)
    var s: Base2Float
    if (asin) { // asin t = t (1 + t^2/6 (1 + 9 t^2/20 (1 + ...))), the ratios (2k - 1)^2 / (2k (2k + 1))
        s = one
        for (k in 13L downTo 1L) {
            s = W4.add(one, W4.divw(W4.mulw(W4.mul(t2, s), (2 * k - 1) * (2 * k - 1)), (2 * k) * (2 * k + 1)))
        }
    } else { // atan t = t (1 - t^2/3 + t^4/5 - ...)
        s = W4.divw(one, 27L)
        for (k in 12L downTo 0L) {
            s = W4.sub(W4.divw(one, 2 * k + 1), W4.mul(t2, s))
        }
    }
    return roundValue(W4.mul(t, s), 0, 130, neg, rounding, ctxnull)
}
