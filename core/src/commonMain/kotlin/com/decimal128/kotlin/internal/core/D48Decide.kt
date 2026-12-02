// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.cmp_int_320_pow10
import com.decimal128.kotlin.internal.primitive.cmp_int_320x320
import com.decimal128.kotlin.internal.primitive.digitLen_320
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.sub_128_128x128
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import kotlin.math.min

// D48 decision helpers: the rounding-boundary test that gates the exact rules, the
// exact-result emitter, the tiny-argument rule, the Inexact signal, and the one
// rounding of a D48 result into decimal128 (finalizeD48_ctxnull). There is no slow
// path: an ambiguous D48 result that no exact rule decides is rounded as is -- the
// documented 1-ulp gap (CrossPlatformArchitecture.md Section 12, "Transcendental
// Accuracy").

// True if a value R = coeff*10^qExp, known only to within +/-e units of its last
// digit, could round differently into decimal128 than R itself: the digits that
// rounding drops (to 34 digits, or further in the subnormal range) lie within e
// of 0, of half a unit, or of a whole unit. e == 0 means R is exact.
//
// The unit 10^drop is never built as a value (D-4): each comparison against it
// is cmp_int_320_pow10. tail >= unit - e <=> tail + e >= 10^drop, and (the unit is
// even) |tail - unit/2| <= e <=> 2*tail - 2e <= 10^drop <= 2*tail + 2e.
internal fun d48_ambiguous(coeff: U320, qExp: Int, e: U320): Boolean {
    if (coeff.isZero() || e.isZero()) {
        return false
    }
    val len = digitLen_320(coeff.dw0, coeff.dw1, coeff.dw2, coeff.dw3, coeff.dw4)
    var drop = len - 34
    if (qExp + drop < -6176) {
        drop = -6176 - qExp
    }
    if (drop <= 0) {
        return true                                    // R is representable, the true value is not
    }
    if (drop > 96) {
        return cmp_int_320x320(coeff.dw0, coeff.dw1, coeff.dw2, coeff.dw3, coeff.dw4, e.dw0, e.dw1, e.dw2, e.dw3, e.dw4) <= 0 // far below half a unit unless ~0
    }
    val qr = divPow10_q320res_320_recipmul(coeff.dw0, coeff.dw1, coeff.dw2, coeff.dw3, coeff.dw4, drop)
    val qd = mulPow10_320(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4, drop)
    val tail = sub_320_320x320(coeff.dw0, coeff.dw1, coeff.dw2, coeff.dw3, coeff.dw4, qd.dw0, qd.dw1, qd.dw2, qd.dw3, qd.dw4)
    if (cmp_int_320x320(tail.dw0, tail.dw1, tail.dw2, tail.dw3, tail.dw4, e.dw0, e.dw1, e.dw2, e.dw3, e.dw4) <= 0) {
        return true
    }
    val tailPlusE = add_320_320x320(tail.dw0, tail.dw1, tail.dw2, tail.dw3, tail.dw4, e.dw0, e.dw1, e.dw2, e.dw3, e.dw4)
    if (cmp_int_320_pow10(tailPlusE.dw0, tailPlusE.dw1, tailPlusE.dw2, tailPlusE.dw3, tailPlusE.dw4, drop) >= 0) {
        return true
    }
    val twoTail = add_320_320x320(tail.dw0, tail.dw1, tail.dw2, tail.dw3, tail.dw4, tail.dw0, tail.dw1, tail.dw2, tail.dw3, tail.dw4)
    val twoE = add_320_320x320(e.dw0, e.dw1, e.dw2, e.dw3, e.dw4, e.dw0, e.dw1, e.dw2, e.dw3, e.dw4)
    val twoSum = add_320_320x320(twoTail.dw0, twoTail.dw1, twoTail.dw2, twoTail.dw3, twoTail.dw4, twoE.dw0, twoE.dw1, twoE.dw2, twoE.dw3, twoE.dw4)
    if (cmp_int_320_pow10(twoSum.dw0, twoSum.dw1, twoSum.dw2, twoSum.dw3, twoSum.dw4, drop) < 0) {
        return false
    }
    if (cmp_int_320x320(twoTail.dw0, twoTail.dw1, twoTail.dw2, twoTail.dw3, twoTail.dw4, twoE.dw0, twoE.dw1, twoE.dw2, twoE.dw3, twoE.dw4) <= 0) {
        return true
    }
    val twoDiff = sub_320_320x320(twoTail.dw0, twoTail.dw1, twoTail.dw2, twoTail.dw3, twoTail.dw4, twoE.dw0, twoE.dw1, twoE.dw2, twoE.dw3, twoE.dw4)
    return cmp_int_320_pow10(twoDiff.dw0, twoDiff.dw1, twoDiff.dw2, twoDiff.dw3, twoDiff.dw4, drop) <= 0
}

// Emit an exact result c*10^q (c with trailing zeros stripped) at the
// exponent closest to `preferred`: pad zeros toward it, at most to 34 digits
// and not below Etiny (IEEE 754-2019 Section 5.2 / the D128 ops'
// preferred-exponent rule).
internal fun d48_exactWithPreferred(
    sign: Boolean, cIn: U128, qIn: Int, preferred: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    var c = cIn
    var q = qIn
    if (preferred < q) {
        val len = digitLen_int_128(c.dw0, c.dw1)
        var pad = min(q - preferred, 34 - len)
        if (q > -6176) {
            pad = min(pad, q + 6176)
        } else {
            pad = 0
        }
        if (pad > 0) {
            c = mulPow10_128_128(c.dw0, c.dw1, pad)
            q -= pad
        }
    }
    return finalize_128_ctxnull(sign, q, c, RESIDUE_EXACT, rounding, ctxnull)
}

// Signal Inexact on a result whose D48 value happened to land on a
// decimal128 point although the true value is not exact (its tail fell
// below 48 digits).
internal fun d48_forceInexact(d: Decimal128, ctxnull: Context?): Decimal128 {
    if (ctxnull != null) {
        return ctxSignalInexact_ctxnull(ctxnull, d)
    }
    return d
}

// The tiny-argument rule: e^u for sciExp(u) < TINY_SCI_EXP is decided by
// u's sign (d48_onePlusTiny). exp10 and pow test their base-10 argument
// against TINY_SCI_EXP - 1 (u*ln10, ln10 < 10).
//
// onePlusTiny is the correct rounding of e^u = 1 + u + u^2/2 + ... exactly when
// -5*10^-35 < u < 5*10^-34 (below one the grid step is 10^-34, above it
// 10^-33), so |u| < 10^-35 is the widest decade that holds for both signs
// (measured in D48SwiftWorkOrder.md Phase 0).
internal const val TINY_SCI_EXP: Int = -35

// e^u for a tiny u (see TINY_SCI_EXP): 1 + u, decided by u's sign alone.
// Rounds 1+ (just above one) or 1- (just below) into decimal128.
internal fun d48_onePlusTiny(positive: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    return d48_nudge_320(false, 0, U320(1L), positive, rounding, ctxnull)
}

// round(v +/- tiny) for an exact value v = +/-coeff*10^qExp (coeff != 0, below
// 10^77): v moved toward +inf (`up`) or -inf by less than any ulp, rounded once into
// decimal128, Inexact (LogP1ExpM1WorkOrder.md Section 3, the nudge helper;
// d48_onePlusTiny is v = 1). v may be a decimal128 point, a midpoint, or any
// other value. coeff is first scaled to at least 35 digits, so the final round
// always drops a digit; the tiny is then a residue below coeff's last digit:
// magnitude up is coeff + (0, 1/2), magnitude down (coeff - 1) + (1/2, 1).
internal fun d48_nudge_320(
    sign: Boolean, qExp: Int, coeffIn: U320, up: Boolean, rounding: Int, ctxnull: Context?
): Decimal128 {
    var c = coeffIn
    var q = qExp
    val len = digitLen_320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4)
    if (len < 35) {
        c = mulPow10_320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4, 35 - len)
        q -= 35 - len
    }
    val magnitudeUp = (up != sign)
    if (!magnitudeUp) {
        c = sub_320_320x320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4, 1L, 0L, 0L, 0L, 0L)
    }
    return finalize_256_ctxnull(
        sign, q, U256(c.dw0, c.dw1, c.dw2, c.dw3), if (magnitudeUp) RESIDUE_LT_HALF else RESIDUE_GT_HALF,
        rounding, ctxnull
    )
}

// d48_ambiguous on a D48 result with e in units of its 48th significant digit: the
// coefficient is padded to 48 digits first, so the test does not depend on how
// many trailing zeros the D48 operation left.
internal fun d48_ambiguous48(r: D48, e: U320): Boolean {
    if (d48_isZero(r)) {
        return false
    }
    var c = d48_u320(r)
    var q = d48_qExp(r)
    val len = digitLen_320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4)
    if (len < D48_DIGITS) {
        c = mulPow10_320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4, D48_DIGITS - len)
        q -= D48_DIGITS - len
    }
    return d48_ambiguous(c, q, e)
}

// Round a D48 result once into decimal128.
internal fun finalizeD48_ctxnull(r: D48, rounding: Int, ctxnull: Context?): Decimal128 {
    return finalize_256_ctxnull(
        d48_signFlag(r), d48_qExp(r), U256(r.coeffDw0, r.coeffDw1, r.coeffDw2, 0L), RESIDUE_EXACT, rounding,
        ctxnull
    )
}
