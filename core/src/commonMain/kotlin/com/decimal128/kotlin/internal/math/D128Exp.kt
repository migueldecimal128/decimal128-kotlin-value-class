// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.core.finalizeUnderflowFullySwamped
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull
import com.decimal128.kotlin.internal.core.d128_toInt64TowardZero_ctxnull

// exp(x) = e^x, exp2(x) = 2^x and exp10(x) = 10^x. A finite non-zero x is computed in fixed
// point first (FixedPointElementary, decimal128-c-libbid's method), which decides nearly every
// result; the rest are computed in multiple precision to as many digits as the rounding
// needs (MultiPrecisionElementary, Go's math/decimal method). Either way the result is
// rounded once: correctly rounded in every rounding direction. 2^n for a whole number n is
// pown(2, n), and 10^n is exact.

internal fun d128_exp_tte(x: Decimal128): Decimal128 {
    return d128_exp_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_exp_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_exp_rnd_ctxnull(x, rnd, null)
}

internal fun d128_exp_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_exp_rnd_ctxnull(x, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 exp(x) = e^x, correctly rounded.
internal fun d128_exp_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_exp_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return expDispatch(x, FIXED_POINT_BASE_E, rounding, ctxnull)
}

internal fun d128_exp2_tte(x: Decimal128): Decimal128 {
    return d128_exp2_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_exp2_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_exp2_rnd_ctxnull(x, rnd, null)
}

internal fun d128_exp2_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_exp2_rnd_ctxnull(x, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 exp2(x) = 2^x, correctly rounded.
internal fun d128_exp2_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_exp2_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return expDispatch(x, FIXED_POINT_BASE_2, rounding, ctxnull)
}

internal fun d128_exp10_tte(x: Decimal128): Decimal128 {
    return d128_exp10_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_exp10_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_exp10_rnd_ctxnull(x, rnd, null)
}

internal fun d128_exp10_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_exp10_rnd_ctxnull(x, ctx.round, ctx)
}

internal fun d128_exp10_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_exp10_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return expDispatch(x, FIXED_POINT_BASE_10, rounding, ctxnull)
}

private fun expDispatch(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            return d128_fromInt64(1) // exp(+/-0) = 1 exactly
        }
        // |x| >= 10^6: the result overflows (x > 0) or underflows to 0 (x < 0).
        if (d128_sciExp(x) >= 6) {
            return if (d128_signFlag(x)) finalizeUnderflowFullySwamped(false, rounding, ctxnull)
            else finalizeOverflow_ctxnull(false, rounding, ctxnull)
        }
        val r: UnroundedResult
        when (base) {
            FIXED_POINT_BASE_2 -> {
                // 2^n for a whole number n (below 10^6 in size) is pown(2, n): exact when 34
                // digits hold it, with the preferred exponent 0 or as near as they allow.
                if (d128_isExactIntegral(x)) {
                    return d128_pown_rnd_ctxnull(
                        d128_fromInt64(2), d128_toInt64TowardZero_ctxnull(x, null).toInt(), rounding, ctxnull,
                    )
                }
                val fixed = fixedPointExp2(x, rounding, ctxnull)
                if (fixed != null) {
                    return fixed
                }
                r = multiPrecisionExp2_128(unpackedFromD128(x))
            }
            FIXED_POINT_BASE_10 -> {
                val fixed = fixedPointExp10(x, rounding, ctxnull)
                if (fixed != null) {
                    return fixed
                }
                r = multiPrecisionExp10_128(unpackedFromD128(x))
            }
            else -> {
                val fixed = fixedPointExp(x, rounding, ctxnull)
                if (fixed != null) {
                    return fixed
                }
                r = multiPrecisionExp128(unpackedFromD128(x))
            }
        }
        return roundUnroundedResult_ctxnull(r, rounding, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    if (d128_signFlag(x)) {
        return D128_ZERO // exp(-inf) = +0
    }
    return D128_POS_INFINITY // exp(+inf) = +inf
}
