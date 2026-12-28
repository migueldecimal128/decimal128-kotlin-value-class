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
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64QExp_ctxnull
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull
import com.decimal128.kotlin.internal.primitive.unsignedLT

// IEEE 754-2019 Section 9.2 sinPi, cosPi and tanPi: sin, cos and tan of pi x, x in
// half-revolutions, correctly rounded in every rounding direction. The exact results are the
// zeros and poles of 9.2.1 and the values 1 and -1, with the preferred exponent 0 (9.2.2). Every
// other result is inexact: for a rational x, sin pi x is rational only at 0, +-1/2 and +-1
// (Niven), and +-1/2 needs an x of the form n + 1/6, which is not a decimal; tan pi x likewise
// only at 0 and +-1.
//
// A port of decimal128-c 853412f's D128TrigPi.c. x = c 10^-k is reduced exactly, in integers: its
// fraction of a revolution (2 half-revolutions; 1 for tanPi) is N / 10^k, which the symmetries
// fold to g in (0, 1/4], and the result is sin, cos, tan or cot of pi g. An integer x (k at most
// 0) and the folds that land on 0, 1/4 or 1/2 are the exact results; the rest go to the
// fixed-point kernels (FixedPointTrig) or, when their error bound does not decide the rounding,
// to the base-2 float kernel (Base2FloatKernel).

private const val TRIG_SIN_PI: Int = 0
private const val TRIG_COS_PI: Int = 1
private const val TRIG_TAN_PI: Int = 2

private fun kernel(fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, a: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if ((fn == TRIG_PI_FUNCTION_COS) && (digitLen_u128(nLo, nHi) - k <= -18)) {
        // cos pi g = 1 - (pi g)^2/2 + ..., g below 10^-18: less than a tenth of a unit below 1
        return fixedNudge(neg, 1L, 0L, 0, false, rounding, ctxnull)
    }
    fixedPointTrigPi(fn, neg, nLo, nHi, k, a, rounding, ctxnull)?.let { return it }
    return base2FloatTrigPi(fn, neg, nLo, nHi, k, a, rounding, ctxnull)
}

private fun one(neg: Boolean, ctxnull: Context?): Decimal128 {
    return d128_fromInt64QExp_ctxnull(if (neg) -1L else 1L, 0, ctxnull)
}

/** (aHi:aLo) <= (bHi:bLo), unsigned. */
private fun isAtMost128(aLo: Long, aHi: Long, bLo: Long, bHi: Long): Boolean {
    return !isBelow128(bLo, bHi, aLo, aHi)
}

private fun trigPi(fn: Int, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = trigPi(fn, x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    if (d128_isInfinite(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, OUTSIDE_DOMAIN, D128_QNAN0)
    }
    val xneg = d128_signFlag(x)
    val cx = d128_u128(x)
    val cLo = cx.dw0
    val cHi = cx.dw1
    val k = -d128_qExp(x)
    if (((cLo or cHi) == 0L) || (k <= 0)) { // an integer: its multiples of 10 are even
        val odd = (k == 0) && ((cLo and 1L) != 0L)
        if (fn == TRIG_COS_PI) {
            return one(odd, ctxnull)
        }
        return d128_zero(if (fn == TRIG_TAN_PI) (xneg != odd) else xneg, 0) // 9.2.1
    }
    if (k > 34) { // |x| below 1/10
        val kn = if (fn == TRIG_SIN_PI) TRIG_PI_FUNCTION_SIN else if (fn == TRIG_COS_PI) TRIG_PI_FUNCTION_COS else TRIG_PI_FUNCTION_TAN
        return kernel(kn, if (fn == TRIG_COS_PI) false else xneg, cLo, cHi, k, 0, rounding, ctxnull)
    }
    // |x| = m + lo / 10^k, m odd or even
    val dLo = fixedPowerOfTenLow(k)
    val dHi = fixedPowerOfTenHigh(k)
    val lo = LongArray(2)
    val odd = fixedFractionOfTen(lo, cLo, cHi, k)
    var loLo = lo[0]
    var loHi = lo[1]
    if ((loLo or loHi) == 0L) {
        if (fn == TRIG_COS_PI) {
            return one(odd, ctxnull)
        }
        return d128_zero(if (fn == TRIG_TAN_PI) (xneg != odd) else xneg, 0)
    }
    // lo2 = 2 lo, lo4 = 4 lo: below 2^115, as lo is below 10^34
    var lo2Lo = loLo shl 1
    var lo2Hi = (loHi shl 1) or (loLo ushr 63)
    if (fn == TRIG_TAN_PI) {
        if ((lo2Lo == dLo) && (lo2Hi == dHi)) {
            return ctxSignalDivByZero_ctxnull(ctxnull, xneg != odd) // 9.2.1
        }
        var neg = xneg
        if (isBelow128(dLo, dHi, lo2Lo, lo2Hi)) { // tan pi (1 - f) = -tan pi f
            val subLo = dLo - loLo
            loHi = dHi - loHi - (if (unsignedLT(dLo, loLo)) 1L else 0L)
            loLo = subLo
            lo2Lo = loLo shl 1
            lo2Hi = (loHi shl 1) or (loLo ushr 63)
            neg = !neg
        }
        val lo4Lo = lo2Lo shl 1
        val lo4Hi = (lo2Hi shl 1) or (lo2Lo ushr 63)
        if ((lo4Lo == dLo) && (lo4Hi == dHi)) {
            return one(neg, ctxnull)
        }
        if (isBelow128(lo4Lo, lo4Hi, dLo, dHi)) {
            return kernel(TRIG_PI_FUNCTION_TAN, neg, loLo, loHi, k, 0, rounding, ctxnull)
        }
        // tan pi f = cot pi (1/2 - f)
        return kernel(TRIG_PI_FUNCTION_COT, neg, dLo - lo2Lo, dHi - lo2Hi - (if (unsignedLT(dLo, lo2Lo)) 1L else 0L), k, 1, rounding, ctxnull)
    }
    // sin pi (m + f) = (-1)^m sin pi f, cos pi (m + f) = (-1)^m cos pi f
    var neg = if (fn == TRIG_SIN_PI) (xneg != odd) else odd
    if (isBelow128(dLo, dHi, lo2Lo, lo2Hi)) { // sin pi (1 - f) = sin pi f, cos pi (1 - f) = -cos pi f
        val subLo = dLo - loLo
        loHi = dHi - loHi - (if (unsignedLT(dLo, loLo)) 1L else 0L)
        loLo = subLo
        lo2Lo = loLo shl 1
        lo2Hi = (loHi shl 1) or (loLo ushr 63)
        if (fn == TRIG_COS_PI) {
            neg = !neg
        }
    }
    if (isAtMost128(dLo, dHi, lo2Lo, lo2Hi)) { // f = 1/2
        return if (fn == TRIG_SIN_PI) one(neg, ctxnull) else d128_zero(false, 0)
    }
    val lo4Lo = lo2Lo shl 1
    val lo4Hi = (lo2Hi shl 1) or (lo2Lo ushr 63)
    val near = isAtMost128(lo4Lo, lo4Hi, dLo, dHi) // f at most 1/4: the kernel of the function itself
    val kn = if ((fn == TRIG_SIN_PI) == near) TRIG_PI_FUNCTION_SIN else TRIG_PI_FUNCTION_COS
    if (near) {
        return kernel(kn, neg, loLo, loHi, k, 0, rounding, ctxnull)
    }
    // sin pi f = cos pi (1/2 - f)
    return kernel(kn, neg, dLo - lo2Lo, dHi - lo2Hi - (if (unsignedLT(dLo, lo2Lo)) 1L else 0L), k, 1, rounding, ctxnull)
}

internal fun d128_sinPi_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return trigPi(TRIG_SIN_PI, x, rounding, ctxnull)
}

internal fun d128_sinPi_tte(x: Decimal128): Decimal128 {
    return trigPi(TRIG_SIN_PI, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_sinPi_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return trigPi(TRIG_SIN_PI, x, rnd, null)
}

internal fun d128_sinPi_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return trigPi(TRIG_SIN_PI, x, ctx.round, ctx)
}

internal fun d128_cosPi_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return trigPi(TRIG_COS_PI, x, rounding, ctxnull)
}

internal fun d128_cosPi_tte(x: Decimal128): Decimal128 {
    return trigPi(TRIG_COS_PI, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_cosPi_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return trigPi(TRIG_COS_PI, x, rnd, null)
}

internal fun d128_cosPi_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return trigPi(TRIG_COS_PI, x, ctx.round, ctx)
}

internal fun d128_tanPi_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return trigPi(TRIG_TAN_PI, x, rounding, ctxnull)
}

internal fun d128_tanPi_tte(x: Decimal128): Decimal128 {
    return trigPi(TRIG_TAN_PI, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_tanPi_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return trigPi(TRIG_TAN_PI, x, rnd, null)
}

internal fun d128_tanPi_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return trigPi(TRIG_TAN_PI, x, ctx.round, ctx)
}
