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
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

// IEEE 754-2019 Section 9.2 sin, cos and tan of x in radians, correctly rounded in every
// rounding direction. Only sin(+-0), tan(+-0) (+-0) and cos(+-0) (+1) are exact, with the
// preferred exponent 0 (9.2.1, 9.2.2): the sine, cosine and tangent of a nonzero algebraic number
// are transcendental (Lindemann-Weierstrass). sin, cos and tan of an infinity are invalid.
//
// A port of decimal128-c 853412f's D128Trig.c, after decimal128-c-libbid 648b420
// (src/bid128_trig.c, trig) for the special values and the tiny arguments: for |x| below 10^-20,
// x nudged toward zero (sin, x - x^3/6) or away from it (tan, x + x^3/3), and 1 nudged down (cos,
// 1 - x^2/2). The rest in fixed point (FixedPointTrig) for |x| below 10^38, with a 4-word series
// behind it for |x| below 10^-3, and otherwise, or when its error bound does not decide the
// rounding, in the base-2 float kernel (Base2FloatKernel), whose reduction takes any
// exponent: correctly rounded.

private fun trigImpl(fn: Int, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = trigImpl(fn, x, ROUND_TOWARD_ZERO, tz)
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
        if (fn == TRIG_FUNCTION_COS) {
            return d128_fromInt64QExp_ctxnull(1L, 0, ctxnull)
        }
        return d128_zero(neg, 0)
    }
    val cx = d128_u128(x)
    val cLo = cx.dw0
    val cHi = cx.dw1
    val q = d128_qExp(x)
    val n = digitLen_u128(cLo, cHi)
    if (q + n <= -20) { // 1 - x^2/2, or x and a term in x^3
        if (fn == TRIG_FUNCTION_COS) {
            return fixedNudge(false, 1L, 0L, 0, false, rounding, ctxnull)
        }
        return fixedNudge(neg, cLo, cHi, q, fn == TRIG_FUNCTION_TAN, rounding, ctxnull)
    }
    if (q + n <= 38) {
        fixedPointTrig(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    }
    if (q + n <= -3) {
        fixedPointTrigNearZero(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    }
    return base2FloatTrig(fn, neg, cLo, cHi, q, rounding, ctxnull)
}

internal fun d128_sin_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return trigImpl(TRIG_FUNCTION_SIN, x, rounding, ctxnull)
}

internal fun d128_sin_tte(x: Decimal128): Decimal128 {
    return trigImpl(TRIG_FUNCTION_SIN, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_sin_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return trigImpl(TRIG_FUNCTION_SIN, x, rnd, null)
}

internal fun d128_sin_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return trigImpl(TRIG_FUNCTION_SIN, x, ctx.round, ctx)
}

internal fun d128_cos_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return trigImpl(TRIG_FUNCTION_COS, x, rounding, ctxnull)
}

internal fun d128_cos_tte(x: Decimal128): Decimal128 {
    return trigImpl(TRIG_FUNCTION_COS, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_cos_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return trigImpl(TRIG_FUNCTION_COS, x, rnd, null)
}

internal fun d128_cos_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return trigImpl(TRIG_FUNCTION_COS, x, ctx.round, ctx)
}

internal fun d128_tan_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return trigImpl(TRIG_FUNCTION_TAN, x, rounding, ctxnull)
}

internal fun d128_tan_tte(x: Decimal128): Decimal128 {
    return trigImpl(TRIG_FUNCTION_TAN, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_tan_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return trigImpl(TRIG_FUNCTION_TAN, x, rnd, null)
}

internal fun d128_tan_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return trigImpl(TRIG_FUNCTION_TAN, x, ctx.round, ctx)
}
