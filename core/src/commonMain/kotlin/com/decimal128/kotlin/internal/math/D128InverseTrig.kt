// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_QNAN0
import com.decimal128.kotlin.internal.core.InvalidCause.OUTSIDE_DOMAIN
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxNanOperand2_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64QExp_ctxnull
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT

// IEEE 754-2019 Section 9.2 asin, acos, atan and atan2 in radians, and asinPi, acosPi, atanPi and
// atan2Pi in half-revolutions, correctly rounded in every rounding direction. Table 9.1's domains
// (asin, acos, asinPi, acosPi of |x| > 1 are invalid) and 9.2.1's special values; the exact
// results take the preferred exponent 0 (9.2.2). Only zeros and the half-revolution forms at
// their rational points are exact: asinPi(+-1) = +-1/2, acosPi(0) = 1/2, acosPi(-1) = 1,
// acosPi(1) = acos(1) = +0, atanPi(+-1) = +-1/4, atanPi(+-inf) = +-1/2, atan2Pi(y, x) at |y| = |x|
// (+-1/4, +-3/4), and 9.2.1's constants of atan2Pi. atan2(y, x) and atan2Pi(y, x) take y first.
//
// A port of decimal128-c 853412f's D128InverseTrig.c, after decimal128-c-libbid 648b420
// (src/bid128_trig.c, arc, atan, atan2) for the special values and the tiny arguments, with the
// half-revolution forms added: the angle of a point, in fixed point (FixedPointTrig) or, when its
// error bound does not decide the rounding, in the base-2 float kernel (Base2FloatKernel).
// Tiny arguments: asin x = x + x^3/6 + ... is x nudged away from zero, atan x = x - x^3/3 + ...
// toward it; a tiny y/x makes atan2 a nudge of y/x, of pi or of pi/2.

/** v times 10^q, an exact result: 1/4, 1/2, 3/4 or 1 (25, -2; 5, -1; 75, -2; 1, 0). */
private fun arcExact(neg: Boolean, v: Long, q: Int, ctxnull: Context?): Decimal128 {
    return d128_fromInt64QExp_ctxnull(if (neg) -v else v, q, ctxnull)
}

/**
 * A constant c 10^q, c = (cHi:cLo), given by its first 34 digits and whether the rest is above a
 * half: nudged (by less than a tenth of a unit) by a term too small to cross a half, rounded.
 */
private fun arcConstant(neg: Boolean, cLo: Long, cHi: Long, q: Int, aboveHalf: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    if (aboveHalf) {
        val lo = cLo + 1
        return fixedNudge(neg, lo, cHi + (if (lo == 0L) 1L else 0L), q, false, rounding, ctxnull)
    }
    return fixedNudge(neg, cLo, cHi, q, true, rounding, ctxnull)
}

private fun arcHalfPi(neg: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcConstant(
        neg, TRIG_DEC_PI_OVER_2_C_LO, TRIG_DEC_PI_OVER_2_C_HI, -33, TRIG_DEC_PI_OVER_2_ABOVE_HALF, rounding, ctxnull,
    )
}

private fun arcFullPi(neg: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcConstant(neg, TRIG_DEC_PI_C_LO, TRIG_DEC_PI_C_HI, -33, TRIG_DEC_PI_ABOVE_HALF, rounding, ctxnull)
}

/** The quotient of quotient: z = (zHi:zLo), e, and whether it is exact. */
private class TrigQuotient(val zLo: Long, val zHi: Long, val e: Int, val exact: Boolean)

/** (hi:lo) * 10 + d, modulo 2^128, into out {low, high}. */
private fun timesTenPlus(out: LongArray, lo: Long, hi: Long, d: Long) {
    val pLo = lo * 10L
    val pHi = umulHi_64_64x64(lo, 10L) + hi * 10L
    val sLo = pLo + d
    out[0] = sLo
    out[1] = pHi + (if (unsignedLT(sLo, pLo)) 1L else 0L)
}

/**
 * y/x = yc 10^yq / (xc 10^xq) as z 10^e, z of 36 digits (35 if it is 10^35 less 1) and the
 * remainder: exact when the remainder is 0. Long division, digit by digit (the C's arcQuotient).
 */
private fun arcQuotient(ycLo: Long, ycHi: Long, yq: Int, xcLo: Long, xcHi: Long, xq: Int): TrigQuotient {
    val digits = IntArray(34)
    var ny = 0
    val t = longArrayOf(ycLo, ycHi)
    val qt = LongArray(2)
    while ((t[0] or t[1]) != 0L) {
        divPow10_q128r64_128(qt, t[0], t[1], 1)
        digits[ny] = (t[0] - qt[0] * 10L).toInt()
        t[0] = qt[0]
        t[1] = qt[1]
        ny++
    }
    val z = LongArray(2)
    val r = LongArray(2)
    val limitLo = powerOfTen128Lo(35)
    val limitHi = powerOfTen128Hi(35)
    var e = yq - xq
    var i = ny - 1
    while (true) {
        var d = 0
        if (i >= 0) {
            d = digits[i]
        } else if (!isBelow128(z[0], z[1], limitLo, limitHi)) {
            break
        } else {
            e--
        }
        timesTenPlus(r, r[0], r[1], d.toLong()) // below 10 xc, under 2^117
        var qd = 0L
        while (!isBelow128(r[0], r[1], xcLo, xcHi)) {
            val subLo = r[0] - xcLo
            r[1] = r[1] - xcHi - (if (unsignedLT(r[0], xcLo)) 1L else 0L)
            r[0] = subLo
            qd++
        }
        timesTenPlus(z, z[0], z[1], qd)
        i--
    }
    return TrigQuotient(z[0], z[1], e, (r[0] or r[1]) == 0L)
}

/**
 * z 10^e, a little more (when !exact: z is y/x cut short) or a little less (exact: z less 1 and
 * above a half), rounded.
 */
private fun arcQuotientRounded(neg: Boolean, zLo0: Long, zHi0: Long, e: Int, exactQ: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    var zLo = zLo0
    var zHi = zHi0
    if (exactQ) {
        zHi -= if (zLo == 0L) 1L else 0L
        zLo -= 1L
    }
    return finalize_128_ctxnull(
        neg, e, fromLoHi_128_64x64(zLo, zHi), if (exactQ) RESIDUE_GT_HALF else RESIDUE_LT_HALF, rounding, ctxnull,
    )
}

/**
 * The angle of the point ((-1)^left xc 10^xq, yc 10^yq), both nonzero and finite, with the sign
 * neg, in radians or, if pi, in half-revolutions; not an exact result.
 */
private fun inverseTrigImpl(
    pi: Boolean, neg: Boolean, left: Boolean, ycLo: Long, ycHi: Long, yq: Int, xcLo: Long, xcHi: Long, xq: Int,
    rounding: Int, ctxnull: Context?,
): Decimal128 {
    val ny = digitLen_u128(ycLo, ycHi)
    val nx = digitLen_u128(xcLo, xcHi)
    val delta = (yq + ny) - (xq + nx) // y/x in (10^(delta - 1), 10^(delta + 1))
    if (delta >= 40) { // pi/2 less (or, left, more) x/y, below 10^-39
        if (pi) {
            return fixedNudge(neg, 5L, 0L, -1, left, rounding, ctxnull)
        }
        return arcHalfPi(neg, rounding, ctxnull)
    }
    if (delta <= -40) { // y/x below 10^-39
        if (left) { // pi less it
            if (pi) {
                return fixedNudge(neg, 1L, 0L, 0, false, rounding, ctxnull)
            }
            return arcFullPi(neg, rounding, ctxnull)
        }
        if (!pi) { // y/x less a relative 10^-78 at most: 36 digits leave it on the same side of each half
            val z = arcQuotient(ycLo, ycHi, yq, xcLo, xcHi, xq)
            return arcQuotientRounded(neg, z.zLo, z.zHi, z.e, z.exact, rounding, ctxnull)
        }
        // (y/x)/pi, its series' second term below 10^-78 of the first: y/x moved to 10^-40, and the
        // power of ten after
        val q = -40 - ny + nx
        val e10 = (yq - xq) - q
        fixedPointAngle(true, neg, false, ycLo, ycHi, xcLo, xcHi, q, e10, rounding, ctxnull)?.let { return it }
        return base2FloatAngle(ARC_FUNCTION_ATAN2, true, neg, false, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)
    }
    fixedPointAngle(pi, neg, left, ycLo, ycHi, xcLo, xcHi, yq - xq, 0, rounding, ctxnull)?.let { return it }
    if (!pi && !left && (delta <= -3)) {
        fixedPointArcNearZero(false, neg, ycLo, ycHi, xcLo, xcHi, yq - xq, rounding, ctxnull)?.let { return it }
    }
    if (!pi && !left && (delta <= -19)) {
        // A y/x below 10^-18 that is exact in 36 digits leaves atan(y/x) = y/x (1 - (y/x)^2/3 + ...)
        // too near it for the fixed-point bound; it is y/x nudged down.
        val z = arcQuotient(ycLo, ycHi, yq, xcLo, xcHi, xq)
        if (z.exact) {
            return arcQuotientRounded(neg, z.zLo, z.zHi, z.e, true, rounding, ctxnull)
        }
    }
    return base2FloatAngle(ARC_FUNCTION_ATAN2, pi, neg, left, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)
}

/** c = (cHi:cLo) equal to 10^(n - 1): c 10^q is 1 when q + n is 1 and q at most 0. */
private fun isPowerOfTen(cLo: Long, cHi: Long, n: Int): Boolean {
    return (cLo == powerOfTen128Lo(n - 1)) && (cHi == powerOfTen128Hi(n - 1))
}

/** atan or atanPi */
private fun arcTangent(pi: Boolean, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = arcTangent(pi, x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    val neg = d128_signFlag(x)
    if (d128_isInfinite(x)) {
        return if (pi) arcExact(neg, 5L, -1, ctxnull) else arcHalfPi(neg, rounding, ctxnull) // 9.2.1
    }
    if (d128_isZero(x)) {
        return d128_zero(neg, 0)
    }
    val cx = d128_u128(x)
    val cLo = cx.dw0
    val cHi = cx.dw1
    val q = d128_qExp(x)
    val n = digitLen_u128(cLo, cHi)
    if (pi && (q + n == 1) && (q <= 0) && isPowerOfTen(cLo, cHi, n)) {
        return arcExact(neg, 25L, -2, ctxnull) // atanPi(+-1)
    }
    if (!pi && (q + n <= -20)) {
        return fixedNudge(neg, cLo, cHi, q, false, rounding, ctxnull) // x - x^3/3
    }
    return inverseTrigImpl(pi, neg, false, cLo, cHi, q, 1L, 0L, 0, rounding, ctxnull)
}

/** asin, acos or their half-revolution forms */
private fun arcSineCosine(acos: Boolean, pi: Boolean, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = arcSineCosine(acos, pi, x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    if (d128_isInfinite(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, OUTSIDE_DOMAIN, D128_QNAN0)
    }
    val neg = d128_signFlag(x)
    if (d128_isZero(x)) {
        if (!acos) {
            return d128_zero(neg, 0)
        }
        return if (pi) arcExact(false, 5L, -1, ctxnull) else arcHalfPi(false, rounding, ctxnull)
    }
    val cx = d128_u128(x)
    val cLo = cx.dw0
    val cHi = cx.dw1
    val q = d128_qExp(x)
    val n = digitLen_u128(cLo, cHi)
    val sci = q + n
    if (sci >= 1) { // |x| at least 1
        if ((sci > 1) || (q > 0) || isBelow128(powerOfTen128Lo(n - 1), powerOfTen128Hi(n - 1), cLo, cHi)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, OUTSIDE_DOMAIN, D128_QNAN0)
        }
        if (!acos) {
            return if (pi) arcExact(neg, 5L, -1, ctxnull) else arcHalfPi(neg, rounding, ctxnull) // +-1
        }
        if (!neg) {
            return d128_zero(false, 0) // 9.2.1
        }
        return if (pi) arcExact(false, 1L, 0, ctxnull) else arcFullPi(false, rounding, ctxnull)
    }
    if (acos) {
        if (sci <= -36) { // pi/2 less x, x below a thousandth of a unit of pi/2's last digit
            if (pi) {
                return fixedNudge(false, 5L, 0L, -1, neg, rounding, ctxnull)
            }
            return arcHalfPi(false, rounding, ctxnull)
        }
    } else if (!pi && (sci <= -20)) {
        return fixedNudge(neg, cLo, cHi, q, true, rounding, ctxnull) // x + x^3/6
    } else if (pi && (sci <= -40)) { // x / pi: as atanPi, the terms in x^3 below 10^-78 of it
        val qs = -40 - n
        val e10 = q - qs
        fixedPointAngle(true, neg, false, cLo, cHi, 1L, 0L, qs, e10, rounding, ctxnull)?.let { return it }
        return base2FloatAngle(ARC_FUNCTION_ASIN, true, neg, false, cLo, cHi, q, 0L, 0L, 0, rounding, ctxnull)
    }
    fixedPointArcSinCos(acos, pi, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    if (!acos && !pi && (sci <= -3)) {
        fixedPointArcNearZero(true, neg, cLo, cHi, 1L, 0L, q, rounding, ctxnull)?.let { return it }
    }
    if (acos) {
        return base2FloatAngle(ARC_FUNCTION_ACOS, pi, false, neg, 0L, 0L, 0, cLo, cHi, q, rounding, ctxnull)
    }
    return base2FloatAngle(ARC_FUNCTION_ASIN, pi, neg, false, cLo, cHi, q, 0L, 0L, 0, rounding, ctxnull)
}

/** c 10^k, below 10^34, into out {low, high} (the C's scaleTen). */
private fun scaleTen(out: LongArray, cLo0: Long, cHi0: Long, k0: Int) {
    var cLo = cLo0
    var cHi = cHi0
    var k = k0
    while (k > 0) {
        val t = powerOfTen128Lo(if (k < 19) k else 19)
        val lo = cLo * t
        cHi = umulHi_64_64x64(cLo, t) + cHi * t
        cLo = lo
        k -= 19
    }
    out[0] = cLo
    out[1] = cHi
}

/** atan2 or atan2Pi of (y, x) */
private fun arcTangent2(pi: Boolean, y: Decimal128, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = arcTangent2(pi, y, x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(y) || d128_isNaN(x)) {
        return ctxNanOperand2_ctxnull(ctxnull, y, x)
    }
    val neg = d128_signFlag(y)
    val left = d128_signFlag(x)
    val yinf = d128_isInfinite(y)
    val xinf = d128_isInfinite(x)
    val yzero = !yinf && d128_isZero(y)
    val xzero = !xinf && d128_isZero(x)
    // 9.2.1's special cases: constants, inexact unless 0 in radians, exact in half-revolutions
    if (yzero) {
        if (!left) {
            return d128_zero(neg, 0)
        }
        return if (pi) arcExact(neg, 1L, 0, ctxnull) else arcFullPi(neg, rounding, ctxnull)
    }
    if (yinf) {
        if (xinf) {
            if (pi) {
                return arcExact(neg, if (left) 75L else 25L, -2, ctxnull)
            }
            if (left) {
                return arcConstant(
                    neg, TRIG_DEC_3PI_OVER_4_C_LO, TRIG_DEC_3PI_OVER_4_C_HI, -33, TRIG_DEC_3PI_OVER_4_ABOVE_HALF,
                    rounding, ctxnull,
                )
            }
            return arcConstant(
                neg, TRIG_DEC_PI_OVER_4_C_LO, TRIG_DEC_PI_OVER_4_C_HI, -34, TRIG_DEC_PI_OVER_4_ABOVE_HALF, rounding,
                ctxnull,
            )
        }
        return if (pi) arcExact(neg, 5L, -1, ctxnull) else arcHalfPi(neg, rounding, ctxnull)
    }
    if (xinf) {
        if (!left) {
            return d128_zero(neg, 0)
        }
        return if (pi) arcExact(neg, 1L, 0, ctxnull) else arcFullPi(neg, rounding, ctxnull)
    }
    if (xzero) {
        return if (pi) arcExact(neg, 5L, -1, ctxnull) else arcHalfPi(neg, rounding, ctxnull)
    }
    val cy = d128_u128(y)
    val cx = d128_u128(x)
    val ycLo = cy.dw0
    val ycHi = cy.dw1
    val xcLo = cx.dw0
    val xcHi = cx.dw1
    val yq = d128_qExp(y)
    val xq = d128_qExp(x)
    if (pi) { // |y| = |x|: +-1/4 or +-3/4
        val ny = digitLen_u128(ycLo, ycHi)
        val nx = digitLen_u128(xcLo, xcHi)
        if (yq + ny == xq + nx) {
            // aligned: the one with the larger exponent times 10^(the difference), below 10^34
            val k = yq - xq
            val a = longArrayOf(ycLo, ycHi)
            val b = longArrayOf(xcLo, xcHi)
            if (k > 0) {
                scaleTen(a, ycLo, ycHi, k)
            }
            if (k < 0) {
                scaleTen(b, xcLo, xcHi, -k)
            }
            if ((a[0] == b[0]) && (a[1] == b[1])) {
                return arcExact(neg, if (left) 75L else 25L, -2, ctxnull)
            }
        }
    }
    return inverseTrigImpl(pi, neg, left, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)
}

internal fun d128_asin_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcSineCosine(false, false, x, rounding, ctxnull)
}

internal fun d128_asin_tte(x: Decimal128): Decimal128 {
    return arcSineCosine(false, false, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_asin_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return arcSineCosine(false, false, x, rnd, null)
}

internal fun d128_asin_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return arcSineCosine(false, false, x, ctx.round, ctx)
}

internal fun d128_acos_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcSineCosine(true, false, x, rounding, ctxnull)
}

internal fun d128_acos_tte(x: Decimal128): Decimal128 {
    return arcSineCosine(true, false, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_acos_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return arcSineCosine(true, false, x, rnd, null)
}

internal fun d128_acos_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return arcSineCosine(true, false, x, ctx.round, ctx)
}

internal fun d128_atan_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcTangent(false, x, rounding, ctxnull)
}

internal fun d128_atan_tte(x: Decimal128): Decimal128 {
    return arcTangent(false, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_atan_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return arcTangent(false, x, rnd, null)
}

internal fun d128_atan_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return arcTangent(false, x, ctx.round, ctx)
}

internal fun d128_asinPi_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcSineCosine(false, true, x, rounding, ctxnull)
}

internal fun d128_asinPi_tte(x: Decimal128): Decimal128 {
    return arcSineCosine(false, true, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_asinPi_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return arcSineCosine(false, true, x, rnd, null)
}

internal fun d128_asinPi_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return arcSineCosine(false, true, x, ctx.round, ctx)
}

internal fun d128_acosPi_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcSineCosine(true, true, x, rounding, ctxnull)
}

internal fun d128_acosPi_tte(x: Decimal128): Decimal128 {
    return arcSineCosine(true, true, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_acosPi_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return arcSineCosine(true, true, x, rnd, null)
}

internal fun d128_acosPi_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return arcSineCosine(true, true, x, ctx.round, ctx)
}

internal fun d128_atanPi_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcTangent(true, x, rounding, ctxnull)
}

internal fun d128_atanPi_tte(x: Decimal128): Decimal128 {
    return arcTangent(true, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_atanPi_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return arcTangent(true, x, rnd, null)
}

internal fun d128_atanPi_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return arcTangent(true, x, ctx.round, ctx)
}

internal fun d128_atan2_rnd_ctxnull(y: Decimal128, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcTangent2(false, y, x, rounding, ctxnull)
}

internal fun d128_atan2_tte(y: Decimal128, x: Decimal128): Decimal128 {
    return arcTangent2(false, y, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_atan2_rnd(y: Decimal128, x: Decimal128, rnd: Int): Decimal128 {
    return arcTangent2(false, y, x, rnd, null)
}

internal fun d128_atan2_ctx(y: Decimal128, x: Decimal128, ctx: Context): Decimal128 {
    return arcTangent2(false, y, x, ctx.round, ctx)
}

internal fun d128_atan2Pi_rnd_ctxnull(y: Decimal128, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return arcTangent2(true, y, x, rounding, ctxnull)
}

internal fun d128_atan2Pi_tte(y: Decimal128, x: Decimal128): Decimal128 {
    return arcTangent2(true, y, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_atan2Pi_rnd(y: Decimal128, x: Decimal128, rnd: Int): Decimal128 {
    return arcTangent2(true, y, x, rnd, null)
}

internal fun d128_atan2Pi_ctx(y: Decimal128, x: Decimal128, ctx: Context): Decimal128 {
    return arcTangent2(true, y, x, ctx.round, ctx)
}
