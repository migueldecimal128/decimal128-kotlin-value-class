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

// The half-revolution kernels in fixed point: sin and cos of pi g from a table of step 1/1024 and
// short series in 192 bits; for g below 2^-12 the series alone, on pi g normalized; tan and cot
// as sin times a Newton reciprocal of cos, and the reverse. The inverse functions: the angle of a
// point (x, y) from a table of atan((2j + 1)/128), j from 0 to 63, one division and a short
// series; for y/x below 2^-11 the series alone; asin and acos through the root of 1 - a^2 by a
// Newton reciprocal root. Like FixedPointHyperbolic's functions, each returns the correctly
// rounded result, with its flags in ctxnull, when its error bound decides the rounding, and null,
// with no result and no flags, when it does not; the caller then takes the base-2 float kernel
// (base2FloatTrigPi, base2FloatTrig, base2FloatAngle). A port of decimal128-c's
// FixedPointTrig.c.
//
// In Kotlin: a three-word fraction (the C's Fixed192) is a LongArray(3), and the helpers here return a
// new one; no helper writes into its operands or into a table.

/** The word count of the floating point here, the C's BN. */
private const val BN: Int = 4

/** 2^-64, 2^-128 and 2^64, the C's 0x1p-64, 0x1p-128 and 0x1p64. */
private val TWO_TO_MINUS_64: Double = Double.fromBits((1023L - 64L) shl 52)
private val TWO_TO_MINUS_128: Double = Double.fromBits((1023L - 128L) shl 52)
private val TWO_TO_64: Double = Double.fromBits((1023L + 64L) shl 52)

/** 1/pi in 192 bits, low by below 1: the top three words of TRIG_INV_PI (the C's TRIG_INV_PI + 5). */
private val TRIG_INV_PI_192: LongArray = TRIG_INV_PI.copyOfRange(5, 8)

private val FIXED_ZERO: LongArray = longArrayOf(0L, 0L, 0L)
private val FIXED_ALMOST_ONE: LongArray = longArrayOf(-1L, -1L, -1L)

/** The high 192 bits of a * b (the C's mul_fixed192). */
private fun mul_fixed192(a: LongArray, b: LongArray): LongArray {
    val r = LongArray(3)
    mul_fixed192(r, a, b)
    return r
}

/** The high 192 bits of a * a (the C's sqr_fixed192). */
private fun sqr_fixed192(a: LongArray): LongArray {
    val r = LongArray(3)
    sqr_fixed192(r, a)
    return r
}

/** a + b, modulo 2^192 (the C's add_fixed192, its carry dropped). */
private fun add_fixed192(a: LongArray, b: LongArray): LongArray {
    val r = LongArray(3)
    add_fixed192(r, a, b)
    return r
}

/** a - b, modulo 2^192 (the C's sub_fixed192). */
private fun sub_fixed192(a: LongArray, b: LongArray): LongArray {
    val r = LongArray(3)
    sub_fixed192(r, a, b)
    return r
}

/**
 * v times 10^e10, v at least 10^-42 and below 2^128, rounded, its relative error being below
 * 2^-(window + 114) (a 34-digit value is below 2^113 units).
 */
private fun roundValue(
    v: Base2Float, e10: Int, window: Int, neg: Boolean, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val m = longArrayOf(0L, v.w[0], v.w[1], v.w[2], v.w[3]) // v = m / 2^(320 - v.e)
    val guess = floorToInt((v.e.toDouble() - 1) * 0.30102999566398120)
    val r = fixedDecimal(m, 5, 320 - v.e, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33 + e10, rounding, ctxnull)
}

/** sin t / t = 1 - t^2/3! + t^4/5! - ..., for t below 2^-9.9: ten terms leave out less than 2^-250. */
private fun sinOverT(t2: Base2Float): Base2Float {
    val one = Base2Float.of(BN, 1)
    var s = one
    for (n in 10L downTo 1L) {
        s = one.sub(t2.mul(s).divw((2 * n) * (2 * n + 1)))
    }
    return s
}

/** cos t = 1 - t^2/2! + t^4/4! - ... */
private fun cosSeries(t2: Base2Float): Base2Float {
    val one = Base2Float.of(BN, 1)
    var s = one
    for (n in 10L downTo 1L) {
        s = one.sub(t2.mul(s).divw((2 * n - 1) * (2 * n)))
    }
    return s
}

/** The 192-bit fraction a shifted left by 2, its top 2 bits being 0. */
private fun shl2_fixed192(a: LongArray): LongArray {
    return longArrayOf(a[0] shl 2, (a[1] shl 2) or (a[0] ushr 62), (a[2] shl 2) or (a[1] ushr 62))
}

private fun shl1_fixed192(a: LongArray): LongArray {
    return longArrayOf(a[0] shl 1, (a[1] shl 1) or (a[0] ushr 63), (a[2] shl 1) or (a[1] ushr 63))
}

/** a shifted left by z, 0 <= z < 64, its top z bits being 0. */
private fun shl_fixed192(a: LongArray, z: Int): LongArray {
    if (z == 0) {
        return a
    }
    return longArrayOf(a[0] shl z, (a[1] shl z) or (a[0] ushr (64 - z)), (a[2] shl z) or (a[1] ushr (64 - z)))
}

/** a[0 ..< na] >> s, its low three words. */
private fun ofU64ArrayShifted_fixed192(a: LongArray, na: Int, s: Int): LongArray {
    val r = LongArray(3)
    shr_u64Array(r, 3, a, na, s)
    return r
}

/** a shifted right by s, s at least 0 (the C's shr_fixed192). */
private fun shr_fixed192(a: LongArray, s: Int): LongArray {
    val r = LongArray(3)
    shr_u64Array(r, 3, a, 3, s)
    return r
}

private fun isZero_fixed192(a: LongArray): Boolean {
    return (a[0] or a[1] or a[2]) == 0L
}

/**
 * 1/(2d) for d in [0.5, 1), in (0.5, 1): two Newton steps from a double, 53 -> 106 -> 212 bits.
 * Each step is at most the true value (1/d (1 - (1 - dY)^2)), and the products are low, so Y never
 * passes 1. The result is low by below 4 last bits.
 */
private fun halfReciprocal(d: LongArray): LongArray {
    val y = 0.5 / (unsignedToDouble(d[2]) * TWO_TO_MINUS_64 + unsignedToDouble(d[1]) * TWO_TO_MINUS_128)
    var r = longArrayOf(0L, 0L, if (y >= 1) -1L else (y * TWO_TO_64).toULong().toLong())
    val half = longArrayOf(0L, 0L, Long.MIN_VALUE)
    for (i in 0 until 2) { // r += 2 r (1/2 - d r)
        val p = mul_fixed192(d, r)
        r = if (p[2] < 0L) {
            sub_fixed192(r, shl1_fixed192(mul_fixed192(r, sub_fixed192(p, half))))
        } else {
            add_fixed192(r, shl1_fixed192(mul_fixed192(r, sub_fixed192(half, p))))
        }
    }
    return r
}

/**
 * From s2 = s^2, below 2^-16.7: p = 1/3! - s^2/5! + ... + s^14/17! and q = 1/2! - s^2/4! + ... +
 * s^14/16!, so that sin s = s - s s^2 p and vers s = 1 - cos s = s^2 q. They leave out s^19/19! and
 * s^18/18!, below 2^-215 and 2^-202, and are low by below 4 last bits. Returns p; q goes into qOut.
 */
private fun sinVersSeries(qOut: LongArray, s2: LongArray): LongArray {
    var p = FIXED_FACT[17]
    var q = FIXED_FACT[16]
    for (i in 15 downTo 3 step 2) {
        p = sub_fixed192(FIXED_FACT[i], mul_fixed192(s2, p))
    }
    for (i in 14 downTo 2 step 2) {
        q = sub_fixed192(FIXED_FACT[i], mul_fixed192(s2, q))
    }
    q.copyInto(qOut)
    return p
}

/**
 * The rotation by an angle A of the table: from sin s and vers s = 1 - cos s to sin(A + s) and
 * vers(A + s), with sin A and vers A from the table, in place in sn and vs.
 *   sin(A + s) = sin A - sin A vers s + sin s - vers A sin s
 *   vers(A + s) = vers A + vers s - vers A vers s + sin A sin s
 * Every term is in [0, 1), and the sums are too; Fixed192 arithmetic wraps, so the order is free.
 */
private fun rotate(sinA: LongArray, versA: LongArray, sn: LongArray, vs: LongArray) {
    val s = add_fixed192(sub_fixed192(sinA, mul_fixed192(sinA, vs)), sub_fixed192(sn, mul_fixed192(versA, sn)))
    val v = add_fixed192(sub_fixed192(add_fixed192(versA, vs), mul_fixed192(versA, vs)), mul_fixed192(sinA, sn))
    s.copyInto(sn)
    v.copyInto(vs)
}

/**
 * m / 2^sh times 10^e10, m three words, rounded: sh at least 0 is made at least 192 by three words
 * below m. A negative sh (from a large tan or cot) leaves m / 2^sh a whole number, with no fraction
 * bits to round by: fixedDecimal, which cannot take that shift, would decline it, below 10^34 as
 * within any window of 0 and above it as more than 34 digits. It is declined here.
 */
private fun roundWords(
    m: LongArray, sh: Int, e10: Int, window: Int, neg: Boolean, rounding: Int, ctxnull: Context?,
): Decimal128? {
    if (sh < 0) {
        return null
    }
    val w = longArrayOf(0L, 0L, 0L, m[0], m[1], m[2])
    val top = if (m[2] != 0L) {
        128 + bitLen_u64(m[2])
    } else if (m[1] != 0L) {
        64 + bitLen_u64(m[1])
    } else {
        bitLen_u64(m[0])
    }
    val guess = floorToInt((top - sh - 1).toDouble() * 0.30102999566398120)
    val r = fixedDecimal(w, 6, sh + 192, guess, window) ?: return null
    return roundFixed(neg, r.zLo, r.zHi, r.aboveHalf, r.firstDigit - 33 + e10, rounding, ctxnull)
}

/** fn of pi g for the g that base2FloatTrigPi takes: for cos, at least 10^-18 (the C's fixedPointTrigPi). */
internal fun fixedPointTrigPi(
    fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, a: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val sci = digitLen_u128(nLo, nHi) - k // g is below 10^sci
    if (sci <= -40) { // the series' second term is below 10^-79 of the first
        if ((fn != TRIG_PI_FUNCTION_SIN) && (fn != TRIG_PI_FUNCTION_TAN)) { // not taken: see the caller
            return null
        }
        // pi n / 2^a / 100, times 10^(2 - k), below 10^33 for fixedDecimal: sin a little below,
        // tan a little above
        val v = Base2Float.load(BN, BASE2_FLOAT_PI, 2).mul(Base2Float.of128(BN, nLo, nHi)).scale(-a).divPow10w(2)
        return roundValue(v, 2 - k, 130, neg, rounding, ctxnull)
    }
    val o = LongArray(7)
    val sh = ofDecimal_u64Array(o, nLo, nHi, -k) + a // g = o / 2^sh, o at least 2^255
    return trigPiOfU64Array(fn, neg, o, 7, sh, 250, rounding, ctxnull)
}

/**
 * fn of pi g, g = o / 2^sh in (0, 1/4], o of no words (at most 10) and at least 2^255, its relative
 * error below 2^-rel.
 */
private fun trigPiOfU64Array(
    fn: Int, neg: Boolean, o: LongArray, no: Int, sh: Int, rel: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    // sin pi g = sn / 2^(192 + zs), vers pi g = vs / 2^192
    val sn: LongArray
    val vs: LongArray
    val zs: Int
    val q = LongArray(3)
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
        val gw = ofU64ArrayShifted_fixed192(o, no, bits - 192) // G's 192 bits, low by below 1
        val t = mul_fixed192(TRIG_PI_OVER_4, gw)
        val tt = sqr_fixed192(t) // t^2 = tt 2^(4 - 2 zg), 2 zg - 4 at least 22
        val t2 = shr_fixed192(tt, 2 * zg - 4)
        val p = sinVersSeries(q, t2)
        sn = sub_fixed192(t, mul_fixed192(t, mul_fixed192(t2, p)))
        vs = mul_fixed192(t2, q)
        zs = zg - 2
    } else {
        // g = j/1024 + h, h below 2^-10, and s = pi h below 2^-8.3
        val f = LongArray(4)
        shr_u64Array(f, 4, o, no, sh - 256) // g's 256 fraction bits
        val j = (f[3] ushr 54).toInt()
        val h = longArrayOf(f[1], f[2], f[3] and ((1L shl 54) - 1))
        val s = mul_fixed192(TRIG_PI_OVER_4, shl2_fixed192(h))
        val s2 = sqr_fixed192(s)
        val p = sinVersSeries(q, s2)
        sn = sub_fixed192(s, mul_fixed192(s, mul_fixed192(s2, p)))
        vs = mul_fixed192(s2, q)
        rotate(TRIG_SIN[j], TRIG_VERS[j], sn, vs)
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
    val c = if (isZero_fixed192(vs)) FIXED_ALMOST_ONE else sub_fixed192(FIXED_ZERO, vs)
    return when (fn) {
        TRIG_PI_FUNCTION_SIN -> roundWords(sn, 192 + zs, 0, if (cap < 62) cap else 62, neg, rounding, ctxnull)
        TRIG_PI_FUNCTION_COS -> roundWords(c, 192, 0, if (cap < 72) cap else 72, neg, rounding, ctxnull)
        TRIG_PI_FUNCTION_TAN -> // sin / cos = 2 sin (1/(2 cos))
            roundWords(
                mul_fixed192(sn, halfReciprocal(c)), 191 + zs, 0, if (cap < 62) cap else 62, neg, rounding, ctxnull,
            )
        else -> { // cos / sin, sin normalized to [1/2, 1) by z
            val z = 64 - bitLen_u64(sn[2])
            roundWords(
                mul_fixed192(c, halfReciprocal(shl_fixed192(sn, z))), 191 - z - zs, 0, if (cap < 62) cap else 62, neg,
                rounding, ctxnull,
            )
        }
    }
}

/**
 * c mod 10^k into out {low, high}, and whether c / 10^k, rounded down, is odd: k from 1 to 34, c
 * below 10^34 (the C's fixedFractionOfTen).
 */
internal fun fixedFractionOfTen(out: LongArray, cLo: Long, cHi: Long, k: Int): Boolean {
    val kt = if (k < 19) k else 19
    val t = powerOfTen128Lo(kt)
    val q = LongArray(2)
    divPow10_q128r64_128(q, cLo, cHi, kt)
    val r = cLo - q[0] * t // below t, so its low word is all of it
    if (k <= 19) {
        out[0] = r
        out[1] = 0L
        return (q[0] and 1L) != 0L
    }
    val q2 = udiv128Pow10(0L, q[0], k - 19) // q is below 10^15
    val a = q[0] - q2 * powerOfTen128Lo(k - 19)
    val lo = a * t
    val hi = umulHi_64_64x64(a, t)
    val s = lo + r
    out[0] = s
    out[1] = hi + (if (unsignedLT(s, r)) 1L else 0L)
    return (q2 and 1L) != 0L
}

// Ten-word numbers, least significant word first.

private fun shl1_640(r: LongArray, a: LongArray) {
    for (i in 9 downTo 1) {
        r[i] = (a[i] shl 1) or (a[i - 1] ushr 63)
    }
    r[0] = a[0] shl 1
}

private fun lt_640(a: LongArray, b: LongArray): Boolean {
    for (i in 9 downTo 0) {
        if (a[i] != b[i]) {
            return unsignedLT(a[i], b[i])
        }
    }
    return false
}

private fun sub_640(r: LongArray, a: LongArray, b: LongArray) {
    var borrow = 0L
    for (i in 0 until 10) {
        val d = a[i] - b[i] - borrow
        borrow = ((a[i].inv() and b[i]) or ((a[i] xor b[i]).inv() and d)) ushr 63
        r[i] = d
    }
}

/**
 * fn of pi g for g = G / (2^(512 + a) 10^k), G of ten words, whose error is below 2^(128 + a) of
 * its last places: G scaled by 10^-k as ofDecimal_u64Array does (FixedPointExpLog), its relative error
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
    if (bits < 256) { // too near a multiple of pi/2 for 192 bits
        return null
    }
    var rel = bits - 1 - 128 - a
    if (rel > 250) {
        rel = 250
    }
    val a4 = LongArray(4)
    shr_u64Array(a4, 4, g, 10, bits - 256) // the top 256 bits, low by below 2^-255 of them
    if (k == 0) {
        return trigPiOfU64Array(fn, neg, a4, 4, 768 + a - bits, rel, rounding, ctxnull)
    }
    val j = (15 + k) shr 4
    val m = powerOfTen128Lo(16 * j - k)
    val t5 = LongArray(5)
    mul_u64Array(t5, 0, a4, 4, longArrayOf(m), 1)
    val o = LongArray(9)
    mul_u64Array(o, 0, t5, 5, FIXED_P10[j], 4)
    return trigPiOfU64Array(fn, neg, o, 9, FIXED_P10_SHIFT[j] + 768 + a - bits, rel, rounding, ctxnull)
}

/**
 * sin, cos or tan of x = (-1)^xneg c 10^q, |x| at least 10^-20 and, for q above 0, c 10^q below
 * 2^128: |x| / pi with 512 bits of 1/pi, its integer part split off exactly and its fraction folded
 * as fixedPointTrigPi's caller does, then the same kernels. The bits a fraction loses near a
 * multiple of pi/2 narrow the rounding window, so that a result it cannot decide goes to the base-2
 * float kernel (base2FloatTrig) (the C's fixedPointTrig).
 */
internal fun fixedPointTrig(
    fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    // |x| / pi = c 10^q / pi = y / (2^512 10^k): y low by below X 2^-512 of a unit, below 2^128 last
    // places.
    var xLo = cLo
    var xHi = cHi
    var i = q
    while (i > 0) {
        val t = powerOfTen128Lo(if (i < 19) i else 19)
        val hi = umulHi_64_64x64(xLo, t) + xHi * t
        xLo *= t
        xHi = hi
        i -= 19
    }
    val k = if (q < 0) -q else 0
    val y = LongArray(10)
    mul_u64Array(y, 0, TRIG_INV_PI, 8, longArrayOf(xLo, xHi), 2)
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
    val d = longArrayOf(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, powerOfTen128Lo(k), powerOfTen128Hi(k))
    // sin pi (m + f) = (-1)^m sin pi f, cos likewise; tan has the period 1
    var neg = if (fn == TRIG_FUNCTION_SIN) (xneg != odd) else if (fn == TRIG_FUNCTION_COS) odd else xneg
    val n2 = LongArray(10)
    val n4 = LongArray(10)
    val g = LongArray(10)
    shl1_640(n2, n)
    if (lt_640(d, n2)) { // f above 1/2: sin pi (1 - f) = sin pi f, cos and tan change sign
        sub_640(n, d, n)
        shl1_640(n2, n)
        if (fn != TRIG_FUNCTION_SIN) {
            neg = !neg
        }
    }
    shl1_640(n4, n2)
    val near = !lt_640(d, n4) // f at most 1/4
    val kn = when (fn) {
        TRIG_FUNCTION_SIN -> if (near) TRIG_PI_FUNCTION_SIN else TRIG_PI_FUNCTION_COS
        TRIG_FUNCTION_COS -> if (near) TRIG_PI_FUNCTION_COS else TRIG_PI_FUNCTION_SIN
        else -> if (near) TRIG_PI_FUNCTION_TAN else TRIG_PI_FUNCTION_COT
    }
    if (near) {
        return trigPiOfFraction(kn, neg, n, 0, k, rounding, ctxnull)
    }
    sub_640(g, d, n2) // 1/2 - f, times 2
    return trigPiOfFraction(kn, neg, g, 1, k, rounding, ctxnull)
}

/**
 * The same for |x| from 10^-20 to below 10^-3, in a 4-word binary floating point and a window
 * of 130 bits, for the short x whose series' first terms are exact in 34 digits and so leave the
 * result too near a rounding boundary for fixedPointTrig (the C's fixedPointTrigNearZero).
 */
internal fun fixedPointTrigNearZero(
    fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    // The series in x itself, each 4-word step within 2^-252 of it: R above 244, so the window
    // can be 130, as for the hyperbolic functions near 0. It must be that wide for a short x,
    // whose first terms can be exact in 34 digits: cos 1E-15 = 1 - 5E-31 + 4.2E-62.
    val x = Base2Float.of128(BN, cLo, cHi).pow10(q)
    val x2 = x.sqr()
    val v = when (fn) {
        TRIG_FUNCTION_SIN -> x.mul(sinOverT(x2))
        TRIG_FUNCTION_COS -> cosSeries(x2)
        else -> x.mul(sinOverT(x2)).div(cosSeries(x2))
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
        p = sub_fixed192(TRIG_ODD_INV[k], mul_fixed192(r2, p))
    }
    return sub_fixed192(r, mul_fixed192(r, mul_fixed192(r2, p)))
}

/**
 * c 10^q, c nonzero and q from -80 to 76, as m 2^(e - 192), m's top bit set: within 2^-189 of it.
 * Writes m and returns e (the C's decimalToBinary).
 */
private fun decimalToBinary(m: LongArray, cLo: Long, cHi: Long, q: Int): Int {
    if (q < 0) { // c 10^q = p / 2^sh, p at least 2^255 (c at least 1, 10^q's words normalized)
        val p = LongArray(7)
        val sh = ofDecimal_u64Array(p, cLo, cHi, q)
        var top = 6
        while (p[top] == 0L) {
            top--
        }
        val bits = 64 * top + bitLen_u64(p[top])
        shr_u64Array(m, 3, p, 7, bits - 192)
        return bits - sh
    }
    if ((q == 0) && (cHi == 0L) && (cLo == 1L)) { // 1, as atan's x
        m[0] = 0L
        m[1] = 0L
        m[2] = Long.MIN_VALUE
        return 1
    }
    val w = LongArray(9) // the value is w / 2^192: three zero words, then c 10^q
    val tq = if (q < 38) q else 38
    mul_u64Array(w, 3, longArrayOf(cLo, cHi), 2, longArrayOf(powerOfTen128Lo(tq), powerOfTen128Hi(tq)), 2)
    if (q > 38) {
        val u = longArrayOf(w[3], w[4], w[5], w[6])
        mul_u64Array(w, 3, u, 4, longArrayOf(powerOfTen128Lo(q - 38), powerOfTen128Hi(q - 38)), 2)
    }
    var top = 8
    while (w[top] == 0L) {
        top--
    }
    val bits = 64 * top + bitLen_u64(w[top])
    shr_u64Array(m, 3, w, 9, bits - 192)
    return bits - 192
}

/**
 * atan(y/x) for y/x from 2^-12 to 1 (and a little beyond, from a rounded y or x), x in [1/4, 1/2)
 * and y at most x, in 192 fraction bits: j from the doubles of y/x, c = (2j + 1)/128 and
 * atan(y/x) = atan c + atan r, r = (y - c x)/(x + c y), |r| at most 1/128 and a little.
 */
private fun atanOfTable(y: LongArray, x: LongArray): LongArray {
    val t = (unsignedToDouble(y[2]) + unsignedToDouble(y[1]) * TWO_TO_MINUS_64) /
        (unsignedToDouble(x[2]) + unsignedToDouble(x[1]) * TWO_TO_MINUS_64)
    var j = (t * 64).toInt()
    if (j > 63) {
        j = 63
    }
    val c = longArrayOf(0L, 0L, (2L * j + 1) shl 57)
    var num = sub_fixed192(y, mul_fixed192(c, x))
    val below = num[2] < 0L // y/x below c
    if (below) {
        num = sub_fixed192(FIXED_ZERO, num)
    }
    var den = add_fixed192(x, mul_fixed192(c, y)) // in [1/4, 1)
    var s = 1
    if (den[2] >= 0L) {
        den = shl1_fixed192(den)
        s = 2
    }
    val r = shl_fixed192(mul_fixed192(num, halfReciprocal(den)), s)
    val a = atanSeries(r, sqr_fixed192(r), ATAN_TABLE_TERMS)
    return if (below) sub_fixed192(TRIG_ATAN_MID[j], a) else add_fixed192(TRIG_ATAN_MID[j], a)
}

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
    val swap = (ey > ex) || ((ey == ex) && (unsignedLT(xm[2], ym[2]) || ((ym[2] == xm[2]) &&
        (unsignedLT(xm[1], ym[1]) || ((ym[1] == xm[1]) && unsignedLT(xm[0], ym[0]))))))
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
        var t = mul_fixed192(ym, halfReciprocal(xm)) // ym / (2 xm) in (1/4, 1)
        val s = if (t[2] < 0L) 0 else 1
        t = shl_fixed192(t, s)
        zt = s - d - 1 // y/x = t 2^-zt, zt at least 11
        phi = atanSeries(t, shr_fixed192(sqr_fixed192(t), 2 * zt), ATAN_SMALL_TERMS)
    } else {
        phi = atanOfTable(shr_fixed192(ym, 1 - d), shr_fixed192(xm, 1))
        zt = 0
    }
    var v: LongArray
    val sh: Int
    if (!swap && !left) {
        v = phi
        sh = 192 + zt
    } else { // 190 fraction bits: TRIG_PI_OVER_4 is pi in them
        val pi190 = TRIG_PI_OVER_4
        val p = shr_fixed192(phi, zt + 2)
        v = if (swap) sub_fixed192(shr_fixed192(pi190, 1), p) else p
        if (left) {
            v = sub_fixed192(pi190, v)
        }
        sh = 190
    }
    if (pi) { // 1/pi in 192 bits, low by below 1
        v = mul_fixed192(v, TRIG_INV_PI_192)
    }
    // Error. y/x is within 2^-185 of it (each part within 2^-186), and atan changes relatively less
    // than its argument; the series and the reductions add below 8 last bits of 2^-192 and of the
    // table value, and phi is at least atan 2^-12 on the table: phi is within 2^-172.9 of it. After
    // a subtraction from pi/2 or pi, at least pi/4, below 2^-185; the product by 1/pi adds 2^-189:
    // R is at least 172, and the window, R - 114, 56 leaves a margin.
    return roundWords(v, sh, e10, 56, neg, rounding, ctxnull)
}

/**
 * The angle of the point (xc, yc 10^q) or, if left, (-xc, yc 10^q), yc and xc nonzero, in
 * radians or, if pi, in half-revolutions, times 10^e10, with the sign neg. q from -73 to 73 (the
 * C's fixedPointAngle).
 */
internal fun fixedPointAngle(
    pi: Boolean, neg: Boolean, left: Boolean, ycLo: Long, ycHi: Long, xcLo: Long, xcHi: Long, q: Int, e10: Int,
    rounding: Int, ctxnull: Context?,
): Decimal128? {
    val ym = LongArray(3)
    val xm = LongArray(3)
    val ey = decimalToBinary(ym, ycLo, ycHi, q)
    val ex = decimalToBinary(xm, xcLo, xcHi, 0)
    return angleRound(pi, neg, left, ym, ey, xm, ex, e10, rounding, ctxnull)
}

/**
 * 1/(2 sqrt v) for v in [1/4, 1), in (1/2, 1]: two Newton steps from a double, 53 -> 106 -> 212 bits,
 * s += 2 s (1/4 - v s^2). Within 4 last bits.
 */
private fun halfRootReciprocal(v: LongArray): LongArray {
    val y = 0.5 / kotlin.math.sqrt(unsignedToDouble(v[2]) * TWO_TO_MINUS_64 + unsignedToDouble(v[1]) * TWO_TO_MINUS_128)
    var s = longArrayOf(0L, 0L, if (y >= 1) -1L else (y * TWO_TO_64).toULong().toLong())
    val quarter = longArrayOf(0L, 0L, 1L shl 62)
    for (i in 0 until 2) {
        val e = sub_fixed192(mul_fixed192(v, sqr_fixed192(s)), quarter) // v s^2 - 1/4, small
        s = if (e[2] < 0L) {
            add_fixed192(s, shl1_fixed192(mul_fixed192(s, sub_fixed192(FIXED_ZERO, e))))
        } else {
            sub_fixed192(s, shl1_fixed192(mul_fixed192(s, e)))
        }
    }
    return s
}

/**
 * asin (or acos, if acos) of a = (-1)^neg c 10^q, |a| from 10^-74 to below 1, in radians or, if pi,
 * in half-revolutions (the C's fixedPointArcSinCos).
 */
internal fun fixedPointArcSinCos(
    acos: Boolean, pi: Boolean, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val am = LongArray(3)
    val ea = decimalToBinary(am, cLo, cHi, q)
    // 1 - a^2 = vm 2^(ev - 192)
    var vm: LongArray
    var ev: Int
    if (q + digitLen_u128(cLo, cHi) == 0) { // a from 1/10 to 1: (1 - a)(1 + a), 1 - a exact
        val oneLo = powerOfTen128Lo(-q)
        val oneHi = powerOfTen128Hi(-q)
        val um = LongArray(3)
        val wm = LongArray(3)
        val eu = decimalToBinary(um, oneLo - cLo, oneHi - cHi - (if (unsignedLT(oneLo, cLo)) 1L else 0L), q)
        val sumLo = oneLo + cLo
        val ew = decimalToBinary(wm, sumLo, oneHi + cHi + (if (unsignedLT(sumLo, cLo)) 1L else 0L), q)
        vm = mul_fixed192(um, wm)
        ev = eu + ew
        if (vm[2] >= 0L) {
            vm = shl1_fixed192(vm)
            ev--
        }
    } else { // a below 1/10, a^2 below 1/100; for an a below about 2^-96, a^2 is 0 in 192 bits, and
        // 1 - 2^-192 stands for 1
        val a2 = shr_fixed192(sqr_fixed192(am), -2 * ea)
        vm = if (isZero_fixed192(a2)) FIXED_ALMOST_ONE else sub_fixed192(FIXED_ZERO, a2)
        ev = 0
    }
    // its root, rm 2^(er - 192): v in [1/4, 1) times 2^(an even power)
    if ((ev and 1) != 0) {
        vm = shr_fixed192(vm, 1)
        ev++
    }
    var rm = shl1_fixed192(mul_fixed192(vm, halfRootReciprocal(vm))) // 2 v / (2 sqrt v), in [1/2, 1)
    var er = ev / 2
    if (rm[2] >= 0L) { // only for a v of 1/4 less its last bits
        rm = shl1_fixed192(rm)
        er--
    }
    // asin a = atan2(a, root), acos a = atan2(root, a)
    if (acos) {
        return angleRound(pi, false, neg, rm, er, am, ea, 0, rounding, ctxnull)
    }
    return angleRound(pi, neg, false, am, ea, rm, er, 0, rounding, ctxnull)
}

/**
 * asin (if asin) or atan of t = (yc / xc) 10^q, |t| from 10^-41 to below 10^-3, with the sign neg,
 * in a 4-word binary floating point and a window of 130 bits, for the short t that leave the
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
    val t = Base2Float.of128(BN, ycLo, ycHi).pow10(q).div(Base2Float.of128(BN, xcLo, xcHi))
    val t2 = t.sqr()
    val one = Base2Float.of(BN, 1)
    var s: Base2Float
    if (asin) { // asin t = t (1 + t^2/6 (1 + 9 t^2/20 (1 + ...))), the ratios (2k - 1)^2 / (2k (2k + 1))
        s = one
        for (k in 13L downTo 1L) {
            s = one.add(t2.mul(s).mulw((2 * k - 1) * (2 * k - 1)).divw((2 * k) * (2 * k + 1)))
        }
    } else { // atan t = t (1 - t^2/3 + t^4/5 - ...)
        s = one.divw(27L)
        for (k in 12L downTo 0L) {
            s = one.divw(2 * k + 1).sub(t2.mul(s))
        }
    }
    return roundValue(t.mul(s), 0, 130, neg, rounding, ctxnull)
}
