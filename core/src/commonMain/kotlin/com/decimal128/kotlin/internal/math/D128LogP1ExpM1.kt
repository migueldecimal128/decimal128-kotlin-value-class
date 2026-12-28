// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 logp1, log2p1, log10p1, expm1, exp2m1, exp10m1: ln(1 + x),
// log2(1 + x), log10(1 + x), e^x - 1, 2^x - 1 and 10^x - 1. A finite non-zero x is computed in
// fixed point first (FixedPointElementary, decimal128-c-libbid's method), which decides
// nearly every result; the rest are computed in multiple precision to as many digits as
// the rounding needs (MultiPrecisionElementary, Go's math/decimal method). Either way the
// result is rounded once: correctly rounded in every rounding direction. The exact
// results are log2(1 + x) = k for 1 + x = 2^k, log10(1 + x) = k for 1 + x = 10^k, and
// 2^k - 1 and 10^k - 1 for an integer k when 34 digits hold them.

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.InvalidCause.LOG_OF_NEG_NUMBER
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.cmpMagFnzFnz
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D128_EXP10M1_OVERFLOW: Decimal128 = d128_fromInt64(6200L)
private val D128_EXP2M1_OVERFLOW: Decimal128 = d128_fromInt64(21000L)

private val D128_LOGP1_ONE: Decimal128 = d128_fromInt64(1L)

private const val LOGP1_BASE_E: Int = 0
private const val LOGP1_BASE_2: Int = 2
private const val LOGP1_BASE_10: Int = 10

// MARK: - logp1 / log2p1 / log10p1 ladders

internal fun d128_logp1_tte(x: Decimal128): Decimal128 {
    return d128_logp1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_logp1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_logp1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_logp1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_logp1_rnd_ctxnull(x, ctx.round, ctx)
}
// IEEE 754-2019 Section 9.2 logp1(x) = ln(1 + x), correctly rounded: accurate for x
// near 0, where ln(1 + x) composed in decimal128 loses digits.
internal fun d128_logp1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_logp1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logP1Dispatch(x, LOGP1_BASE_E, rounding, ctxnull)
}

internal fun d128_log2p1_tte(x: Decimal128): Decimal128 {
    return d128_log2p1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_log2p1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log2p1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_log2p1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log2p1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_log2p1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log2p1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logP1Dispatch(x, LOGP1_BASE_2, rounding, ctxnull)
}

internal fun d128_log10p1_tte(x: Decimal128): Decimal128 {
    return d128_log10p1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_log10p1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log10p1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_log10p1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log10p1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_log10p1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log10p1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logP1Dispatch(x, LOGP1_BASE_10, rounding, ctxnull)
}

// MARK: - expm1 / exp2m1 / exp10m1 ladders

internal fun d128_expm1_tte(x: Decimal128): Decimal128 {
    return d128_expm1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_expm1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_expm1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_expm1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_expm1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_expm1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_expm1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            return x                                         // expm1(±0) = ±0
        }
        return expM1FNZ(x, rounding, ctxnull)
    }
    return expM1NonFinite(x, ctxnull)
}

internal fun d128_exp2m1_tte(x: Decimal128): Decimal128 {
    return d128_exp2m1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_exp2m1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_exp2m1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_exp2m1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_exp2m1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_exp2m1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_exp2m1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            return x                                         // exp2m1(±0) = ±0
        }
        return exp2M1FNZ(x, rounding, ctxnull)
    }
    return expM1NonFinite(x, ctxnull)
}

internal fun d128_exp10m1_tte(x: Decimal128): Decimal128 {
    return d128_exp10m1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_exp10m1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_exp10m1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_exp10m1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_exp10m1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_exp10m1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_exp10m1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            return x                                         // exp10m1(±0) = ±0
        }
        return exp10M1FNZ(x, rounding, ctxnull)
    }
    return expM1NonFinite(x, ctxnull)
}

// MARK: - Special values (IEEE 754-2019 §9.2, LP-6)

// Log family: -1 -> -inf with divideByZero; below -1 (and -inf) -> invalid; +inf -> +inf.
private fun logP1Dispatch(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            return x                                         // ±0, sign and exponent kept
        }
        if (d128_signFlag(x)) {
            val cmp = cmpMagFnzFnz(x, D128_LOGP1_ONE)
            if (cmp == 0) {
                return ctxSignalDivByZero_ctxnull(ctxnull, true)
            }
            if (cmp > 0) {
                return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
            }
        }
        return logP1FNZ(x, base, rounding, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
    }
    return D128_POS_INFINITY
}

// Exp family: +inf -> +inf, -inf -> -1 exactly, NaN propagates.
private fun expM1NonFinite(x: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    return if (d128_signFlag(x)) d128_fromInt64(-1L) else D128_POS_INFINITY
}

// MARK: - Log family

// ln(1 + x) / ln(base) for a finite non-zero x > -1.
private fun logP1FNZ(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val fixed = fixedPointLogOnePlus(x, base, rounding, ctxnull)
    if (fixed != null) {
        return fixed
    }
    return roundUnroundedResult_ctxnull(multiPrecisionLogOnePlus128(unpackedFromD128(x), base), rounding, ctxnull)
}

// MARK: - Exp family

// e^x - 1 for a finite non-zero x.
private fun expM1FNZ(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (!d128_signFlag(x) && (d128_sciExp(x) >= 6)) {
        return finalizeOverflow_ctxnull(false, rounding, ctxnull)
    }
    val fixed = fixedPointExpMinusOne(x, FIXED_POINT_BASE_E, rounding, ctxnull)
    if (fixed != null) {
        return fixed
    }
    // x <= -10^6 is -1 and a little: the multiple-precision path says so without the exponential.
    val t = if (d128_sciExp(x) >= 6) d128_fromInt64(-1000000L) else x
    return roundUnroundedResult_ctxnull(multiPrecisionExpMinusOne128(unpackedFromD128(t), LOGP1_BASE_E), rounding, ctxnull)
}

// 10^x - 1 for a finite non-zero x.
private fun exp10M1FNZ(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (!d128_signFlag(x) && (cmpMagFnzFnz(x, D128_EXP10M1_OVERFLOW) > 0)) {
        return finalizeOverflow_ctxnull(false, rounding, ctxnull) // x > 6200
    }
    val fixed = fixedPointExpMinusOne(x, FIXED_POINT_BASE_10, rounding, ctxnull)
    if (fixed != null) {
        return fixed
    }
    // x <= -10^6 is -1 and a little, as for x = -10^6.
    val t = if (d128_sciExp(x) >= 6) d128_fromInt64(-1000000L) else x
    return roundUnroundedResult_ctxnull(multiPrecisionExpMinusOne128(unpackedFromD128(t), LOGP1_BASE_10), rounding, ctxnull)
}

// 2^x - 1 for a finite non-zero x.
private fun exp2M1FNZ(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (!d128_signFlag(x) && (cmpMagFnzFnz(x, D128_EXP2M1_OVERFLOW) > 0)) {
        return finalizeOverflow_ctxnull(false, rounding, ctxnull) // x > 21000: 2^x > 10^6321
    }
    val fixed = fixedPointExpMinusOne(x, FIXED_POINT_BASE_2, rounding, ctxnull)
    if (fixed != null) {
        return fixed
    }
    // x <= -10^6 is -1 and a little, as for x = -10^6.
    val t = if (d128_sciExp(x) >= 6) d128_fromInt64(-1000000L) else x
    return roundUnroundedResult_ctxnull(multiPrecisionExpMinusOne128(unpackedFromD128(t), LOGP1_BASE_2), rounding, ctxnull)
}
