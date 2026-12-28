// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 rootn(x, n) = x^(1/n) for an integer n != 0. n = 1 is x
// itself, n = 2 a square root and n = -1 a reciprocal: one correctly rounded operation
// each. Any other n is computed in multiple precision to as many digits as the rounding
// needs (MultiPrecisionElementary, Go's math/decimal method), then rounded once:
// correctly rounded in every rounding direction. An exact root takes the preferred
// exponent floor(Q(x) / n).

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_divide_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.D128_NEG_INFINITY
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_sqrt_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.InvalidCause
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D128_ROOTN_ONE: Decimal128 = d128_fromInt64(1L)

internal fun d128_rootn_tte(x: Decimal128, n: Int): Decimal128 {
    return d128_rootn_rnd_ctxnull(x, n, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_rootn_rnd(x: Decimal128, n: Int, rnd: Int): Decimal128 {
    return d128_rootn_rnd_ctxnull(x, n, rnd, null)
}
internal fun d128_rootn_ctx(x: Decimal128, n: Int, ctx: Context): Decimal128 {
    return d128_rootn_rnd_ctxnull(x, n, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 rootn(x, n) = x^(1/n) for integer n != 0, correctly rounded.
internal fun d128_rootn_rnd_ctxnull(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_rootn_rnd_ctxnull(x, n, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (n == 0) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.ROOTN_BAD_ARGS)
    }
    val xSign = d128_signFlag(x)
    val nIsOdd = (n and 1) != 0

    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            // rootn(+-0, n): n < 0 -> +-inf (divideByZero); n > 0 -> +-0. Sign
            // carries only for odd n.
            val resultSign = nIsOdd && xSign
            if (n < 0) {
                return ctxSignalDivByZero_ctxnull(ctxnull, resultSign)
            }
            return d128_zero(resultSign, 0)
        }
        if (xSign && !nIsOdd) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.ROOTN_BAD_ARGS) // even root of negative
        }
        return rootnFNZ(x, n, rounding, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    if (xSign && nIsOdd) {
        return if (n < 0) d128_zero(true, 0) else D128_NEG_INFINITY // -inf, odd n
    }
    if (xSign) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.ROOTN_BAD_ARGS) // -inf, even n
    }
    return if (n < 0) D128_ZERO else D128_POS_INFINITY // +inf
}

private fun rootnFNZ(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    when (n) {
        1 -> return x
        2 -> return d128_sqrt_rnd_ctxnull(x, rounding, ctxnull)
        -1 -> return d128_divide_rnd_ctxnull(D128_ROOTN_ONE, x, rounding, ctxnull)
    }
    return roundUnroundedResult_ctxnull(multiPrecisionRootn128(unpackedFromD128(x), n.toLong()), rounding, ctxnull)
}
