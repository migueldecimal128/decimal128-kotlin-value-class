// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.cmp_int_320_pow10
import com.decimal128.kotlin.internal.primitive.cmp_int_320x320
import com.decimal128.kotlin.internal.primitive.divPow10_q320res
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.residueFromRemainderPow10_320
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import com.decimal128.kotlin.internal.primitive.verify
import kotlin.math.min

// D48 add/subtract (round-half-even, no flags): aligns the operands by exponent,
// folding the smaller operand's shifted-out digits into a residue, then routes through
// d48_finalize_320. Intermediates are U320.

// D48 add/subtract (ties-to-even, no flags). Mirrors D38AddSub: aligns
// operands by exponent, folding the smaller operand's shifted-out digits into a
// residue, then routes through d48_finalize_320. Intermediates are U320.
internal fun d48_add(x: D48, y: D48): D48 {
    // A zero operand must short-circuit: the alignment paths would shift the
    // non-zero operand down and shred its precision.
    if (d48_isZero(y)) {
        return x
    }
    if (d48_isZero(x)) {
        return y
    }
    if (x.qExpAndSignBit == y.qExpAndSignBit) {
        return d48_addAlignedLikeSign(x, y)
    }
    if (d48_qExp(x) == d48_qExp(y)) {
        return d48_addAlignedUnlikeSign(x, y)
    }
    if (d48_signFlag(x) == d48_signFlag(y)) {
        return d48_addUnalignedLikeSign(x, y)
    }
    return d48_addUnalignedUnlikeSign(x, y)
}

internal fun d48_subtract(x: D48, y: D48): D48 {
    return d48_add(x, d48_negated(y))
}

private fun d48_addAlignedLikeSign(x: D48, y: D48): D48 {
    val sum = add_320_320x320(
        x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L
    )
    if (cmp_int_320_pow10(sum.dw0, sum.dw1, sum.dw2, sum.dw3, sum.dw4, 48) < 0) {
        return D48(x.qExpAndSignBit, sum.dw0, sum.dw1, sum.dw2)
    }
    return d48_finalize_320(d48_signFlag(x), d48_qExp(x), sum, RESIDUE_EXACT)
}

private fun d48_addAlignedUnlikeSign(x: D48, y: D48): D48 {
    verify("") { d48_qExp(x) == d48_qExp(y) }
    verify("") { d48_signFlag(x) != d48_signFlag(y) }
    val c = cmp_int_320x320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L)
    if (c == 0) {
        return D48_ZERO
    }
    val swap = c < 0   // |x| < |y|: flip the sign
    val diff = if (swap) {
        sub_320_320x320(y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L, x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L)
    } else {
        sub_320_320x320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L)
    }
    return D48(x.qExpAndSignBit xor (if (swap) 1 else 0), diff.dw0, diff.dw1, diff.dw2)
}

private fun d48_addUnalignedLikeSign(x: D48, y: D48): D48 {
    verify("") { d48_digitLen(x) <= 48 && d48_digitLen(y) <= 48 }
    verify("") { d48_qExp(x) != d48_qExp(y) }
    verify("") { d48_signFlag(x) == d48_signFlag(y) }
    val m: D48
    val n: D48
    if (d48_qExp(x) > d48_qExp(y)) {
        m = x
        n = y
    } else {
        m = y
        n = x
    }
    val mQ = d48_qExp(m)
    val nQ = d48_qExp(n)
    val mDigitLen = d48_digitLen(m)
    val nDigitLen = d48_digitLen(n)
    val qDelta = mQ - nQ
    verify("") { qDelta > 0 }
    val headroom = 48 - mDigitLen
    val shiftLeft = min(headroom, qDelta)
    var z = mulPow10_320(m.coeffDw0, m.coeffDw1, m.coeffDw2, 0L, 0L, shiftLeft)
    val qAlign = mQ - shiftLeft
    val shiftRight = qAlign - nQ
    val residue: Int
    if (shiftRight == 0) {
        verify("") { shiftLeft > 0 }
        z = add_320_320x320(z.dw0, z.dw1, z.dw2, z.dw3, z.dw4, n.coeffDw0, n.coeffDw1, n.coeffDw2, 0L, 0L)
        residue = RESIDUE_EXACT
    } else if (shiftRight > nDigitLen) {
        residue = if (d48_isZero(n)) RESIDUE_EXACT else RESIDUE_LT_HALF
    } else if (shiftRight == nDigitLen) {
        // n drops entirely: its residue against 10^nDigitLen (<= 10^48).
        residue = residueFromRemainderPow10_320(n.coeffDw0, n.coeffDw1, n.coeffDw2, 0L, 0L, nDigitLen)
    } else {
        val qr = divPow10_q320res(n.coeffDw0, n.coeffDw1, n.coeffDw2, 0L, 0L, shiftRight)
        residue = qr.residue
        z = add_320_320x320(
            z.dw0, z.dw1, z.dw2, z.dw3, z.dw4, qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4
        )
    }
    return d48_finalize_320(d48_signFlag(m), qAlign, z, residue)
}

private fun d48_addUnalignedUnlikeSign(x: D48, y: D48): D48 {
    verify("") { d48_qExp(x) != d48_qExp(y) }
    verify("") { d48_signFlag(x) != d48_signFlag(y) }
    val cmp = d48_cmpMag(x, y)
    if (cmp > 0) {
        return d48_subMagUnalignedFnzFnz(d48_signFlag(x), x, y)
    } else if (cmp < 0) {
        return d48_subMagUnalignedFnzFnz(d48_signFlag(y), y, x)
    }
    return D48_ZERO
}

// |m| - |s| with sign zSign, for qExp(m) != qExp(s) and |m| > |s|.
internal fun d48_subMagUnalignedFnzFnz(zSign: Boolean, m: D48, s: D48): D48 {
    verify("") { d48_qExp(m) != d48_qExp(s) }
    verify("") { d48_cmpMag(m, s) > 0 }
    val mQ = d48_qExp(m)
    val mDigitLen = d48_digitLen(m)
    val sQ = d48_qExp(s)
    val sDigitLen = d48_digitLen(s)
    val gap = mQ - sQ
    if (gap < 0) {
        // |m| > |s| but qExp(m) < qExp(s): scale s up to m's qExp (exact, fits).
        val sUp = mulPow10_320(s.coeffDw0, s.coeffDw1, s.coeffDw2, 0L, 0L, -gap)
        val diff = sub_320_320x320(
            m.coeffDw0, m.coeffDw1, m.coeffDw2, 0L, 0L, sUp.dw0, sUp.dw1, sUp.dw2, sUp.dw3, sUp.dw4
        )
        verify("") { cmp_int_320_pow10(diff.dw0, diff.dw1, diff.dw2, diff.dw3, diff.dw4, 48) < 0 }
        return D48(zSign, mQ, diff.dw0, diff.dw1, diff.dw2)
    }
    verify("") { mDigitLen <= 48 }
    verify("") { sDigitLen <= 48 }
    val headroomWithGuard = 1 + 48 - mDigitLen
    val shiftMLeft = min(gap, headroomWithGuard)
    var z = mulPow10_320(m.coeffDw0, m.coeffDw1, m.coeffDw2, 0L, 0L, shiftMLeft)
    val qAlign = mQ - shiftMLeft
    val shiftSRight = qAlign - sQ
    verify("") { shiftSRight >= 0 }
    val residue: Int
    if (shiftSRight == 0) {
        z = sub_320_320x320(z.dw0, z.dw1, z.dw2, z.dw3, z.dw4, s.coeffDw0, s.coeffDw1, s.coeffDw2, 0L, 0L)
        residue = RESIDUE_EXACT
    } else if (shiftSRight >= sDigitLen) {
        if (shiftSRight > sDigitLen) {
            residue = RESIDUE_GT_HALF
        } else {
            // s drops entirely: its residue against 10^sDigitLen (<= 10^48).
            residue = residueSubtractionInverse(
                residueFromRemainderPow10_320(s.coeffDw0, s.coeffDw1, s.coeffDw2, 0L, 0L, sDigitLen)
            )
        }
        verify("") { residue != RESIDUE_EXACT }
        z = sub_320_320x320(z.dw0, z.dw1, z.dw2, z.dw3, z.dw4, 1L, 0L, 0L, 0L, 0L)
    } else {
        val qr = divPow10_q320res(s.coeffDw0, s.coeffDw1, s.coeffDw2, 0L, 0L, shiftSRight)
        z = sub_320_320x320(
            z.dw0, z.dw1, z.dw2, z.dw3, z.dw4, qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4
        )
        residue = residueSubtractionInverse(qr.residue)
        if (qr.residue != RESIDUE_EXACT) {
            z = sub_320_320x320(z.dw0, z.dw1, z.dw2, z.dw3, z.dw4, 1L, 0L, 0L, 0L, 0L)
        }
    }
    return d48_finalize_320(zSign, qAlign, z, residue)
}
