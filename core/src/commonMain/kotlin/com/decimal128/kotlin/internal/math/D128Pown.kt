// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 pown(x, n): x raised to a signed integer power.
// Left-to-right binary exponentiation in the 48-digit D48 domain with a single final
// round (n >= 3 and n <= -2; n <= -2 first tries the exact 2^a / 5^b rule), exact fast
// paths for n in {0, +-1, 2} and |x| in {1, 10}, plus the special classes (zero /
// infinity / NaN). For |n| > 2^31 the result comes from pown_largeN's log route, whose
// error does not grow with n (PownLargeNWorkOrder.md). Correctly rounded except in the
// documented 1-ulp gap for bases very close to 1 in directed modes
// (CrossPlatformArchitecture.md Section 12, "Transcendental Accuracy").

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.cmpMagFnzFnz
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.d128_divide_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_infinity
import com.decimal128.kotlin.internal.core.d128_isFIN
import com.decimal128.kotlin.internal.core.d128_isINF
import com.decimal128.kotlin.internal.core.d128_isNAN
import com.decimal128.kotlin.internal.core.d128_isQNAN
import com.decimal128.kotlin.internal.core.d128_isZER
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_square_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.core.finalizeUnderflowFullySwamped
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d48_divide
import com.decimal128.kotlin.internal.core.d48_exactWithPreferred
import com.decimal128.kotlin.internal.core.d48_forceInexact
import com.decimal128.kotlin.internal.core.d48_fromInt32
import com.decimal128.kotlin.internal.core.d48_multiply
import com.decimal128.kotlin.internal.core.d48_qExp
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.D48
import com.decimal128.kotlin.internal.core.d48_square
import com.decimal128.kotlin.internal.core.finalizeD48_ctxnull
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.divRem_q128r64_128x64
import com.decimal128.kotlin.internal.primitive.isGe_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.mul_128_128x128
import com.decimal128.kotlin.internal.primitive.mul_256_128x128
import com.decimal128.kotlin.internal.primitive.shl_128_128
import com.decimal128.kotlin.internal.primitive.shr_128_128
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.InvalidCause.LOG_OF_NEG_NUMBER
import com.decimal128.kotlin.internal.core.TINY_SCI_EXP
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d48_add
import com.decimal128.kotlin.internal.core.d48_ambiguous48
import com.decimal128.kotlin.internal.core.d48_cmpMag
import com.decimal128.kotlin.internal.core.d48_fma
import com.decimal128.kotlin.internal.core.d48_fromSignQExp_64x64x64
import com.decimal128.kotlin.internal.core.d48_isZero
import com.decimal128.kotlin.internal.core.d48_nudge_320
import com.decimal128.kotlin.internal.core.d48_roundToIntegralTiesToAway
import com.decimal128.kotlin.internal.core.d48_sciExp
import com.decimal128.kotlin.internal.core.d48_subtract
import com.decimal128.kotlin.internal.core.d48_toLongOrMin
import com.decimal128.kotlin.internal.core.d48_u320
import com.decimal128.kotlin.internal.core.decimalFNZ_128
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul_1
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.pow10U128
import com.decimal128.kotlin.internal.primitive.sub_128_128x128
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D128_TEN: Decimal128 = d128_fromInt64(10L)

private val D128_ONE: Decimal128 = d128_fromInt64(1L)

// IEEE 754-2019 §9.2 pown(x, n): x raised to a signed integer power. Ported from
// the Swift reference (D128Pown.swift): left-to-right binary exponentiation in the
// 48-digit D48 domain with a single final round (n >= 3 and n <= −2; n <= −2 first
// tries the exact 2^a / 5^b rule), exact fast paths for n ∈ {0, ±1, 2} and
// |x| ∈ {1, 10}, plus the special classes (zero / infinity / NaN). Correctly
// rounded except in the documented 1-ulp gap for bases very close to 1 in directed
// modes (CrossPlatformArchitecture.md, "Transcendental accuracy").

internal fun d128_pown_tte(x: Decimal128, n: Int): Decimal128 {
    return d128_pown_rnd_ctxnull(x, n, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_pown_rnd(x: Decimal128, n: Int, rnd: Int): Decimal128 {
    return d128_pown_rnd_ctxnull(x, n, rnd, null)
}
internal fun d128_pown_ctx(x: Decimal128, n: Int, ctx: Context): Decimal128 {
    return d128_pown_rnd_ctxnull(x, n, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 pown(x, n): x raised to a signed integer power.
// Correctly rounded, except within the documented 1-ulp gap
// (CrossPlatformArchitecture.md, "Transcendental accuracy").
internal fun d128_pown_rnd_ctxnull(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_pown_rnd_ctxnull(x, n, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            return pownZER(x, n, ctxnull)
        }
        return pownFNZ(x, n, rounding, ctxnull)
    }
    if (d128_isNAN(x)) {
        // pown(x, 0) is 1 unless x is a signaling NaN (IEEE 754-2019 §9.2).
        if (n == 0 && d128_isQNAN(x)) {
            return d128_fromInt64(1L)
        }
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isINF(x) }
    return pownINF(x, n)
}

// MARK: special classes

private fun pownINF(x: Decimal128, n: Int): Decimal128 {
    val resultSign = d128_signFlag(x) && (n and 1) != 0
    if (n > 0) {
        return d128_infinity(resultSign)
    }
    if (n < 0) {
        return d128_zero(resultSign, 0)
    }
    return d128_fromInt64(1L)
}

private fun pownZER(x: Decimal128, n: Int, ctxnull: Context?): Decimal128 {
    val resultSign = d128_signFlag(x) && (n and 1) != 0
    if (n > 0) {
        // +-0, exponent scaled by n; clamp the multiplier so the product
        // stays well inside Int (d128_zero clamps the exponent into range).
        val pClamp = minOf(n, 9999)
        return d128_zero(resultSign, d128_qExp(x) * pClamp)
    }
    if (n < 0) {
        return ctxSignalDivByZero_ctxnull(ctxnull, resultSign)
    }
    return d128_fromInt64(1L)
}

// MARK: finite non-zero magnitude (D48; Java D128Pown.java, Swift D128Pown.swift)
//
// n stays Int (K-9); |n| is a Long (-(n.toLong())), never -n on an Int, and every
// product with n or |n| is Long.

private fun pownFNZ(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (n == 0) {
        return d128_fromInt64(1L)
    }
    if (n == 1) {
        return x
    }
    if (n == 2) {
        return d128_square_rnd_ctxnull(x, rounding, ctxnull)
    }

    val negative = d128_signFlag(x) && (n and 1) != 0

    // |x| == 1: result is ±1 carrying the preferred exponent n·Q(x), clamped to [-33, 0].
    if (cmpMagFnzFnz(x, D128_ONE) == 0) {
        val resultQExp = maxOf(minOf(n.toLong() * d128_qExp(x).toLong(), 0L), -33L).toInt()
        return d128_oneWithQExp(negative, resultQExp)
    }

    // |x| == 10: an exact power of ten, carrying the preferred cohort exponent.
    if (cmpMagFnzFnz(x, D128_TEN) == 0) {
        if (n > 6144) {
            return finalizeOverflow_ctxnull(negative, rounding, ctxnull)
        }
        if (n < -6176) {
            return finalizeUnderflowFullySwamped(negative, rounding, ctxnull)
        }
        val preferredQExpLong = n.toLong() * d128_qExp(x).toLong()
        val minPreferredQExp = minOf(maxOf(n.toLong() - 33L, -32L), 0L)
        val preferredQExp = maxOf(preferredQExpLong, minPreferredQExp).toInt()
        return tenPowN(negative, n, preferredQExp, rounding, ctxnull)
    }

    // n <= −2: |x|^|n| and the reciprocal in D48, rounded once
    // (pownFNZ_negative_d48). n = −1 is a single correctly rounded divide, so it
    // keeps the Decimal128 path below.
    if (n < -1) {
        return pownFNZ_negative_d48(x, n, rounding, ctxnull)
    }
    // n = −1: raise to |n| then reciprocate. Choosing raise-first vs
    // reciprocate-first by the estimated result exponent avoids a spurious
    // subnormal underflow on the intermediate.
    if (n < 0) {
        val absPow = -n   // n == -1 here
        val estimatedResultExp = d128_sciExp(x).toLong() * absPow.toLong()
        if (estimatedResultExp < 6100L) {
            val raised = pownFNZ(x, absPow, rounding, ctxnull)
            return d128_divide_rnd_ctxnull(D128_ONE, raised, rounding, ctxnull)
        }
        val reciprocal = d128_divide_rnd_ctxnull(D128_ONE, x, rounding, ctxnull)
        return pownFNZ(reciprocal, absPow, rounding, ctxnull)
    }

    return pownFNZ_powGE3(x, n, rounding, ctxnull)
}

// Quantum-exponent guard band on the running D48 ladder value. D48 is a bare
// finite carrier -- it has no infinity -- so the ladder guards qExp instead of
// relying on saturation. A D48 coefficient is at most 48 digits, so a value with
// qExp > OVER has magnitude ≥ 10^6200 and one with qExp < UNDER has magnitude
// < 10^-6203 -- both unrepresentable in every decimal128 cohort -- hence clamping
// here never drops a representable result. The ladder magnitude is monotonic, so
// the first band crossing is terminal → the correctly-signed overflow / underflow.
private const val POWN_QEXP_OVER = 6200
private const val POWN_QEXP_UNDER = -6250

private fun pownFNZ_powGE3(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    verify("") { n >= 3 }
    return pown_d48Positive(d48_fromD128(x, d128_signFlag(x)), n.toLong(), pownPositiveExact(x, n), rounding, ctxnull)
}

// MARK: D48-base bodies (shared with compound, CompoundD48OnePlusXWorkOrder.md CX-2)

// Left-to-right binary exponentiation m^n (n >= 1) in the 48-digit D48 domain.
// Stops at the first guard-band crossing and returns that value: the caller
// tests d48_qExp against POWN_QEXP_OVER / POWN_QEXP_UNDER.
internal fun pown_d48Ladder(m: D48, n: Long): D48 {
    if (n == 1L) {
        return m   // the top-bit shift needs n >= 2
    }
    var z = m
    var bit = 1L shl (62 - n.countLeadingZeroBits())
    while (bit != 0L) {
        z = d48_square(z)
        if ((n and bit) != 0L) {
            z = d48_multiply(z, m)
        }
        if ((d48_qExp(z) > POWN_QEXP_OVER) || (d48_qExp(z) < POWN_QEXP_UNDER)) {
            return z
        }
        bit = bit shr 1
    }
    return z
}

// m^n for n >= 2 over D48, rounded once into decimal128. `exact` says the true
// power is exact in decimal128 (pownPositiveExact): no exact rule gates the ladder
// (an exact power never leaves 48 digits, so the ladder never rounded it), so z is
// rounded as is -- the documented 1-ulp gap near 1. Its tail can still fall below
// 48 digits and land z on a decimal128 point: Inexact comes from the operands, not z.
internal fun pown_d48Positive(m: D48, n: Long, exact: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    verify("") { n >= 2L }
    val resultSign = d48_signFlag(m) && (n and 1L) != 0L
    val z = pown_d48Ladder(m, n)
    if (d48_qExp(z) > POWN_QEXP_OVER) {
        return finalizeOverflow_ctxnull(resultSign, rounding, ctxnull)
    }
    if (d48_qExp(z) < POWN_QEXP_UNDER) {
        return finalizeUnderflowFullySwamped(resultSign, rounding, ctxnull)
    }
    val r = finalizeD48_ctxnull(z, rounding, ctxnull)
    return if (exact) r else d48_forceInexact(r, ctxnull)
}

// 1/m^absPow (absPow >= 1) over D48: ladder on absPow, one D48 divide 1/z, one
// final rounding. The caller has already run the exact rule, so the result is
// inexact. The guard bands are inverted: a huge z means 1/z fully underflows, a
// tiny z means 1/z overflows.
internal fun pown_d48Negative(m: D48, absPow: Long, rounding: Int, ctxnull: Context?): Decimal128 {
    verify("") { absPow >= 1L }
    val resultSign = d48_signFlag(m) && (absPow and 1L) != 0L
    val z = pown_d48Ladder(m, absPow)
    if (d48_qExp(z) > POWN_QEXP_OVER) {
        return finalizeUnderflowFullySwamped(resultSign, rounding, ctxnull)
    }
    if (d48_qExp(z) < POWN_QEXP_UNDER) {
        return finalizeOverflow_ctxnull(resultSign, rounding, ctxnull)
    }
    val r = finalizeD48_ctxnull(d48_divide(d48_fromInt32(1), z), rounding, ctxnull)
    return d48_forceInexact(r, ctxnull)
}

// log1p(eps) for |eps| < 10^-5: eps*sum (-1)^(k+1)*eps^(k-1)/k, Horner in D48. Ten terms
// reach 48 digits relative to eps however small eps is; the general
// d48_logMagnitude is only absolutely accurate near 1.
internal fun d48_log1pSeries(eps: D48): D48 {
    val w = D48_LOG1P_WEIGHTS
    var acc = w[w.size - 1]
    var k = w.size - 2
    while (k >= 0) {
        acc = d48_fma(acc, eps, w[k])
        k -= 1
    }
    return d48_multiply(acc, eps)
}

// True if x^n (n >= 2) has at most 34 significant digits, i.e. is exact in
// decimal128 before range limits: c'^n < 10^34 with c' the coefficient of x
// stripped of trailing zeros (c' not a multiple of 10, so neither is c'^n).
private fun pownPositiveExact(x: Decimal128, n: Int): Boolean {
    return pown_positiveExactCoeff(d128_u128(x), n.toLong())
}

// pownPositiveExact on a coefficient: c^n has at most 34 significant digits.
internal fun pown_positiveExactCoeff(cIn: U128, n: Long): Boolean {
    var c = cIn
    while (true) {
        val qr = divRem_q128r64_128x64(c.dw0, c.dw1, 10L)
        if (qr.remDw0 != 0L) {
            break
        }
        c = U128(qr.quotDw0, qr.quotDw1)
    }
    if ((c.dw0 == 1L) && (c.dw1 == 0L)) {
        return true
    }
    var p = U128(1L, 0L)
    var i = 0L
    while (i < n) {   // c >= 2: at most 113 rounds before p >= 10^34
        val t = mul_256_128x128(p.dw0, p.dw1, c.dw0, c.dw1)
        if (((t.dw2 or t.dw3) != 0L) || isGe_pow10_34_bool_128(t.dw0, t.dw1)) {
            return false
        }
        p = U128(t.dw0, t.dw1)
        i += 1
    }
    return true
}

// Clamps an exponent to +/-10^9; finalize turns it into the overflow or
// underflow it stands for.
private fun saturate(v: Long): Int {
    return maxOf(-1_000_000_000L, minOf(1_000_000_000L, v)).toInt()
}

// Exact 1/x^m (m >= 1) when it exists in decimal128, else nil. Strip x's
// trailing zeros: x = c'*10^e. 1/x^m is a terminating decimal iff c' = 2^a or
// 5^b (or 1), and fits 34 digits iff a*m <= 48 (5^48 < 10^34) or b*m <= 112
// (2^112 < 10^34). The result takes the exponent closest to the preferred n*Q(x).
private fun pownNegativeExact(x: Decimal128, m: Long, rounding: Int, ctxnull: Context?): Decimal128? {
    return pown_negativeExactCoeff(d128_signFlag(x), d128_u128(x), d128_qExp(x), d128_qExp(x), m, rounding, ctxnull)
}

// pownNegativeExact on a value c*10^qExp with sign `xSign` (m >= 1); an exact
// result takes the exponent nearest -m*`preferredBaseQExp` (the base's quantum
// exponent before any trailing zeros were stripped).
internal fun pown_negativeExactCoeff(
    xSign: Boolean, c: U128, qExp: Int, preferredBaseQExp: Int, m: Long, rounding: Int, ctxnull: Context?
): Decimal128? {
    val p2 = ctz128(c)
    var odd = shr_128_128(c.dw0, c.dw1, p2)
    var q5 = 0
    while (true) {
        val qr = divRem_q128r64_128x64(odd.dw0, odd.dw1, 5L)
        if (qr.remDw0 != 0L) {
            break
        }
        odd = U128(qr.quotDw0, qr.quotDw1)
        q5 += 1
    }
    if ((odd.dw0 != 1L) || (odd.dw1 != 0L)) {
        return null                          // c' has a prime factor other than 2 and 5
    }
    val t = minOf(p2, q5)
    val a = (p2 - t).toLong()                // power of two left after stripping tens
    val b = (q5 - t).toLong()                // power of five left (a and b are not both > 0)
    val e = qExp.toLong() + t
    var coeff = U128(1L, 0L)
    var k = 0L                               // 1/x^m = coeff · 10^(−k − e·m)
    if (a > 0L) {
        if (a * m > 48L) {
            return null
        }
        var i = 0L
        while (i < a * m) {
            coeff = mul_128_128x128(coeff.dw0, coeff.dw1, 5L, 0L)
            i += 1
        }
        k = a * m
    } else if (b > 0L) {
        if (b * m > 112L) {
            return null
        }
        coeff = shl_128_128(1L, 0L, (b * m).toInt())
        k = b * m
    }
    val sign = xSign && ((m and 1L) != 0L)
    return d48_exactWithPreferred(
        sign, coeff, saturate(-k - e * m), saturate(-m * preferredBaseQExp.toLong()),
        rounding, ctxnull
    )
}

// pown for n <= -2: the exact rule, else pown_d48Negative.
private fun pownFNZ_negative_d48(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    verify("") { n <= -2 }
    val absPow = -(n.toLong())   // Int.MIN_VALUE safe (K-9)
    val exact = pownNegativeExact(x, absPow, rounding, ctxnull)
    if (exact != null) {
        return exact
    }
    return pown_d48Negative(d48_fromD128(x, d128_signFlag(x)), absPow, rounding, ctxnull)
}

// MARK: exact builders

// +/-1 carrying quantum exponent `qExp` (in [-33, 0]); coefficient is 10^(-qExp).
internal fun d128_oneWithQExp(sign: Boolean, qExp: Int): Decimal128 {
    val p = -qExp
    return Decimal128(sign, qExp, fromLoHi_128_64x64(pow10_128_dw0(p), pow10_128_dw1(p)))
}

// +/-10^n with the preferred cohort exponent `preferredQExp`; `finalize` clamps
// the exponent into range / overflows in the large-n branch.
private fun tenPowN(sign: Boolean, n: Int, preferredQExp: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val coeffExp = n - preferredQExp
    if (coeffExp <= 0 || coeffExp > 33) {
        return finalize_128_ctxnull(sign, n, fromLoHi_128_64x64(1L, 0L), RESIDUE_EXACT, rounding, ctxnull)
    }
    return finalize_128_ctxnull(
        sign, preferredQExp,
        fromLoHi_128_64x64(pow10_128_dw0(coeffExp), pow10_128_dw1(coeffExp)),
        RESIDUE_EXACT, rounding, ctxnull
    )
}
