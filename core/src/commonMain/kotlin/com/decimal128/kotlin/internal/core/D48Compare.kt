// SPDX-License-Identifier: MIT

// Magnitude comparison over D48: -1 / 0 / +1. The scientific exponents are compared
// first (exact for nonzero values), so any exponent gap is safe; alignment then needs
// at most 47 extra digits.

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.cmp_int_320x320
import com.decimal128.kotlin.internal.primitive.mulPow10_320

// Magnitude comparison over D48: -1 / 0 / +1.
//
// One deliberate difference from d38_cmpMag: D38 aligns by multiplying the
// larger-exponent coefficient up, which needs the exponent gap to fit the wide
// type. D48 first compares scientific
// exponents (exact for nonzero values), so any gap is safe; alignment then
// needs at most 47 extra digits.
internal fun d48_cmpMag(x: D48, y: D48): Int {
    val xZero = d48_isZero(x)
    val yZero = d48_isZero(y)
    if (xZero || yZero) {
        return (if (xZero) 0 else 1) - (if (yZero) 0 else 1)
    }
    val xs = d48_sciExp(x)
    val ys = d48_sciExp(y)
    if (xs != ys) {
        return if (xs > ys) 1 else -1
    }
    // Same leading-digit position: |qDelta| = |digitLen difference| <= 47.
    val qDelta = d48_qExp(x) - d48_qExp(y)
    if (qDelta >= 0) {
        val xa = mulPow10_320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, qDelta)
        return cmp_int_320x320(xa.dw0, xa.dw1, xa.dw2, xa.dw3, xa.dw4, y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L)
    }
    val ya = mulPow10_320(y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L, -qDelta)
    return cmp_int_320x320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, ya.dw0, ya.dw1, ya.dw2, ya.dw3, ya.dw4)
}
