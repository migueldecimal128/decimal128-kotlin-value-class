// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D48
import com.decimal128.kotlin.internal.core.TINY_SCI_EXP
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d48_addWide
import com.decimal128.kotlin.internal.core.d48_ambiguous
import com.decimal128.kotlin.internal.core.d48_divide
import com.decimal128.kotlin.internal.core.d48_forceInexact
import com.decimal128.kotlin.internal.core.d48_onePlusTiny
import com.decimal128.kotlin.internal.core.d48_qExp
import com.decimal128.kotlin.internal.core.d48_roundToIntegralTiesToAway
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.d48_square
import com.decimal128.kotlin.internal.core.d48_subtract
import com.decimal128.kotlin.internal.core.d48_toLongOrMin
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.core.finalizeUnderflowFullySwamped
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.finalize_256_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.mul_320_320x64
import kotlin.math.abs

// exp / exp10 over the 48-digit D48 domain: range reduction, then exp(r) = exp(r/8)^8
// via the [12/12] Pade kernel (D48ExpConstants) and three squarings; exp's reduction
// uses ln10 at 90 digits in U320. Then the rounding of the result into D128
// (finalizeScaled), with the tiny-argument rule behind the boundary test.
//
// In Kotlin: uses only the D48 constants (K-14).

// A D48 value z scaled by 10^n: the exp / exp10 result before the final round.
internal value class Scaled(val z: D48, val n: Int)

// exp(x) = z*10^n via range reduction + [12/12] Pade of r/8 + three squarings.
// The caller has checked sciExp(x) < 6, so n = round(x/ln10) is small.
internal fun expScaled_d48(x: Decimal128): Scaled {
    val xd = d48_fromD128(x, d128_signFlag(x))

    // Range reduction: n = round(x/ln10), r = x − n·ln10 (ln10 at 90 digits).
    val nDec = d48_roundToIntegralTiesToAway(d48_divide(xd, D48_LN10))
    val n = d48_toLongOrMin(nDec).toInt()
    var r = xd
    if (n != 0) {
        // n·ln10 < 10^96 for |n| <= 4.4e5; r = x − n·ln10 via the wide signed add.
        val w = U320_LN10_WIDE_COEFF
        val nLn10 = mul_320_320x64(w.dw0, w.dw1, w.dw2, w.dw3, w.dw4, abs(n.toLong()))
        r = d48_addWide(
            d48_signFlag(xd), d48_qExp(xd), U320(xd.coeffDw0, xd.coeffDw1, xd.coeffDw2, 0L, 0L),
            n > 0, LN10_WIDE_QEXP, nLn10
        )
    }

    // exp(r) = exp(r/8)^8 -- three squarings.
    val rPrime = d48_divide(r, D48_EIGHT)
    var e = d48_padeEval(rPrime, padeExpPWeights, padeExpQWeights)
    e = d48_square(e)
    e = d48_square(e)
    e = d48_square(e)
    return Scaled(e, n)
}

// 10^xd = z*10^n for a non-integer xd with |round(xd)| <= 6200.
internal fun exp10Scaled_d48(xd: D48): Scaled {
    val nDec = d48_roundToIntegralTiesToAway(xd)
    val nLong = d48_toLongOrMin(nDec).toInt()
    val r = d48_subtract(xd, nDec)
    val rPrime = d48_divide(r, D48_EIGHT)
    var z = d48_padeEval(rPrime, padeExp10PWeights, padeExp10QWeights)
    z = d48_square(z)
    z = d48_square(z)
    z = d48_square(z)
    return Scaled(z, nLong)
}

// ----- Rounding into Decimal128 -----

// Error bound of the D48 exp / exp10 kernels in units of the last digit: the
// measured maximum on transc_truth.txt is 42 (TestD48Bounds); ×250 slack.
internal val E_EXP_D48: U320 = U320(10_000L)

// +/-exp(z)^8 scaled by 10^n, rounded once into decimal128; a non-special exp /
// exp10 / pow / large-n pown result is irrational, hence Inexact. `sign` is the
// result's sign: false except for pown of a negative base to an odd large n
// (PownLargeNWorkOrder.md LN-5).
internal fun finalizeScaled(sign: Boolean, e: D48, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val result = finalize_256_ctxnull(
        sign, d48_qExp(e) + n,
        U256(e.coeffDw0, e.coeffDw1, e.coeffDw2, 0L), RESIDUE_EXACT, rounding, ctxnull
    )
    return d48_forceInexact(result, ctxnull)
}

internal fun ambiguousScaled(s: Scaled, e: U320): Boolean {
    return d48_ambiguous(U320(s.z.coeffDw0, s.z.coeffDw1, s.z.coeffDw2, 0L, 0L), d48_qExp(s.z) + s.n, e)
}

// +/-10^xd when it needs no kernel: an exact integer power, or certain overflow /
// underflow. nil otherwise. `sign` as for finalizeScaled.
internal fun exp10Trivial(sign: Boolean, xd: D48, rounding: Int, ctxnull: Context?): Decimal128? {
    val l = d48_toLongOrMin(xd)
    if (l != Long.MIN_VALUE) {
        if (l > 6144) {
            return finalizeOverflow_ctxnull(sign, rounding, ctxnull)
        }
        if (l < -6176) {
            return finalizeUnderflowFullySwamped(sign, rounding, ctxnull)
        }
        return finalize_128_ctxnull(sign, l.toInt(), U128(1L, 0L), RESIDUE_EXACT, rounding, ctxnull)
    }
    val nLong = d48_toLongOrMin(d48_roundToIntegralTiesToAway(xd))
    if (nLong == Long.MIN_VALUE) {
        return if (d48_signFlag(xd)) finalizeUnderflowFullySwamped(sign, rounding, ctxnull)
        else finalizeOverflow_ctxnull(sign, rounding, ctxnull)
    }
    if (nLong > 6200) {
        return finalizeOverflow_ctxnull(sign, rounding, ctxnull)
    }
    if (nLong < -6200) {
        return finalizeUnderflowFullySwamped(sign, rounding, ctxnull)
    }
    return null
}

// exp(x) for a finite non-zero x. Results within 10^4 units of a rounding boundary
// go to the tiny-argument rule; one it doesn't decide is rounded as is (the
// documented 1-ulp gap, CrossPlatformArchitecture.md).
internal fun expImplFNZ_d48(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // |x| ≥ 10^6: exp certainly overflows (x > 0) or underflows to 0 (x < 0).
    if (d128_sciExp(x) >= 6) {
        return if (d128_signFlag(x)) finalizeUnderflowFullySwamped(false, rounding, ctxnull)
        else finalizeOverflow_ctxnull(false, rounding, ctxnull)
    }
    val s = expScaled_d48(x)
    if (ambiguousScaled(s, E_EXP_D48) && (d128_sciExp(x) < TINY_SCI_EXP)) {
        return d48_forceInexact(d48_onePlusTiny(!d128_signFlag(x), rounding, ctxnull), ctxnull)
    }
    return finalizeScaled(false, s.z, s.n, rounding, ctxnull)
}

// 10^xd for a D48 argument, rounded once (the exp10 entry; also tests).
internal fun d128_exp10_from_d48(xd: D48, rounding: Int, ctxnull: Context?): Decimal128 {
    val t = exp10Trivial(false, xd, rounding, ctxnull)
    if (t != null) {
        return t
    }
    val s = exp10Scaled_d48(xd)
    return finalizeScaled(false, s.z, s.n, rounding, ctxnull)
}

// exp10(x) for a finite non-zero x; the tiny rule as for exp, on u = x*ln10.
internal fun exp10ImplFNZ_d48(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val xd = d48_fromD128(x, d128_signFlag(x))
    val t = exp10Trivial(false, xd, rounding, ctxnull)
    if (t != null) {
        return t
    }
    val s = exp10Scaled_d48(xd)
    if (ambiguousScaled(s, E_EXP_D48) && (d128_sciExp(x) < TINY_SCI_EXP - 1)) {
        return d48_forceInexact(d48_onePlusTiny(!d128_signFlag(x), rounding, ctxnull), ctxnull)
    }
    return finalizeScaled(false, s.z, s.n, rounding, ctxnull)
}
