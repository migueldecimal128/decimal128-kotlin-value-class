// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.strip_s128sc_128

// stripTrailingZeros, an extended operation: removes up to maxToStrip trailing decimal
// zeros from a finite value's coefficient and raises its exponent by the same count,
// capped by the upward exponent room. The numeric value is unchanged; only the cohort
// representation differs. sqrt uses it for its GDAS ideal-exponent reduction.

// Returns this value with up to `maxToStrip` trailing decimal zeros
// removed from the coefficient, increasing `qExp` by the same count.
// The numeric value is unchanged.
//
// Non-finite values: infinities are returned unchanged; NaNs propagate
// (with sNaN quieted -- no flag raised under Quiet).
// Zeros collapse to the canonical zero with `qExp = 0`.
//
// - Parameter maxToStrip: Upper bound on zeros to remove. Defaults
//   to 99 which effectively means "strip all available".
internal fun d128_stripTrailingZeros(x: Decimal128, maxToStrip: Int): Decimal128 {
    return stripTrailingZerosImpl(x, maxToStrip, null)
}

internal fun d128_stripTrailingZeros_ctx(x: Decimal128, maxToStrip: Int, ctx: Context): Decimal128 {
    return stripTrailingZerosImpl(x, maxToStrip, ctx)
}

// Shared implementation. `ctx == nil` for Quiet, non-nil for ctx-aware.
internal fun stripTrailingZerosImpl(x: Decimal128, maxToStrip: Int, ctxnull: Context?): Decimal128 {
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(null, x)
    }
    if (d128_isInfinite(x)) {
        return x
    }
    if (d128_isZero(x)) {
        return d128_zero(d128_signFlag(x), 0)
    }
    if (maxToStrip <= 0) {
        return x
    }
    val xQ = d128_qExp(x)
    val effectiveMax = minOf(maxToStrip, 6111 - xQ)
    if (effectiveMax <= 0) {
        return x
    }
    val ss = strip_s128sc_128(x.ubdLo64, d128_hi49(x), effectiveMax)
    if (ss.stripCount == 0) {
        return x
    }
    return decimalFNZ_64x64(d128_signFlag(x), xQ + ss.stripCount, ss.strippedDw0, ss.strippedDw1)
}
