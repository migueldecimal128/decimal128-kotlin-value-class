// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.SQUARE_ROOT_OF_NEG_FINITE_NON_ZERO
import com.decimal128.kotlin.internal.core.InvalidCause.SQUARE_ROOT_OF_NEG_INFINITY
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U256
import com.decimal128.kotlin.internal.primitive.udiv128Pow10

// IEEE 754-2019 Section 5.4.1 squareRoot. The dispatch handles the special classes;
// the finite non-zero magnitude is computed by sqrtMagnitudeFnz_ctxnull as an exact
// integer square root in the unsigned-integer domain, which yields a correctly-rounded
// result for every input. An exact (perfect-square) result is then reduced toward the
// GDAS ideal exponent floor(Q/2).

internal fun d128_sqrt_tte(x: Decimal128): Decimal128 {
    return d128_sqrt_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_sqrt_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_sqrt_rnd_ctxnull(x, rnd, null)
}

internal fun d128_sqrt_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_sqrt_rnd_ctxnull(x, ctx.round, ctx)
}

internal fun d128_sqrt_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_sqrt_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            // squareRoot(+/-0) = +/-0; exponent floor(Q/2).
            return d128_zero(d128_signFlag(x), d128_qExp(x) shr 1)
        }
        if (d128_signFlag(x)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, SQUARE_ROOT_OF_NEG_FINITE_NON_ZERO)
        }
        return sqrtMagnitudeFnz_ctxnull(x, rounding, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, SQUARE_ROOT_OF_NEG_INFINITY)
    }
    return D128_POS_INFINITY
}

// Square root of a positive, finite, non-zero value, correctly rounded.
//
// The coefficient is scaled to a 75-76 digit integer `R` (parity chosen so
// `(scaleUp - rQExp)` is even, keeping the exponent halving exact). Its exact
// integer floor root `s = floor(sqrtR)` then has 38 digits -- 34 for the result
// plus 4 guard digits -- and the exact remainder `rem = R - s^2` gives the
// residue for the final round. `R`, `s^2` and the Newton intermediates all
// stay below U256's 1.157*10^77 ceiling.
private fun sqrtMagnitudeFnz_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val f = sqrtFloorScaled(d128_u128(x), d128_qExp(x), d128_digitLen(x))
    val result = finalize_256_ctxnull(false, f.resultQExp, f.s, f.residue, rounding, ctxnull)

    // GDAS ideal exponent floor(Q/2): reduce toward it ONLY for exact results (a
    // perfect square whose root fits in <=34 digits). Inexact results keep full
    // precision.
    val isExact = (f.residue == RESIDUE_EXACT) && isMultipleOfPow10_4(f.s)
    if (isExact) {
        val maxToStrip = (d128_qExp(x) shr 1) - d128_qExp(result)
        if (maxToStrip > 0) {
            return d128_stripTrailingZeros(result, maxToStrip)
        }
    }
    return result
}

// True iff `s` is divisible by 10^4. Since `s` is always exactly 38 digits,
// this holds exactly when its root reduces to <=34 significant digits.
private fun isMultipleOfPow10_4(s: U256): Boolean {
    var rem = s.dw3 - udiv128Pow10(0L, s.dw3, 4) * 10000L
    rem = s.dw2 - udiv128Pow10(rem, s.dw2, 4) * 10000L
    rem = s.dw1 - udiv128Pow10(rem, s.dw1, 4) * 10000L
    return s.dw0 - udiv128Pow10(rem, s.dw0, 4) * 10000L == 0L
}
