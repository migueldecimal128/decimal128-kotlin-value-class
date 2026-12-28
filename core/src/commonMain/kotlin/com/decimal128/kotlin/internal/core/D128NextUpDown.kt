// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128_pow10
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.sub_128_128x128
import com.decimal128.kotlin.internal.primitive.verify

// IEEE 754-2019 Section 5.3.1 nextUp / nextDown, plus the extreme finite-magnitude
// factories (maxFiniteMagnitude, minFiniteMagnitude). nextUp / nextDown return the
// immediately-larger / immediately-smaller representable value. The two are duals:
// nextDown(x) == -nextUp(-x). For finite values, the operation walks one ulp in the
// chosen direction. To handle decade boundaries cleanly (so that nextUp(0.99999...) ->
// 1.00000... in the natural cohort), the coefficient is first promoted to full
// precision (34 digits) by absorbing headroom from the representation, then the +-1
// step is applied. Carry across a decade boundary increments the exponent; underflow
// below the smallest subnormal collapses to zero or saturates depending on direction.

// The largest finite magnitude, (10^34 - 1) * 10^6111, with the given sign
// (also finalize's overflow saturation value).
internal fun maxFiniteMagnitude(sign: Boolean): Decimal128 {
    return decimalFNZ_128(sign, 6111, sub_128_128x128(pow10_128_dw0(34), pow10_128_dw1(34), 1L, 0L))
}

// The smallest finite (subnormal) magnitude, 1 * 10^-6176, with the given
// sign.
internal fun minFiniteMagnitude(sign: Boolean): Decimal128 {
    return decimalFNZ_64x64(sign, -6176, 1, 0)
}

// Returns the smallest representable value greater than `x`.
// IEEE 754-2019 Section 5.3.1 `nextUp`.
//
// - For finite values, walks one ulp toward +inf.
// - `+inf` returns `+inf`; `-inf` returns the most-negative finite.
// - `+0` and `-0` return the smallest positive subnormal.
// - A quiet NaN is returned unchanged.
// - A signaling NaN is quieted; under a context, `invalidOperation`
//   is signaled. Under Quiet (`ctx == nil`), no flag is raised.
internal fun d128_nextUp_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return nextUpOrDown_ctxnull(x, true, ctxnull)
}

// Returns the largest representable value smaller than `x`.
// IEEE 754-2019 Section 5.3.1 `nextDown`.
//
// - For finite values, walks one ulp toward -inf.
// - `-inf` returns `-inf`; `+inf` returns the most-positive finite.
// - `+0` and `-0` return the smallest negative subnormal magnitude.
// - A quiet NaN is returned unchanged.
// - A signaling NaN is quieted; under a context, `invalidOperation`
//   is signaled. Under Quiet (`ctx == nil`), no flag is raised.
internal fun d128_nextDown_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return nextUpOrDown_ctxnull(x, false, ctxnull)
}

internal fun nextUpOrDown_ctxnull(x: Decimal128, isUp: Boolean, ctxnull: Context?): Decimal128 {
    val signX = d128_signFlag(x)
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            // nextUp(+/-0) -> +minFinite; nextDown(+/-0) -> -minFinite.
            return minFiniteMagnitude(!isUp)
        }
        // FNZ: toward zero when sign matches direction, else away.
        if (signX == isUp) {
            return nextFnzTowardZero(x)
        } else {
            return nextFnzAwayFromZero(x)
        }
    }
    if (d128_isInfinite(x)) {
        if (signX == isUp) {
            return maxFiniteMagnitude(signX)
        }
        return x
    }
    verify("") { d128_isNaN(x) }
    if (d128_isQuietNaN(x)) {
        return x
    }
    if (ctxnull != null) {
        return ctxSignalSNanOperandFound_ctxnull(ctxnull, x)
    }
    return signalSNanOperandFound_quiet(x)
}

// Walk one ulp away from zero (increase magnitude).
internal fun nextFnzAwayFromZero(x: Decimal128): Decimal128 {
    verify("") { d128_isFiniteNonzero(x) }
    val signX = d128_signFlag(x)
    var qExp = d128_qExp(x)
    var coeff = d128_u128(x)

    val headroom = minOf(34 - d128_digitLen(x), qExp - (-6176))
    if (headroom > 0) {
        coeff = mulPow10_128_128(coeff.dw0, coeff.dw1, headroom)
        qExp -= headroom
    }

    coeff = add_128_128x128(coeff.dw0, coeff.dw1, 1L, 0L)

    // Carry across the decade boundary: 10^34 -> 10^33 with qExp+1.
    if (cmp_int_128x128_pow10(coeff.dw0, coeff.dw1, 34) == 0) {
        coeff = fromLoHi_128_64x64(pow10_128_dw0(33), pow10_128_dw1(33))
        qExp += 1
        if (qExp > 6111) {
            return d128_infinity(signX)
        }
    }
    return decimalFNZ_128(signX, qExp, coeff)
}

// Walk one ulp toward zero (decrease magnitude).
internal fun nextFnzTowardZero(x: Decimal128): Decimal128 {
    verify("") { d128_isFiniteNonzero(x) }
    val signX = d128_signFlag(x)
    var qExp = d128_qExp(x)
    var coeff = d128_u128(x)

    val headroom = minOf(34 - d128_digitLen(x), qExp - (-6176))
    if (headroom > 0) {
        coeff = mulPow10_128_128(coeff.dw0, coeff.dw1, headroom)
        qExp -= headroom
    }

    // Decade-boundary: if coefficient is exactly 10^33 with exponent room, drop a
    // decade to the full 34-digit form before decrementing.
    if (cmp_int_128x128_pow10(coeff.dw0, coeff.dw1, 33) == 0 && qExp > -6176) {
        coeff = fromLoHi_128_64x64(pow10_128_dw0(34), pow10_128_dw1(34))
        qExp -= 1
    }
    coeff = sub_128_128x128(coeff.dw0, coeff.dw1, 1L, 0L)
    if (isZero_bool_128(coeff.dw0, coeff.dw1)) {
        return d128_zero(signX, qExp)
    }
    return decimalFNZ_128(signX, qExp, coeff)
}
