// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.cmp_int_320x320
import com.decimal128.kotlin.internal.primitive.digitLen_320
import com.decimal128.kotlin.internal.primitive.divPow10_checked_q320res
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.mul_320_192x192
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import com.decimal128.kotlin.internal.primitive.verify
import kotlin.math.max
import kotlin.math.min

// D48 fused multiply-add (round-half-even): x * y + c in one rounding step. The
// product is an exact U320 (<= 96 digits); d48_addWide aligns it against c and rounds
// once. Sizing (D48ZigPrototypeWorkOrder.md Section 2): the like-sign sum stays
// < 10^96, the unlike-sign shift fills U320 to 96 digits. There is no exact-alignment
// shortcut: it measured no gain.

private fun d48_addWideLikeSign(sign: Boolean, mQ: Int, mCoeff: U320, nQ: Int, nCoeff: U320): D48 {
    val qDelta = mQ - nQ
    verify("") { qDelta >= 0 }
    val mDigitLen = digitLen_320(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3, mCoeff.dw4)
    val headroom = max(0, 48 - mDigitLen)
    val shiftLeft = min(qDelta, headroom)
    val mAligned = if (shiftLeft == 0) {
        mCoeff
    } else {
        mulPow10_320(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3, mCoeff.dw4, shiftLeft)
    }
    val qAlign = mQ - shiftLeft
    val gap = qAlign - nQ
    verify("") { gap >= 0 }
    val qr = divPow10_checked_q320res(nCoeff.dw0, nCoeff.dw1, nCoeff.dw2, nCoeff.dw3, nCoeff.dw4, gap)
    val coeffSum = add_320_320x320(
        mAligned.dw0, mAligned.dw1, mAligned.dw2, mAligned.dw3, mAligned.dw4,
        qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4
    )   // < 10^96 (sizing Section 2)
    return d48_finalize_320(sign, qAlign, coeffSum, qr.residue)
}

private fun d48_addWideUnlikeSign(
    mSign: Boolean, mQ: Int, mCoeff: U320, nSign: Boolean, nQ: Int, nCoeff: U320
): D48 {
    val qDelta = mQ - nQ
    verify("") { qDelta >= 0 }
    val mDigitLen = digitLen_320(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3, mCoeff.dw4)
    // Shift m left as far as U320 capacity (96 digits) allows: exact when
    // cancellation can matter.
    val headroom = max(0, 96 - mDigitLen)
    val shiftLeft = min(qDelta, headroom)
    val mAligned = if (shiftLeft == 0) {
        mCoeff
    } else {
        mulPow10_320(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3, mCoeff.dw4, shiftLeft)
    }
    val qAlign = mQ - shiftLeft
    val gap = qAlign - nQ
    verify("") { gap >= 0 }
    val qr = divPow10_checked_q320res(nCoeff.dw0, nCoeff.dw1, nCoeff.dw2, nCoeff.dw3, nCoeff.dw4, gap)
    val residue = qr.residue
    val c = cmp_int_320x320(
        mAligned.dw0, mAligned.dw1, mAligned.dw2, mAligned.dw3, mAligned.dw4,
        qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4
    )
    if ((c == 0) && (residue == RESIDUE_EXACT)) {
        return D48_ZERO
    }
    if (c < 0) {
        // |n| > |m|: the result takes n's sign; m was exact, no inversion.
        val d = sub_320_320x320(
            qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4,
            mAligned.dw0, mAligned.dw1, mAligned.dw2, mAligned.dw3, mAligned.dw4
        )
        return d48_finalize_320(nSign, qAlign, d, residue)
    }
    val diff = sub_320_320x320(
        mAligned.dw0, mAligned.dw1, mAligned.dw2, mAligned.dw3, mAligned.dw4,
        qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4
    )
    // |m| >= |n|: the result takes m's sign; a non-exact n-residue means diff
    // is one ULP too large by a sub-ULP amount -- decrement and invert the
    // residue.
    if (residue == RESIDUE_EXACT) {
        return d48_finalize_320(mSign, qAlign, diff, RESIDUE_EXACT)
    }
    val dec = sub_320_320x320(diff.dw0, diff.dw1, diff.dw2, diff.dw3, diff.dw4, 1L, 0L, 0L, 0L, 0L)
    return d48_finalize_320(mSign, qAlign, dec, residueSubtractionInverse(residue))
}

// prod + c for an exact wide product (sign, qExp, U320 coefficient) and a
// value c, rounded once. Also exp's range reduction x - n*ln10.
internal fun d48_addWide(
    prodSign: Boolean, prodQ: Int, prodCoeff: U320, cSign: Boolean, cQ: Int, cCoeff: U320
): D48 {
    // m = the side with the larger qExp; n = the other.
    if (prodQ >= cQ) {
        if (prodSign == cSign) {
            return d48_addWideLikeSign(prodSign, prodQ, prodCoeff, cQ, cCoeff)
        }
        return d48_addWideUnlikeSign(prodSign, prodQ, prodCoeff, cSign, cQ, cCoeff)
    }
    if (prodSign == cSign) {
        return d48_addWideLikeSign(cSign, cQ, cCoeff, prodQ, prodCoeff)
    }
    return d48_addWideUnlikeSign(cSign, cQ, cCoeff, prodSign, prodQ, prodCoeff)
}

// D48 fused multiply-add (ties-to-even): x*y + c with one rounding.
internal fun d48_fma(x: D48, y: D48, c: D48): D48 {
    val prod = mul_320_192x192(x.coeffDw0, x.coeffDw1, x.coeffDw2, y.coeffDw0, y.coeffDw1, y.coeffDw2)
    if (prod.isZero()) {
        return c   // x*y == 0: the result is exactly c
    }
    val prodSign = d48_signFlag(x) != d48_signFlag(y)
    val prodQ = d48_qExp(x) + d48_qExp(y)
    if (d48_isZero(c)) {
        return d48_finalize_320(prodSign, prodQ, prod, RESIDUE_EXACT)
    }
    return d48_addWide(
        prodSign, prodQ, prod, d48_signFlag(c), d48_qExp(c),
        U320(c.coeffDw0, c.coeffDw1, c.coeffDw2, 0L, 0L)
    )
}
