// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_digitLen
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFIN
import com.decimal128.kotlin.internal.core.d128_isINF
import com.decimal128.kotlin.internal.core.d128_isNAN
import com.decimal128.kotlin.internal.core.d128_isZER
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d48_forceInexact
import com.decimal128.kotlin.internal.core.d48_isZero
import com.decimal128.kotlin.internal.core.finalizeD48_ctxnull
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.InvalidCause.LOG_OF_NEG_NUMBER
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128_pow10
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

// Natural log and base-10 log. The finite non-zero magnitude is computed in the
// 48-digit D48 domain (D128LogD48: argument reduction, square-root reduction, an
// [11/12] Pade approximation), then rounded once into D128 with the caller's rounding.
// Correctly rounded except in the documented 1-ulp gap for arguments very close to 1
// in directed modes (CrossPlatformArchitecture.md Section 12, "Transcendental
// Accuracy").

internal fun d128_ln_tte(x: Decimal128): Decimal128 {
    return d128_ln_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_ln_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_ln_rnd_ctxnull(x, rnd, null)
}

internal fun d128_ln_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_ln_rnd_ctxnull(x, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 log(x), the natural logarithm. The finite nonzero
// magnitude is computed in the 48-digit D48 domain (argument reduction,
// square-root reduction, an [11/12] Pade approximant), then rounded once with
// the caller's rounding. Correctly rounded, except within the documented 1-ulp
// gap (CrossPlatformArchitecture.md, "Transcendental accuracy").
internal fun d128_ln_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_ln_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logDispatch(x, false, rounding, ctxnull)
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
    return logDispatch(x, true, rounding, ctxnull)
}

// The IEEE 754-2019 Section 9.2 special cases of log and log10 (zero,
// negative, NaN, infinity, and log10 of an exact power of ten); any other
// finite x goes to logImplFNZ.
private fun logDispatch(x: Decimal128, isLog10: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            return ctxSignalDivByZero_ctxnull(ctxnull, true) // log(+/-0) = -inf
        }
        if (d128_signFlag(x)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
        }
        if (isLog10 && isExactPowerOf10(x)) {
            return d128_fromInt64(d128_sciExp(x).toLong()) // log10(10^n) = n exactly
        }
        return logImplFNZ(x, isLog10, rounding, ctxnull)
    }
    if (d128_isNAN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isINF(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
    }
    return D128_POS_INFINITY // log(+inf) = +inf
}

// The D48 magnitude (D128LogD48), rounded once into Decimal128.
private fun logImplFNZ(x: Decimal128, isLog10: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    val r = d48_logMagnitude(d48_fromD128(x, false), isLog10)
    val result = finalizeD48_ctxnull(r, rounding, ctxnull)

    // A non-zero ln/log10 of a finite value is irrational -- always INEXACT. The
    // final round usually sets it, but when the 48-digit value lands on an
    // exact-looking value the round sees no residue, so force the flag. (r == 0 is
    // the lone exact case, ln(1) = 0; log10 exacts are power-of-10 fast-pathed in
    // logDispatch.) ln / log10 have no exact rule beyond those, so they don't run
    // the boundary test: a result near a rounding boundary is rounded as is (the
    // documented 1-ulp gap near 1, CrossPlatformArchitecture.md).
    if (d48_isZero(r)) {
        return result
    }
    return d48_forceInexact(result, ctxnull)
}

// True iff x is exactly an integer power of ten (1*10^n) -- the log10 fast path.
internal fun isExactPowerOf10(x: Decimal128): Boolean {
    val digitLen = d128_digitLen(x)
    val c = d128_u128(x)
    return cmp_int_128x128_pow10(c.dw0, c.dw1, digitLen - 1) == 0
}
