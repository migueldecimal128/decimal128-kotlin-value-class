// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128

// IEEE 754 Section 5.10 totalOrder, and totalOrderMag on |x| and |y|. Ordering (least
// to greatest):
//   -qNaN < -sNaN < -Inf < -finite < -0 < +0 < +finite < +Inf < +sNaN < +qNaN
// Within a finite cohort: for positives, smaller exponent comes first (1.0 < 1.00);
// for negatives, larger exponent comes first (-1.00 < -1.0). NaNs are ordered by
// payload (sign-adjusted).

// Returns `true` iff `x` totalOrders before-or-equal-to `other`.
internal fun d128_isTotallyOrdered(x: Decimal128, other: Decimal128): Boolean {
    return d128_cmpTotal(x, other) <= 0
}

// Returns `true` iff `|x|` totalOrders before-or-equal-to `|other|`.
internal fun d128_isTotallyOrderedMag(x: Decimal128, other: Decimal128): Boolean {
    return d128_cmpTotalMag(x, other) <= 0
}

// Internal: returns negative / 0 / positive, like memcmp.
internal fun d128_cmpTotal(x: Decimal128, y: Decimal128): Int {
    val xSignMask = d128_signMask(x) // 0 or -1
    val ySignMask = d128_signMask(y)
    if (xSignMask != ySignMask) {
        // x negative, y non-negative -> x first (-1); else +1
        return (xSignMask shl 1) + 1
    }
    val cmpMag = d128_cmpTotalMag(x, y)
    return negateForSign(cmpMag, xSignMask)
}

internal fun d128_cmpTotalMag(x: Decimal128, y: Decimal128): Int {
    val xNaN = d128_isNaN(x)
    val yNaN = d128_isNaN(y)
    if (!xNaN && !yNaN) {
        return cmpTotalMagNotNaN(x, y)
    }
    return cmpTotalMagNaN(x, y, xNaN, yNaN)
}

private fun cmpTotalMagNotNaN(x: Decimal128, y: Decimal128): Int {
    if (d128_isFiniteNonzero(x) && d128_isFiniteNonzero(y)) {
        return cmpTotalMagFnzFnz(x, y)
    }
    if (d128_isInfinite(x)) {
        return if (d128_isInfinite(y)) 0 else 1
    }
    if (d128_isInfinite(y)) {
        return -1
    }
    // No INF, no NaN. FNZ has greater magnitude than ZER.
    if (d128_isFiniteNonzero(x)) {
        return 1
    }
    if (d128_isFiniteNonzero(y)) {
        return -1
    }
    verify("") { d128_isZero(x) && d128_isZero(y) }
    return cmpInt(d128_qExp(x), d128_qExp(y))
}

private fun cmpTotalMagFnzFnz(x: Decimal128, y: Decimal128): Int {
    val cmpMag = cmpMagFnzFnz(x, y)
    val cmpExp = cmpInt(d128_qExp(x), d128_qExp(y))
    // If magnitudes are equal (same cohort), tie-break on exponent.
    // Branchless: mask = -1 iff cmpMag == 0, else 0.
    val cmpMagIsZeroMask = (cmpMag or -cmpMag).inv() shr 31
    return cmpMag or (cmpExp and cmpMagIsZeroMask)
}

private fun cmpTotalMagNaN(x: Decimal128, y: Decimal128, xNaN: Boolean, yNaN: Boolean): Int {
    verify("") { xNaN || yNaN }
    if (!xNaN) {
        return -1 // non-NaN < NaN in magnitude
    }
    if (!yNaN) {
        return 1
    }
    // Both NaN. sNaN sorts after qNaN in the positive half.
    val xSNAN = d128_isSignaling(x)
    val ySNAN = d128_isSignaling(y)
    if (xSNAN != ySNAN) {
        return if (xSNAN) -1 else 1
    }
    val xPayload = d128_nanPayload(x)
    val yPayload = d128_nanPayload(y)
    return cmp_int_128x128(xPayload.dw0, xPayload.dw1, yPayload.dw0, yPayload.dw1)
}

private fun cmpInt(a: Int, b: Int): Int {
    if (a < b) {
        return -1
    }
    if (a > b) {
        return 1
    }
    return 0
}

// (cmp ^ signMask) - signMask: cmp when signMask == 0, -cmp when signMask ==
// -1.
private fun negateForSign(cmp: Int, signMask: Int): Int {
    return (cmp xor signMask) - signMask
}
