// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.MAGNITUDE_SUBTRACTION_OF_INFINITIES
import com.decimal128.kotlin.internal.core.InvalidCause.MUL_ZERO_BY_INFINITY
import com.decimal128.kotlin.internal.core.InvalidCause.SNAN_OPERAND
import com.decimal128.kotlin.internal.primitive.digitLen_int_256
import com.decimal128.kotlin.internal.primitive.mulPow10_256_256
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.add_256_256x256
import com.decimal128.kotlin.internal.primitive.subAbs_d256swap_256x256
import com.decimal128.kotlin.internal.primitive.sub_256_256x256
import com.decimal128.kotlin.internal.primitive.mul_256_128x128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.Diff256Swap
import com.decimal128.kotlin.internal.primitive.Quot256Residue
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256

// Fused multiply-add: x * y + a with a single rounding (IEEE 754-2019).
// `d128_fma_rnd_ctxnull` is the general body; the `_tte`, `_rnd` and `_ctx` forms are
// thin specializations. The fast path (product fits in 128 bits, exponent in range, a
// finite) makes the product an exact D128 and reuses add. The slow path keeps the
// product as a wide U256, widens a to U256, aligns, adds and finalizes once, so the
// whole fma rounds exactly once.

// `d128_fma_rnd_ctxnull` is the general body; the `_tte` (bare), `_rnd`,
// and `_ctx` forms are thin specializations.
internal fun d128_fma_rnd_ctxnull(x: Decimal128, y: Decimal128, a: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_fma_rnd_ctxnull(x, y, a, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    // Fast path: product fits in 128 bits, exponent in range, all finite.
    // x and y must be checked too: a special's qExp is an encoding code, and a
    // zero coefficient makes the product "fit", so the range test alone lets
    // Inf/NaN times a low-exponent zero through (CairoVectorsWorkOrder.md §3.2).
    val prod = mul_256_128x128(x.ubdLo64, d128_hi49(x), y.ubdLo64, d128_hi49(y))
    val prodQExp = d128_qExp(x) + d128_qExp(y)
    val prodSignFlag = d128_signFlag(x) != d128_signFlag(y)
    if (((prod.dw3 or prod.dw2) == 0L && ushr_64_64(prod.dw1, 48) == 0L) &&
        prodQExp >= -6176 && prodQExp <= 6111 &&
        d128_isFinite(x) && d128_isFinite(y) && d128_isFinite(a)) {
        val product = Decimal128(prodSignFlag, prodQExp, U128(prod.dw0, prod.dw1))
        return d128_add_rnd_ctxnull(product, a, rounding, ctxnull)
    }
    return fmaSlow_rnd_ctxnull(x, y, a, U128(prod.dw2, prod.dw3), U128(prod.dw0, prod.dw1), rounding, ctxnull)
}

// d128_fma_tte is the ties-to-even x * y + a without a context, in one frame for finite
// nonzero operands (GoUbdKernelGapWorkOrder.md, FMA). The product p is formed exactly (up
// to 68 digits); m is the operand with the larger exponent and n the other, G apart.
//
//   - Exact alignment (digits(m) + G <= 76): m * 10^G +- n is exact in four words at n's
//     exponent, and is rounded once to 34 digits: half of 10^j is added and one reciprocal
//     division by 10^j (divRemPow10_256) gives the quotient; a zero remainder is a tie
//     (made even). An exact cancellation is +0.
//   - The addend far above the product (m = a, past exact alignment): a is scaled to 34
//     digits and p / 10^d, rounded half up the same way, is added or subtracted, as in
//     d128_add_tte's rounding path; a sum of 35 digits is rounded once more from the
//     truncated sum and whether anything below is nonzero.
//
// A product of at most 112 bits is packed and added by d128_add_tte. Everything else
// (specials, zeros, a product far above the addend, results that leave the format or lose
// a digit) goes to d128_fma_rnd_ctxnull, which gives the same value there.
internal fun d128_fma_tte(x: Decimal128, y: Decimal128, a: Decimal128): Decimal128 {
    val xl = x.ubdLo64
    val xh = d128_hi49(x)
    val yl = y.ubdLo64
    val yh = d128_hi49(y)
    val al = a.ubdLo64
    val ah = d128_hi49(a)
    if (!d128_bothFinite(x, y) || !d128_isFinite(a) || (xl or xh) == 0L || (yl or yh) == 0L || (al or ah) == 0L) {
        return d128_fma_rnd_ctxnull(x, y, a, ROUND_TIES_TO_EVEN, null)
    }
    // The product, four words.
    val p0 = xl * yl
    val g00 = umulHi_64_64x64(xl, yl)
    val f01 = xl * yh
    val g01 = umulHi_64_64x64(xl, yh)
    val f10 = xh * yl
    val g10 = umulHi_64_64x64(xh, yl)
    val f11 = xh * yh
    val g11 = umulHi_64_64x64(xh, yh)
    var t = g00 + f01
    var k1 = carry(t, g00)
    val p1 = t + f10
    var k2 = carry(p1, t)
    t = g01 + g10
    val k1b = carry(t, g01)
    var p2 = t + k1
    k1 = k1b or carry(p2, t)
    t = p2 + f11
    val k2b = carry(t, p2)
    p2 = t + k2
    k2 = k2b or carry(p2, t)
    val p3 = g11 + k1 + k2
    val ep = d128_qExp(x) + d128_qExp(y)
    val ea = d128_qExp(a)
    val pSign = (x.ubdHi64 xor y.ubdHi64) and (1L shl 49)
    val aSign = a.ubdHi64 and (1L shl 49)
    if ((p3 or p2) == 0L && (p1 ushr 48) == 0L && ep >= -6176 && ep <= 6111) {
        return d128_add_tte(Decimal128(p0, (ep.toLong() shl 50) or pSign or p1), a)
    }
    val dp = digitLen_u256(p0, p1, p2, p3)
    val da = digitLen_u128(al, ah)

    // The exact sum, or a scaled to 34 digits.
    var s0: Long
    var s1: Long
    var s2 = 0L
    var s3 = 0L
    var exp: Int
    var sign: Long
    var w: TteWords
    if ((ep >= ea && dp + ep - ea <= 76) || (ea > ep && da + ea - ep <= 76)) {
        // Exact alignment: m * 10^G at n's exponent, then +- n.
        val pFirst = ep >= ea
        var m0 = if (pFirst) p0 else al
        var m1 = if (pFirst) p1 else ah
        var m2 = if (pFirst) p2 else 0L
        var m3 = if (pFirst) p3 else 0L
        val n0 = if (pFirst) al else p0
        val n1 = if (pFirst) ah else p1
        val n2 = if (pFirst) 0L else p2
        val n3 = if (pFirst) 0L else p3
        val mSign = if (pFirst) pSign else aSign
        val g = if (pFirst) ep - ea else ea - ep
        exp = if (pFirst) ea else ep
        val nSign = (pSign xor aSign) xor mSign
        if (g > 0) {
            val sc = mulPow10_256_256(m0, m1, m2, m3, g)
            m0 = sc.dw0
            m1 = sc.dw1
            m2 = sc.dw2
            m3 = sc.dw3
        }
        sign = mSign
        if (pSign == aSign) {
            s0 = m0 + n0
            var c = carry(s0, m0)
            t = m1 + n1
            var cb = carry(t, m1)
            s1 = t + c
            c = cb or carry(s1, t)
            t = m2 + n2
            cb = carry(t, m2)
            s2 = t + c
            c = cb or carry(s2, t)
            s3 = m3 + n3 + c
        } else {
            s0 = m0 - n0
            var b = borrow(m0, n0)
            t = m1 - n1
            s1 = t - b
            b = borrow(m1, n1) or borrow(t, b)
            t = m2 - n2
            s2 = t - b
            b = borrow(m2, n2) or borrow(t, b)
            t = m3 - n3
            s3 = t - b
            b = borrow(m3, n3) or borrow(t, b)
            if (b != 0L) {
                // n was the larger: negate, take its sign.
                var nb = if (s0 != 0L) 1L else 0L
                s0 = -s0
                t = -s1
                var nb2 = if (s1 != 0L) 1L else 0L
                s1 = t - nb
                nb = nb2 or borrow(t, nb)
                t = -s2
                nb2 = if (s2 != 0L) 1L else 0L
                s2 = t - nb
                nb = nb2 or borrow(t, nb)
                s3 = -s3 - nb
                sign = nSign
            }
            if ((s0 or s1 or s2 or s3) == 0L && exp >= -6176 && exp <= 6111) {
                return Decimal128(0L, exp.toLong() shl 50) // an exact cancellation: +0
            }
        }
        // Rounded once to 34 digits.
        val j = digitLen_u256(s0, s1, s2, s3) - 34
        if (j > 0) {
            if (exp + j < -6176) {
                // The subnormal range removes more digits than the precision does.
                return d128_fma_rnd_ctxnull(x, y, a, ROUND_TIES_TO_EVEN, null)
            }
            val w0 = pow10w(j, 0)
            val w1 = pow10w(j, 1)
            val w2 = pow10w(j, 2)
            val w3 = pow10w(j, 3)
            val h0 = (w0 ushr 1) or (w1 shl 63)
            val h1 = (w1 ushr 1) or (w2 shl 63)
            val h2 = (w2 ushr 1) or (w3 shl 63)
            val h3 = w3 ushr 1
            t = s0 + h0
            var c = carry(t, s0)
            s0 = t
            t = s1 + h1
            var cb = carry(t, s1)
            s1 = t + c
            c = cb or carry(s1, t)
            t = s2 + h2
            cb = carry(t, s2)
            s2 = t + c
            c = cb or carry(s2, t)
            s3 = s3 + h3 + c
            w = divRemPow10_256(s0, s1, s2, s3, j)
            s0 = w.q0
            s1 = w.q1
            s2 = 0L // the quotient is below 10^34 + 1
            s3 = 0L
            if ((w.r0 or w.r1 or w.r2 or w.r3) == 0L) {
                s0 = s0 and 1L.inv() // a tie: the even neighbour
            }
            exp = exp + j
            if (s1 == pow10_128_dw1(34) && s0 == pow10_128_dw0(34)) {
                s0 = pow10_128_dw0(33)
                s1 = pow10_128_dw1(33)
                exp = exp + 1
            }
        }
    } else if (ea > ep) {
        // The addend far above the product: a scaled to 34 digits, p / 10^d rounded half up
        // beside it (d > 42 here, so the quotient is small; past 76, p is below half a unit
        // and only says the result is inexact).
        val m = 34 - da
        val t0 = pow10_128_dw0(m)
        val t1 = pow10_128_dw1(m)
        s0 = al * t0
        s1 = umulHi_64_64x64(al, t0) + al * t1 + ah * t0
        exp = ea - m
        val dd = exp - ep
        var q0 = 0L
        var q1 = 0L
        var rbZero = false
        var rbBelowHalf = false
        var rbHalf = false
        if (dd <= 76) {
            val w0 = pow10w(dd, 0)
            val w1 = pow10w(dd, 1)
            val w2 = pow10w(dd, 2)
            val w3 = pow10w(dd, 3)
            val h0 = (w0 ushr 1) or (w1 shl 63)
            val h1 = (w1 ushr 1) or (w2 shl 63)
            val h2 = (w2 ushr 1) or (w3 shl 63)
            val h3 = w3 ushr 1
            val u0 = p0 + h0
            var c = carry(u0, p0)
            t = p1 + h1
            var cb = carry(t, p1)
            val u1 = t + c
            c = cb or carry(u1, t)
            t = p2 + h2
            cb = carry(t, p2)
            val u2 = t + c
            c = cb or carry(u2, t)
            val u3 = p3 + h3 + c
            w = divRemPow10_256(u0, u1, u2, u3, dd)
            q0 = w.q0
            q1 = w.q1
            rbZero = (w.r0 or w.r1 or w.r2 or w.r3) == 0L
            var lt = borrow(w.r0, h0)
            lt = borrow(w.r1, h1) or borrow(w.r1 - h1, lt)
            lt = borrow(w.r2, h2) or borrow(w.r2 - h2, lt)
            lt = borrow(w.r3, h3) or borrow(w.r3 - h3, lt)
            rbBelowHalf = lt != 0L
            rbHalf = w.r0 == h0 && w.r1 == h1 && w.r2 == h2 && w.r3 == h3
        }
        sign = aSign // a scaled is the larger magnitude
        if (pSign == aSign) {
            t = s0 + q0
            s1 = s1 + q1 + carry(t, s0)
            s0 = t
            if (borrow128(s0, s1, pow10_128_dw0(34), pow10_128_dw1(34)) == 0L) {
                // 35 digits: rounded once more, at exp + 1, from the truncated sum and
                // whether anything below it is nonzero.
                if (dd <= 76 && rbBelowHalf) {
                    s1 -= borrow(s0, 1L)
                    s0 = s0 - 1L
                }
                val sticky = dd > 76 || !rbHalf
                w = divRemPow10_recip128(s0, s1, 1)
                s0 = w.q0
                s1 = w.q1
                val u = w.r0
                if (u > 5L || (u == 5L && (sticky || (s0 and 1L) != 0L))) {
                    t = s0 + 1L
                    s1 += carry(t, s0)
                    s0 = t
                }
                exp = exp + 1
            } else if (rbZero) {
                s0 = s0 and 1L.inv() // a tie: the even neighbour
            }
        } else {
            t = s0 - q0
            s1 = s1 - q1 - borrow(s0, q0)
            s0 = t
            if (rbZero) {
                t = s0 + (s0 and 1L) // halfway: the even one
                s1 += carry(t, s0)
                s0 = t
            }
            if (borrow128(pow10_128_dw0(33), pow10_128_dw1(33), s0, s1) == 0L) {
                // At most 10^33: a digit was lost to the scale.
                return d128_fma_rnd_ctxnull(x, y, a, ROUND_TIES_TO_EVEN, null)
            }
        }
    } else {
        return d128_fma_rnd_ctxnull(x, y, a, ROUND_TIES_TO_EVEN, null)
    }
    if ((s3 or s2) != 0L || exp < -6176 || exp > 6111) {
        return d128_fma_rnd_ctxnull(x, y, a, ROUND_TIES_TO_EVEN, null)
    }
    if (borrow128(s0, s1, pow10_128_dw0(34), pow10_128_dw1(34)) == 0L) {
        return d128_fma_rnd_ctxnull(x, y, a, ROUND_TIES_TO_EVEN, null)
    }
    return Decimal128(s0, (exp.toLong() shl 50) or sign or s1)
}

internal fun d128_fma_rnd(x: Decimal128, y: Decimal128, a: Decimal128, rnd: Int): Decimal128 {
    return d128_fma_rnd_ctxnull(x, y, a, rnd, null)
}

internal fun d128_fma_ctx(x: Decimal128, y: Decimal128, a: Decimal128, ctx: Context): Decimal128 {
    return d128_fma_rnd_ctxnull(x, y, a, ctx.round, ctx)
}

internal fun fmaSlow_rnd_ctxnull(x: Decimal128, y: Decimal128, a: Decimal128, prodHi: U128, prodLo: U128, rounding: Int, ctxnull: Context?): Decimal128 {
    // NaN dispatch first (sNaN priority across all three).
    if (d128_isNaN(x) || d128_isNaN(y) || d128_isNaN(a)) {
        return fmaNanOperand_ctxnull(x, y, a, ctxnull)
    }

    // a is INF (and not NaN).
    if (d128_isInfinite(a)) {
        if ((d128_isZero(x) && d128_isInfinite(y)) || (d128_isInfinite(x) && d128_isZero(y))) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, MUL_ZERO_BY_INFINITY)
        }
        if (d128_isInfinite(x) || d128_isInfinite(y)) {
            val prodSign = d128_signFlag(x) != d128_signFlag(y)
            if (prodSign != d128_signFlag(a)) {
                return ctxSignalInvalidOperation_ctxnull(ctxnull, MAGNITUDE_SUBTRACTION_OF_INFINITIES)
            }
        }
        return a
    }

    // a is FIN past this point. Product is 0*INF or INF*0: invalid-op NaN.
    if ((d128_isZero(x) && d128_isInfinite(y)) || (d128_isInfinite(x) && d128_isZero(y))) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, MUL_ZERO_BY_INFINITY)
    }

    // Product is zero.
    if (d128_isZero(x) || d128_isZero(y)) {
        return fmaZeroProd_ctxnull(x, y, a, rounding, ctxnull)
    }

    // Product is infinite.
    if (d128_isInfinite(x) || d128_isInfinite(y)) {
        val prodSign = d128_signFlag(x) != d128_signFlag(y)
        return fmaInfProdCtx(prodSign, a)
    }

    // x, y both FNZ. a is FIN.
    val prodSign = d128_signFlag(x) != d128_signFlag(y)
    val prodQ = d128_qExp(x) + d128_qExp(y)

    if (d128_isZero(a)) {
        return fmaFnzFnzZer_ctxnull(prodSign, prodQ, prodHi, prodLo, a, rounding, ctxnull)
    }

    // Main path: FNZ * FNZ + FNZ.
    val prodU256 = U256(prodLo.dw0, prodLo.dw1, prodHi.dw0, prodHi.dw1)
    val a128 = d128_u128(a)
    val zeroSign = rounding == ROUND_TOWARD_NEGATIVE
    return addWideAndFinalize_rnd_ctxnull(
        prodSign, prodQ, prodU256,
        d128_signFlag(a), d128_qExp(a), U256(a128.dw0, a128.dw1, 0, 0),
        zeroSign, rounding, ctxnull
    )
}

// NaN propagation across three operands. sNaN priority: if any operand is
// sNaN, signal invalid-op and pick an sNaN to quiet; otherwise pick the
// first qNaN in (x, y, a) order. IEEE 754 also requires invalid-op to be
// raised if the product would have been 0*INF, even when a NaN is being
// propagated.
private fun fmaNanOperand_ctxnull(x: Decimal128, y: Decimal128, a: Decimal128, ctxnull: Context?): Decimal128 {
    val hasSNAN = d128_isSignaling(x) || d128_isSignaling(y) || d128_isSignaling(a)

    val pickedNaN: Decimal128
    if (hasSNAN) {
        pickedNaN = if (d128_isSignaling(x)) x else (if (d128_isSignaling(y)) y else a)
    } else {
        pickedNaN = if (d128_isNaN(x)) x else (if (d128_isNaN(y)) y else a)
    }

    val quieted = d128_quieted(pickedNaN)

    if (hasSNAN) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, SNAN_OPERAND, quieted)
    }

    // No sNaN, but if the NaN came from `a` AND product is 0*INF, signal.
    val aIsTheOnlyNaN = !d128_isNaN(x) && !d128_isNaN(y) && d128_isNaN(a)
    if (aIsTheOnlyNaN) {
        if ((d128_isZero(x) && d128_isInfinite(y)) || (d128_isInfinite(x) && d128_isZero(y))) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, MUL_ZERO_BY_INFINITY, quieted)
        }
    }
    return quieted
}

// Product is zero (x or y is ZER, both finite). a is FIN. Determine the
// signed-zero or scaled-FNZ result per IEEE 754.
private fun fmaZeroProd_ctxnull(x: Decimal128, y: Decimal128, a: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val prodSign = d128_signFlag(x) != d128_signFlag(y)
    val prodQ = d128_qExp(x) + d128_qExp(y)

    if (d128_isZero(a)) {
        val fmaSign: Boolean
        if (prodSign == d128_signFlag(a)) {
            fmaSign = prodSign
        } else {
            fmaSign = rounding == ROUND_TOWARD_NEGATIVE
        }
        return d128_zero(fmaSign, minOf(prodQ, d128_qExp(a)))
    }

    // a is FNZ. Result numerically equal to a, qExp lowered to prodQ if smaller.
    if (prodQ < d128_qExp(a)) {
        return preferMinimumQExp_exact(a, prodQ)
    }
    return a
}

// Product is infinite. a is FIN. The product dominates; result is the
// signed infinity.
private fun fmaInfProdCtx(infSign: Boolean, a: Decimal128): Decimal128 {
    verify("") { !d128_isNaN(a) && d128_isFinite(a) }
    return d128_infinity(infSign)
}

// FNZ * FNZ + (signed zero). Result equals the product with preferred-
// exponent rule: result qExp = min(prodQ, aQ) when achievable.
private fun fmaFnzFnzZer_ctxnull(prodSign: Boolean, prodQ: Int, prodHi: U128, prodLo: U128, a: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val prodU256 = U256(prodLo.dw0, prodLo.dw1, prodHi.dw0, prodHi.dw1)
    // Round the product first (handles out-of-range qExp and >34 digits).
    val productD128 = finalize_256_ctxnull(prodSign, prodQ, prodU256, RESIDUE_EXACT, rounding, ctxnull)
    if (d128_isFinite(productD128) && !d128_isZero(productD128)) {
        return preferMinimumQExp_exact(productD128, d128_qExp(a))
    }
    return productD128
}

private fun addWideAndFinalize_rnd_ctxnull(
    prodSign: Boolean, prodQ: Int, prodCoeff: U256,
    aSign: Boolean, aQ: Int, aCoeff: U256,
    zeroSign: Boolean, rounding: Int, ctxnull: Context?
): Decimal128 {
    val mSign: Boolean
    val mQ: Int
    val mCoeff: U256
    val nSign: Boolean
    val nQ: Int
    val nCoeff: U256
    if (prodQ >= aQ) {
        mSign = prodSign
        mQ = prodQ
        mCoeff = prodCoeff
        nSign = aSign
        nQ = aQ
        nCoeff = aCoeff
    } else {
        mSign = aSign
        mQ = aQ
        mCoeff = aCoeff
        nSign = prodSign
        nQ = prodQ
        nCoeff = prodCoeff
    }

    if (mSign == nSign) {
        return addWideAndFinalizeLikeSign_rnd_ctxnull(mSign, mQ, mCoeff, nQ, nCoeff, rounding, ctxnull)
    } else {
        return addWideAndFinalizeUnlikeSign_rnd_ctxnull(mSign, mQ, mCoeff, nSign, nQ, nCoeff, zeroSign, rounding, ctxnull)
    }
}

// FMA_EXACT_ALIGN_DIGITS is how far the larger-exponent operand may be scaled up so
// that alignment is exact. If scaling m by the whole exponent gap keeps it within
// this many digits, m is scaled all the way, nothing is shifted off n, and
// finalize_256 does the one and only divide. Any bound up to 76 is correct (both
// aligned operands are then below 10^76, so their sum is below 2*10^76 < 2^256);
// 69 covers the product's 68 digits plus one, and measured the same as 71.
// Past it, m is scaled only toward the 34-digit result precision and n is shifted
// right with a residue, which keeps the far-addend case on finalize's 128-bit path.
private const val FMA_EXACT_ALIGN_DIGITS = 69

// Like-sign path. Result magnitude is |m| + |n| >= |m|.
// shiftLeft cap = max(0, targetDigits - m.digitLen()). Truncated bits of n
// are at most half an ULP at qAlign, absorbed by residue.
private fun addWideAndFinalizeLikeSign_rnd_ctxnull(
    sign: Boolean, mQ: Int, mCoeff: U256, nQ: Int, nCoeff: U256, rounding: Int, ctxnull: Context?
): Decimal128 {
    val qDelta = mQ - nQ
    verify("") { qDelta >= 0 }

    val mDigitLen = digitLen_int_256(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3)
    var shiftLeft = qDelta
    if (qDelta > FMA_EXACT_ALIGN_DIGITS - mDigitLen) {
        shiftLeft = minOf(qDelta, maxOf(0, 34 - mDigitLen))
    }

    val mAligned = if (shiftLeft == 0) mCoeff
    else mulPow10_256_256(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3, shiftLeft)
    val qAlign = mQ - shiftLeft
    val gap = qAlign - nQ
    verify("") { gap >= 0 }

    val qr = div_256_pow10_checked_q256res(nCoeff, gap)
    val coeffSum = add_256_256x256(
        mAligned.dw0, mAligned.dw1, mAligned.dw2, mAligned.dw3,
        qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3
    )
    return finalize_256_ctxnull(sign, qAlign, coeffSum, qr.residue, rounding, ctxnull)
}

private fun addWideAndFinalizeUnlikeSign_rnd_ctxnull(
    mSign: Boolean, mQ: Int, mCoeff: U256,
    nSign: Boolean, nQ: Int, nCoeff: U256,
    zeroSign: Boolean, rounding: Int, ctxnull: Context?
): Decimal128 {
    val qDelta = mQ - nQ
    verify("") { qDelta >= 0 }

    val mDigitLen = digitLen_int_256(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3)
    var shiftLeft = qDelta
    if (qDelta > FMA_EXACT_ALIGN_DIGITS - mDigitLen) {
        val nDigitLen = digitLen_int_256(nCoeff.dw0, nCoeff.dw1, nCoeff.dw2, nCoeff.dw3)
        val maxCancellation = minOf(mDigitLen, nDigitLen)
        val guardDigit = 1
        shiftLeft = minOf(qDelta, maxOf(0, 34 + maxCancellation + guardDigit - mDigitLen))
    }

    val mAligned = if (shiftLeft == 0) mCoeff
    else mulPow10_256_256(mCoeff.dw0, mCoeff.dw1, mCoeff.dw2, mCoeff.dw3, shiftLeft)
    val qAlign = mQ - shiftLeft
    val gap = qAlign - nQ
    verify("") { gap >= 0 }

    val qr = div_256_pow10_checked_q256res(nCoeff, gap)
    val residue = qr.residue

    val ds = subAbs_d256swap_256x256(
        mAligned.dw0, mAligned.dw1, mAligned.dw2, mAligned.dw3,
        qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3
    )
    val diff = U256(ds.diffDw0, ds.diffDw1, ds.diffDw2, ds.diffDw3)
    val diffIsZero = (ds.diffDw0 or ds.diffDw1 or ds.diffDw2 or ds.diffDw3) == 0L
    if (diffIsZero && residue == RESIDUE_EXACT) {
        return d128_zero(zeroSign, qAlign)
    }
    if (ds.swap) {
        // |n| > |m|. Result takes n's sign; m is exact, no inversion.
        return finalize_256_ctxnull(nSign, qAlign, diff, residue, rounding, ctxnull)
    }
    // |m| >= |n|. Result takes m's sign; non-exact n-residue inverts.
    if (residue == RESIDUE_EXACT) {
        return finalize_256_ctxnull(mSign, qAlign, diff, RESIDUE_EXACT, rounding, ctxnull)
    }
    val dec = sub_256_256x256(diff.dw0, diff.dw1, diff.dw2, diff.dw3, 1L, 0L, 0L, 0L)
    return finalize_256_ctxnull(mSign, qAlign, dec, residueSubtractionInverse(residue), rounding, ctxnull)
}
