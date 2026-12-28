// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 compound(x, n) = (1+x)^n, Go's math/decimal Compound: the
// special cases and the exact powers decided from the coefficients, and the rest
// computed in multiple precision (MultiPrecisionElementary) and rounded once, so that
// the results are Go's bit for bit under ties to even. Go rounds only to nearest with
// ties to even; the other rounding directions round the same 37 digits and sticky bit,
// which serve any direction. The flags are decimal128-c's: an x below -1 (and -inf) is
// an invalid operation, -1 to a negative power a division by zero, and the rounding
// signals inexact, overflow and underflow.

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isQuietNaN
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.InvalidCause
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

internal fun d128_compound_tte(x: Decimal128, n: Int): Decimal128 {
    return d128_compound_rnd_ctxnull(x, n, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_compound_rnd(x: Decimal128, n: Int, rnd: Int): Decimal128 {
    return d128_compound_rnd_ctxnull(x, n, rnd, null)
}
internal fun d128_compound_ctx(x: Decimal128, n: Int, ctx: Context): Decimal128 {
    return d128_compound_rnd_ctxnull(x, n, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 compound(x, n) = (1 + x)^n for x >= -1 and integer n,
// correctly rounded.
internal fun d128_compound_rnd_ctxnull(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_compound_rnd_ctxnull(x, n, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x)) {
        // compound(x, 0) is 1 for a quiet NaN (IEEE 754-2019 §9.2).
        if (n == 0 && d128_isQuietNaN(x)) {
            return d128_fromInt64(1L)
        }
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    val r = multiPrecisionCompound128(unpackedFromD128(x), n.toLong())
    if (r.value.kind == UNPACKED_NAN) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.COMPOUND_X_LT_NEG_ONE)
    }
    if (r.value.kind == UNPACKED_INFINITY) {
        if (!d128_isInfinite(x)) {
            return ctxSignalDivByZero_ctxnull(ctxnull, false) // (1 + -1)^(n<0)
        }
        return D128_POS_INFINITY // (1 + inf)^(n>0)
    }
    // r has 37 digits when sticky is set, so the rounding drops at least three and the
    // fraction below its last digit only breaks a tie among them.
    return roundUnroundedResult_ctxnull(r, rounding, ctxnull)
}
