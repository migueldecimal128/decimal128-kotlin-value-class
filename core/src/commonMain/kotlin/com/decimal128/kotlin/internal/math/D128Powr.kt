// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.InvalidCause.POWER_OF_NEG_BASE_NON_INTEGER_EXPONENT
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.cmpMagFnzFnz
import com.decimal128.kotlin.internal.core.ctxNanOperand2_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

// powr(x, y) = x^y as exp(y log(x)) (IEEE 754-2019 9.2), a port of decimal128-c 423c4ed's
// D128Powr.c: its domain excludes negative x, and its special cases are its own (9.2.1). For a
// finite x above zero and a finite nonzero y it is pow, whose value and preferred exponent
// floor(y Q(x)) it shares: correctly rounded in every rounding direction.

private val D128_POWR_ONE: Decimal128 = d128_fromInt64(1L)

private fun powrInvalid(ctxnull: Context?): Decimal128 {
    return ctxSignalInvalidOperation_ctxnull(ctxnull, POWER_OF_NEG_BASE_NON_INTEGER_EXPONENT)
}

internal fun d128_powr_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_powr_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_powr_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_powr_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_powr_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_powr_rnd_ctxnull(x, y, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 powr(x, y), correctly rounded.
internal fun d128_powr_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_powr_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    // powr(qNaN, y) and powr(x, qNaN) are qNaN; a signaling NaN signals invalid.
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    val xZero = d128_isZero(x)
    val xInf = d128_isInfinite(x)
    if (d128_signFlag(x) && !xZero) {
        return powrInvalid(ctxnull) // x < 0, -inf included
    }
    if (d128_isZero(y)) {
        // powr(+-0, +-0) and powr(+inf, +-0) are invalid; powr(x, +-0) is 1 for finite x > 0.
        return if (xZero || xInf) powrInvalid(ctxnull) else d128_fromInt64(1L)
    }
    val yNeg = d128_signFlag(y)
    val yInf = d128_isInfinite(y)
    if (xZero) {
        if (yNeg) {
            // powr(+-0, -inf) is +inf; powr(+-0, y) for finite y < 0 is +inf, a pole: divideByZero.
            return if (yInf) D128_POS_INFINITY else ctxSignalDivByZero_ctxnull(ctxnull, false)
        }
        // powr(+-0, y) is +0 for y > 0: exact, with the preferred exponent floor(y Q(x)) for a
        // finite y.
        if (yInf) {
            return D128_ZERO
        }
        val e = multiPrecisionPreferredPowerExponent(unpackedFromD128(y), d128_qExp(x))
        return d128_zero(false, e.toInt()) // within +-2^24 + 1; d128_zero clamps it to the range
    }
    if (xInf) {
        if (yInf && !yNeg) {
            return D128_POS_INFINITY
        }
        return if (yNeg) D128_ZERO else D128_POS_INFINITY
    }
    // x is finite and above zero.
    if (yInf) {
        val cmp = cmpMagFnzFnz(x, D128_POWR_ONE)
        if (cmp == 0) {
            return powrInvalid(ctxnull) // powr(+1, +-inf)
        }
        return if ((cmp < 0) == yNeg) D128_POS_INFINITY else D128_ZERO
    }
    return d128_pow_rnd_ctxnull(x, y, rounding, ctxnull)
}
