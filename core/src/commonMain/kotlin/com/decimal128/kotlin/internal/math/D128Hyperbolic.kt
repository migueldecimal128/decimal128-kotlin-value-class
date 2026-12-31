// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_NEG_INFINITY
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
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
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

// IEEE 754-2019 Section 9.2 sinh, cosh, tanh, asinh, acosh and atanh, correctly rounded in
// every rounding direction. Each result is inexact except at the 9.2.1 values (0, 1,
// infinities); an exact zero takes the preferred exponent 0 (9.2.2). A port of decimal128-c
// e8ef54e's D128Hyperbolic.c, ported from decimal128-c-libbid 648b420 (src/bid128_trig.c,
// hyper): the special values of IEEE 754-2019 9.2.1; for |x| below 10^-20, x (or 1 for
// cosh) nudged by the next term of the series; tanh of |x| from 100 up, 1 nudged down; sinh
// and cosh of |x| from 10^5 up, overflow; the rest in fixed point (FixedPointHyperbolic) or,
// when its error bound does not decide the rounding, in the base-2 float kernel
// (Base2FloatKernel): correctly rounded. None of these values is exact: a function of a
// nonzero algebraic number with a transcendental value (Lindemann-Weierstrass).

private fun hyperbolicImpl(fn: Int, x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = hyperbolicImpl(fn, x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    var neg = d128_signFlag(x)
    if (d128_isInfinite(x)) {
        if ((fn == HYPERBOLIC_FUNCTION_ATANH) || ((fn == HYPERBOLIC_FUNCTION_ACOSH) && neg)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, OUTSIDE_DOMAIN, D128_QNAN0)
        }
        if (fn == HYPERBOLIC_FUNCTION_TANH) {
            return d128_fromInt64QExp_ctxnull(if (neg) -1L else 1L, 0, ctxnull)
        }
        return if ((fn == HYPERBOLIC_FUNCTION_COSH) || !neg) D128_POS_INFINITY else D128_NEG_INFINITY
    }
    if (d128_isZero(x)) {
        if (fn == HYPERBOLIC_FUNCTION_COSH) {
            return d128_fromInt64QExp_ctxnull(1L, 0, ctxnull)
        }
        if (fn == HYPERBOLIC_FUNCTION_ACOSH) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, OUTSIDE_DOMAIN, D128_QNAN0)
        }
        return d128_zero(neg, 0)
    }
    val cx = d128_u128(x)
    val cLo = cx.dw0
    val cHi = cx.dw1
    val q = d128_qExp(x)
    val n = digitLen_u128(cLo, cHi)
    if ((fn == HYPERBOLIC_FUNCTION_ACOSH) || (fn == HYPERBOLIC_FUNCTION_ATANH)) {
        val one = (q + n == 1) && (cLo == powerOfTen128Lo(n - 1)) && (cHi == powerOfTen128Hi(n - 1))
        val below = q + n < 1
        if (one && (fn == HYPERBOLIC_FUNCTION_ATANH)) {
            return ctxSignalDivByZero_ctxnull(ctxnull, neg)
        }
        if (one && !neg) {
            return d128_zero(false, 0) // acosh(1)
        }
        if (if (fn == HYPERBOLIC_FUNCTION_ATANH) !below else (below || neg)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, OUTSIDE_DOMAIN, D128_QNAN0)
        }
    }
    if (q + n <= -20) { // 1 + x^2/2, or x and a term in x^3
        if (fn == HYPERBOLIC_FUNCTION_COSH) {
            return fixedNudge(false, 1L, 0L, 0, true, rounding, ctxnull)
        }
        return fixedNudge(neg, cLo, cHi, q, (fn == HYPERBOLIC_FUNCTION_SINH) || (fn == HYPERBOLIC_FUNCTION_ATANH), rounding, ctxnull)
    }
    if ((fn == HYPERBOLIC_FUNCTION_TANH) && (q + n > 2)) { // 1 - 2e^-2|x|
        return fixedNudge(neg, 1L, 0L, 0, false, rounding, ctxnull)
    }
    if (fn == HYPERBOLIC_FUNCTION_COSH) {
        neg = false
    }
    if (((fn == HYPERBOLIC_FUNCTION_SINH) || (fn == HYPERBOLIC_FUNCTION_COSH)) && (q + n > 5)) {
        return finalizeOverflow_ctxnull(neg, rounding, ctxnull)
    }
    fixedPointHyperbolic(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    return base2FloatHyperbolic(fn, neg, cLo, cHi, q, rounding, ctxnull)
}

internal fun d128_sinh_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_SINH, x, rounding, ctxnull)
}

internal fun d128_sinh_tte(x: Decimal128): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_SINH, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_sinh_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_SINH, x, rnd, null)
}

internal fun d128_sinh_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_SINH, x, ctx.round, ctx)
}

internal fun d128_cosh_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_COSH, x, rounding, ctxnull)
}

internal fun d128_cosh_tte(x: Decimal128): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_COSH, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_cosh_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_COSH, x, rnd, null)
}

internal fun d128_cosh_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_COSH, x, ctx.round, ctx)
}

internal fun d128_tanh_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_TANH, x, rounding, ctxnull)
}

internal fun d128_tanh_tte(x: Decimal128): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_TANH, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_tanh_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_TANH, x, rnd, null)
}

internal fun d128_tanh_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_TANH, x, ctx.round, ctx)
}

internal fun d128_asinh_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ASINH, x, rounding, ctxnull)
}

internal fun d128_asinh_tte(x: Decimal128): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ASINH, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_asinh_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ASINH, x, rnd, null)
}

internal fun d128_asinh_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ASINH, x, ctx.round, ctx)
}

internal fun d128_acosh_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ACOSH, x, rounding, ctxnull)
}

internal fun d128_acosh_tte(x: Decimal128): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ACOSH, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_acosh_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ACOSH, x, rnd, null)
}

internal fun d128_acosh_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ACOSH, x, ctx.round, ctx)
}

internal fun d128_atanh_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ATANH, x, rounding, ctxnull)
}

internal fun d128_atanh_tte(x: Decimal128): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ATANH, x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_atanh_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ATANH, x, rnd, null)
}

internal fun d128_atanh_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return hyperbolicImpl(HYPERBOLIC_FUNCTION_ATANH, x, ctx.round, ctx)
}
