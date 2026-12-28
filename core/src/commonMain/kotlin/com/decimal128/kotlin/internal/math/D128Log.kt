// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_digitLen
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.InvalidCause.LOG_OF_NEG_NUMBER
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128_pow10
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

// Natural log, base-2 log and base-10 log. A finite x above zero is computed in fixed point first
// (FixedPointElementary, decimal128-c-libbid's method), which decides nearly every result;
// the rest are computed in multiple precision to as many digits as the rounding needs
// (MultiPrecisionElementary, Go's math/decimal method). Either way the result is rounded
// once: correctly rounded in every rounding direction.

internal fun d128_log_tte(x: Decimal128): Decimal128 {
    return d128_log_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_log_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log_rnd_ctxnull(x, rnd, null)
}

internal fun d128_log_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log_rnd_ctxnull(x, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 log(x), the natural logarithm, correctly rounded.
internal fun d128_log_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logDispatch(x, FIXED_POINT_BASE_E, rounding, ctxnull)
}

internal fun d128_log2_tte(x: Decimal128): Decimal128 {
    return d128_log2_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_log2_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log2_rnd_ctxnull(x, rnd, null)
}

internal fun d128_log2_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log2_rnd_ctxnull(x, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 log2(x), correctly rounded: exact (k) for x = 2^k.
internal fun d128_log2_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log2_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logDispatch(x, FIXED_POINT_BASE_2, rounding, ctxnull)
}

internal fun d128_log10_tte(x: Decimal128): Decimal128 {
    return d128_log10_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_log10_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log10_rnd_ctxnull(x, rnd, null)
}

internal fun d128_log10_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log10_rnd_ctxnull(x, ctx.round, ctx)
}

internal fun d128_log10_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log10_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logDispatch(x, FIXED_POINT_BASE_10, rounding, ctxnull)
}

// The IEEE 754-2019 Section 9.2 special cases of log, log2 and log10 (zero,
// negative, NaN, infinity, and log10 of an exact power of ten); any other
// finite x goes to logImplFNZ.
private fun logDispatch(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            return ctxSignalDivByZero_ctxnull(ctxnull, true) // log(+/-0) = -inf
        }
        if (d128_signFlag(x)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
        }
        if (base == FIXED_POINT_BASE_10 && isExactPowerOf10(x)) {
            return d128_fromInt64(d128_sciExp(x).toLong()) // log10(10^n) = n exactly
        }
        return logImplFNZ(x, base, rounding, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
    }
    return D128_POS_INFINITY // log(+inf) = +inf
}

// ln(x), log2(x) or log10(x) for a finite x above zero, rounded once into Decimal128. ln(1)
// = 0 is the one exact natural log; log10's exact results take the fast path above; log2 of
// a power of two, 2^k, is k, which the fixed point leaves undecided and the
// multiple-precision path finds.
private fun logImplFNZ(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val fixed = fixedPointLog(x, base, rounding, ctxnull)
    if (fixed != null) {
        return fixed
    }
    val d = unpackedFromD128(x)
    val u = if (base == FIXED_POINT_BASE_2) multiPrecisionLog2_128(d)
    else multiPrecisionLog128(d, base == FIXED_POINT_BASE_10)
    return roundUnroundedResult_ctxnull(u, rounding, ctxnull)
}

// True iff x is exactly an integer power of ten (1*10^n) -- the log10 fast path.
internal fun isExactPowerOf10(x: Decimal128): Boolean {
    val digitLen = d128_digitLen(x)
    val c = d128_u128(x)
    return cmp_int_128x128_pow10(c.dw0, c.dw1, digitLen - 1) == 0
}
