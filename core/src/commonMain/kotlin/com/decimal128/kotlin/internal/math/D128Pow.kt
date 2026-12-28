// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 pow(x, y): x raised to a decimal power. Integer exponents
// in Int32 delegate to d128_pown; a larger integer y keeps x's sign iff y is odd
// (powHugeIntegerY). A finite non-zero x^y takes the fixed-point path first
// (D128PowFixedPoint), which decides nearly every inexact result; the rest, and the
// exact results, are computed in multiple precision to as many digits as the rounding
// needs (MultiPrecisionElementary, Go's math/decimal method) and rounded once: correctly
// rounded in every rounding direction. An exact result takes the GDAS preferred exponent
// floor(y*Q(x)), an inexact one keeps all 34 digits (IEEE 754-2019 Section 5.2).

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.cmpMagFnzFnz
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand2_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_digitLen
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_infinity
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isFiniteNonzero
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isQuietNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_toInt64TowardZero_ctxnull
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.div_128_pow10_q128res
import com.decimal128.kotlin.internal.core.InvalidCause
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D128_POW_ONE: Decimal128 = d128_fromInt64(1L)

internal fun d128_pow_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_pow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_pow_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_pow_rnd_ctxnull(x, y, rnd, null)
}
internal fun d128_pow_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_pow_rnd_ctxnull(x, y, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 pow(x, y): x raised to a decimal power. An integer
// y delegates to pown (or, beyond 32 bits, to powHugeIntegerY); the
// finite-nonzero core is correctly rounded, and an exact result takes the GDAS
// preferred exponent floor(y * Q(x)).
internal fun d128_pow_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_pow_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    // Integer exponent -> pown. Covers y = 0 (-> 1 for any x), every integer
    // power, and zero/inf/nan bases with integer y (pown owns those classes).
    if (d128_isExactIntegral(y)) {
        val n = d128_toInt64TowardZero_ctxnull(y, null)
        if (n > Int.MIN_VALUE.toLong() && n <= Int.MAX_VALUE.toLong()) {
            return d128_pown_rnd_ctxnull(x, n.toInt(), rounding, ctxnull)
        }
        return powHugeIntegerY(x, y, rounding, ctxnull)
    }

    // NaN operands (y is not an exact integer here).
    if (d128_isNaN(x) || d128_isNaN(y)) {
        // pow(1, qNaN) = 1 with no exception (IEEE 754-2019 §9.2).
        if (d128_isFiniteNonzero(x) && !d128_signFlag(x) && d128_isQuietNaN(y) &&
            cmpMagFnzFnz(x, D128_POW_ONE) == 0
        ) {
            return d128_fromInt64(1L)
        }
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }

    // x, y finite or infinite; y is non-integer (so y may be inf).
    if (d128_isZero(x)) {
        if (d128_isInfinite(y)) {
            // pow(+-0, +-inf): y > 0 -> +0, y < 0 -> +inf (no divideByZero).
            return if (d128_signFlag(y)) D128_POS_INFINITY else D128_ZERO
        }
        return powZerFnz(y, ctxnull)
    }
    if (d128_isInfinite(x)) {
        if (d128_isInfinite(y)) {
            return powFnzInf(x, y)
        }
        return powInfFnz(y)
    }
    if (d128_isInfinite(y)) {
        return powFnzInf(x, y)
    }
    return powFnzFnz(x, y, rounding, ctxnull)
}

// pow(x, y) for an integer y outside pown's Int32 window (|y| >= 2^31): x's sign
// survives iff y is odd (IEEE 754-2019 Section 9.2.1); +/-0 and +/-1 take pown's cohorts.
// A finite non-zero |x| != 1 is computed in multiple precision, as Go's math/decimal
// does: by pown for |y| < 2^62, else as e^(y ln |x|).
private fun powHugeIntegerY(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isNaN(x)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    val neg = d128_signFlag(x) && d128_isOddIntegral(y)
    val yNeg = d128_signFlag(y)
    if (d128_isZero(x)) {
        if (yNeg) {
            return ctxSignalDivByZero_ctxnull(ctxnull, neg)    // ±∞, divideByZero
        }
        return d128_zero(neg, d128_qExp(x) * 9999)              // pownZER's cohort (clamped)
    }
    if (d128_isInfinite(x)) {
        return if (yNeg) d128_zero(neg, 0) else d128_infinity(neg)
    }
    // |x| == 1: pown's cohort, clamp(y·Q(x), −33, 0); |y| >= 2^31 and Q(x) <= 0.
    if (cmpMagFnzFnz(x, D128_POW_ONE) == 0) {
        val q = if (d128_qExp(x) < 0 && !yNeg) -33 else 0
        return d128_oneWithQExp(neg, q)
    }
    // multiPrecisionPow128 gives x's sign to an odd y
    return roundUnroundedResult_ctxnull(multiPrecisionPow128(unpackedFromD128(x), unpackedFromD128(y)), rounding, ctxnull)
}

// MARK: special classes (non-integer y)

// pow(+/-0, y), y finite non-integer. Sign is always positive (y can't be odd).
private fun powZerFnz(y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_signFlag(y)) {
        return ctxSignalDivByZero_ctxnull(ctxnull, false) // y < 0 -> +inf
    }
    return D128_ZERO                     // y > 0 -> +0
}

// pow(+/-inf, y), y finite non-integer.
private fun powInfFnz(y: Decimal128): Decimal128 {
    if (d128_signFlag(y)) {
        return D128_ZERO                 // y < 0 -> +0
    }
    return D128_POS_INFINITY                        // y > 0 -> +inf
}

// pow(x, +/-inf), x finite non-zero or +/-inf.
private fun powFnzInf(x: Decimal128, y: Decimal128): Decimal128 {
    if (d128_isFiniteNonzero(x) && cmpMagFnzFnz(x, D128_POW_ONE) == 0) {
        return d128_fromInt64(1L)
    }
    val xLessThanOne = d128_isFiniteNonzero(x) && d128_sciExp(x) < 0
    val yNeg = d128_signFlag(y)
    return if (xLessThanOne != yNeg) D128_ZERO else D128_POS_INFINITY
}

// MARK: finite non-zero core

private fun powFnzFnz(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // Negative base with non-integer exponent -> invalid.
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.POWER_OF_NEG_BASE_NON_INTEGER_EXPONENT)
    }
    // Fixed point first (decimal128-c-libbid's method): it decides nearly every result.
    // What it leaves (exact results, which take the preferred exponent; results within
    // its error of a rounding boundary; the ends of the range) takes the multiple-
    // precision path.
    val r = d128_powFixedPoint(x, y, rounding, ctxnull)
    if (r != null) {
        return r
    }
    return roundUnroundedResult_ctxnull(multiPrecisionPow128(unpackedFromD128(x), unpackedFromD128(y)), rounding, ctxnull)
}

// MARK: integrality predicates

// True iff x is an exact integer (a finite value with no fractional part).
internal fun d128_isExactIntegral(x: Decimal128): Boolean {
    if (!d128_isFinite(x)) {
        return false
    }
    if (d128_isZero(x)) {
        return true
    }
    val q = d128_qExp(x)
    if (q >= 0) {
        return true
    }
    val drop = -q
    val digitLen = d128_digitLen(x)
    if (drop >= digitLen) {
        return false // |x| < 1, nonzero
    }
    val qr = div_128_pow10_q128res(d128_u128(x), drop)
    return qr.residue == RESIDUE_EXACT
}

// True iff x is an odd integer. The caller guarantees x is an exact integer.
internal fun d128_isOddIntegral(x: Decimal128): Boolean {
    val q = d128_qExp(x)
    if (q > 0) {
        return false // a multiple of 10
    }
    val c = d128_u128(x)
    if (q == 0) {
        return (c.dw0 and 1L) != 0L
    }
    val qr = div_128_pow10_q128res(c, -q)
    return (qr.quotDw0 and 1L) != 0L
}
