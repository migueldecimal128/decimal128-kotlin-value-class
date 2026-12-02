// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x64
import com.decimal128.kotlin.internal.primitive.divPow10_checked_q320res
import com.decimal128.kotlin.internal.primitive.divPow10_q320res
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.ucmp_int_64x64

// D48 round-to-integral (ties-to-away and toward-negative) and the exact D48 -> Long
// conversion used by the integer-exponent math kernels.

// Rounds x to an integral value, ties away from zero (the exp range reduction).
internal fun d48_roundToIntegralTiesToAway(x: D48): D48 {
    val q = d48_qExp(x)
    if (q >= 0) {
        return x   // already integral
    }
    val sign = d48_signFlag(x)
    if (d48_isZero(x)) {
        return D48(sign, 0, 0L, 0L, 0L)
    }
    val qr = divPow10_checked_q320res(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, -q)
    var quot = qr.quot()
    if (qr.residue == RESIDUE_HALF || qr.residue == RESIDUE_GT_HALF) {
        quot = add_320_320x64(quot.dw0, quot.dw1, quot.dw2, quot.dw3, quot.dw4, 1L)   // ties away from zero
    }
    return d48_fromSignQExp_160(sign, 0, quot.u192())
}

// floor(x): positive truncates toward zero; negative with any remainder steps
// one more negative (magnitude + 1).
internal fun d48_roundToIntegralTowardNegative(x: D48): D48 {
    val q = d48_qExp(x)
    if (q >= 0) {
        return x   // already integral
    }
    val sign = d48_signFlag(x)
    if (d48_isZero(x)) {
        return D48(sign, 0, 0L, 0L, 0L)
    }
    val qr = divPow10_checked_q320res(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, -q)
    var quot = qr.quot()
    if (sign && (qr.residue != RESIDUE_EXACT)) {
        quot = add_320_320x64(quot.dw0, quot.dw1, quot.dw2, quot.dw3, quot.dw4, 1L)
    }
    return d48_fromSignQExp_160(sign, 0, quot.u192())
}

// Returns x's exact integer value when x is an exact integer in Long range;
// otherwise the sentinel `Long.MIN_VALUE`.
internal fun d48_toLongOrMin(x: D48): Long {
    if (d48_isZero(x)) {
        return 0L
    }
    val q = d48_qExp(x)
    val sign = d48_signFlag(x)
    val digitLen = d48_digitLen(x)
    val mag: U320
    if (q == 0) {
        mag = U320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L)
    } else if (q > 0) {
        if (q > 18) {
            return Long.MIN_VALUE
        }
        mag = mulPow10_320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, q)   // <= 66 digits, fits U320
    } else {
        val dropDigits = -q
        if (dropDigits >= digitLen) {
            return Long.MIN_VALUE   // |x| < 1
        }
        val qr = divPow10_q320res(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, dropDigits)
        if (qr.residue != RESIDUE_EXACT) {
            return Long.MIN_VALUE
        }
        mag = qr.quot()
    }
    if ((mag.dw1 or mag.dw2 or mag.dw3 or mag.dw4) != 0L) {
        return Long.MIN_VALUE   // >= 2^64
    }
    val m = mag.dw0
    if (sign) {
        // m > 2^63 (unsigned) is out of range; m == 2^63 is Long.MIN_VALUE itself.
        if (ucmp_int_64x64(m, Long.MIN_VALUE) > 0) {
            return Long.MIN_VALUE
        }
        return -m
    }
    if (m < 0L) {
        return Long.MIN_VALUE   // > Long.MAX_VALUE
    }
    return m
}
