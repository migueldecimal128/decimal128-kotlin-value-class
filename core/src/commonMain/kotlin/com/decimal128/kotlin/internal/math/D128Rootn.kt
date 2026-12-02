// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 rootn(x, n) = x^(1/n) for integer n != 0. When |n| is a
// power of two, take sqrt repeatedly (then the reciprocal for n < 0): in D48 with one
// final round when that is two or more steps, as single D128 operations for n = 2 and
// n = +-1. Otherwise 10^(log10|x| / n) in D48, rounded once with the result's sign
// (rootnGeneral_d48). Correctly rounded except in the documented 1-ulp gap near 1 in
// directed modes (CrossPlatformArchitecture.md Section 12, "Transcendental Accuracy").

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_divide_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFIN
import com.decimal128.kotlin.internal.core.d128_isINF
import com.decimal128.kotlin.internal.core.d128_isNAN
import com.decimal128.kotlin.internal.core.d128_isZER
import com.decimal128.kotlin.internal.core.D128_NEG_INFINITY
import com.decimal128.kotlin.internal.core.d128_negate
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_sqrt_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_sqrt_tte
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.forMagnitude
import com.decimal128.kotlin.internal.core.InvalidCause
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.d128_isFNZ
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d48_ambiguous
import com.decimal128.kotlin.internal.core.d48_divide
import com.decimal128.kotlin.internal.core.d48_exactWithPreferred
import com.decimal128.kotlin.internal.core.d48_forceInexact
import com.decimal128.kotlin.internal.core.d48_fromInt32
import com.decimal128.kotlin.internal.core.d48_qExp
import com.decimal128.kotlin.internal.core.d48_sqrt
import com.decimal128.kotlin.internal.core.finalizeD48_ctxnull
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.finalize_256_ctxnull
import com.decimal128.kotlin.internal.core.TINY_SCI_EXP
import com.decimal128.kotlin.internal.core.d48_onePlusTiny
import com.decimal128.kotlin.internal.core.d48_sciExp
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.d48_toLongOrMin
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.U256
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.divRem_q128r64_128x64
import com.decimal128.kotlin.internal.primitive.mul_256_128x128
import com.decimal128.kotlin.internal.primitive.shr_128_128
import kotlin.math.abs
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D128_ROOTN_ONE: Decimal128 = d128_fromInt64(1L)

// IEEE 754-2019 §9.2 rootn(x, n) = x^(1/n) for integer n ≠ 0. Ported from the
// Swift reference (D128Rootn.swift). When |n| is a power of two, take √
// repeatedly (then the reciprocal for n < 0): in D48 with one final round when
// that is two or more steps, as single Decimal128 operations for n = 2 and n = ±1.
// Otherwise |x|^(1/n) via pow, restoring the sign for odd n. Correctly rounded
// except in the documented 1-ulp gap near 1 in directed modes
// (CrossPlatformArchitecture.md, "Transcendental accuracy").

internal fun d128_rootn_tte(x: Decimal128, n: Int): Decimal128 {
    return d128_rootn_rnd_ctxnull(x, n, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_rootn_rnd(x: Decimal128, n: Int, rnd: Int): Decimal128 {
    return d128_rootn_rnd_ctxnull(x, n, rnd, null)
}
internal fun d128_rootn_ctx(x: Decimal128, n: Int, ctx: Context): Decimal128 {
    return d128_rootn_rnd_ctxnull(x, n, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 rootn(x, n) = x^(1/n) for integer n != 0.
// Correctly rounded, except within the documented 1-ulp gap
// (CrossPlatformArchitecture.md, "Transcendental accuracy").
internal fun d128_rootn_rnd_ctxnull(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_rootn_rnd_ctxnull(x, n, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (n == 0) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.ROOTN_BAD_ARGS)
    }
    val xSign = d128_signFlag(x)
    val nIsOdd = (n and 1) != 0

    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            // rootn(+-0, n): n < 0 -> +-inf (divideByZero); n > 0 -> +-0. Sign
            // carries only for odd n.
            val resultSign = nIsOdd && xSign
            if (n < 0) {
                return ctxSignalDivByZero_ctxnull(ctxnull, resultSign)
            }
            return d128_zero(resultSign, 0)
        }
        if (xSign && !nIsOdd) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.ROOTN_BAD_ARGS) // even root of negative
        }
        return rootnFNZ(x, n, rounding, ctxnull)
    }
    if (d128_isNAN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isINF(x) }
    if (xSign && nIsOdd) {
        return if (n < 0) d128_zero(true, 0) else D128_NEG_INFINITY // -inf, odd n
    }
    if (xSign) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.ROOTN_BAD_ARGS) // -inf, even n
    }
    return if (n < 0) D128_ZERO else D128_POS_INFINITY // +inf
}

private fun rootnFNZ(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    // |n| as a Long magnitude (handles n == Int.MIN_VALUE without overflow).
    val nAbs = if (n < 0) -n.toLong() else n.toLong()

    if (nAbs.countOneBits() == 1) {
        // |n| is a power of two: x^(1/n) = √ applied `shifts` times. When that
        // would round more than once (two or more √ steps, or a √ followed by 1/z),
        // run the whole chain in D48 and round once. n = 2 and n = ±1 stay single
        // Decimal128 operations (below). Intermediate roots there are quiet /
        // ties-to-even; the last honors the caller's rounding + flags.
        val shifts = nAbs.countTrailingZeroBits()
        val steps = shifts + (if (n < 0) 1 else 0)
        if (steps >= 2) {
            return rootnChain_d48(x, shifts, n < 0, rounding, ctxnull)
        }
        var z = x
        var i = 0
        while (i < shifts) {
            z = if (i == shifts - 1) d128_sqrt_rnd_ctxnull(z, rounding, ctxnull) else d128_sqrt_tte(z)
            i += 1
        }
        if (n < 0) {
            z = d128_divide_rnd_ctxnull(D128_ROOTN_ONE, z, rounding, ctxnull)
        }
        return z
    }

    return rootnGeneral_d48(x, n, rounding, ctxnull)
}

// MARK: - D48 route for general n (RootnGeneralNWorkOrder.md)

// x^(1/n) for |n| >= 3 not a power of two (x < 0 only for odd n): 10^u with
// u = log10|x| / n in D48 -- n is exact and 1/n is never formed, so no rounded
// exponent gets magnified by |ln(result)| -- rounded once with the result's
// sign. |u| <= 2,059, so 10^u never over- or underflows and keeps about 8 guard
// digits (pow's bound). An integer u, or a result too close to a rounding
// boundary, goes to the exact rule; then the tiny rule; anything left is rounded
// as is: the documented 1-ulp gap near 1.
private fun rootnGeneral_d48(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val sign = d128_signFlag(x)
    val u = d48_divide(d48_logMagnitude(d48_fromD128(x, false), true), d48_fromInt32(n))
    val l = d48_toLongOrMin(u)
    if (l != Long.MIN_VALUE) {
        // 10^u is a power of ten (rootn(1000, 3) = 10): exact iff (10^u)^n == |x|.
        val r = rootnExactGeneral(x, n, U128(1L, 0L), l, rounding, ctxnull)
        if (r != null) {
            return r
        }
        return d48_forceInexact(
            finalize_128_ctxnull(sign, l.toInt(), U128(1L, 0L), RESIDUE_EXACT, rounding, ctxnull), ctxnull
        )
    }
    val s = exp10Scaled_d48(u)
    val uMag = mulPow10_320(1000L, 0L, 0L, 0L, 0L, maxOf(0, d48_sciExp(u) + 1))
    val e = add_320_320x320(
        E_EXP_D48.dw0, E_EXP_D48.dw1, E_EXP_D48.dw2, E_EXP_D48.dw3, E_EXP_D48.dw4,
        uMag.dw0, uMag.dw1, uMag.dw2, uMag.dw3, uMag.dw4
    )
    if (ambiguousScaled(s, e)) {
        // An exact root lands on a 34-digit point: test the ties-to-even candidate.
        val candidate = finalize_256_ctxnull(
            false, d48_qExp(s.z) + s.n,
            U256(s.z.coeffDw0, s.z.coeffDw1, s.z.coeffDw2, 0L), RESIDUE_EXACT, ROUND_TIES_TO_EVEN, null
        )
        if (d128_isFNZ(candidate)) {
            val r = rootnExactGeneral(x, n, d128_u128(candidate), d128_qExp(candidate).toLong(), rounding, ctxnull)
            if (r != null) {
                return r
            }
        }
        if (d48_sciExp(u) < TINY_SCI_EXP - 1) {
            // 10^u = 1 ± tiny, decided by u's sign; the magnitude rounds in the
            // mode that gives the signed result the caller's rounding.
            val r = d48_onePlusTiny(!d48_signFlag(u), forMagnitude(rounding, sign), ctxnull)
            return d48_forceInexact(if (sign) d128_negate(r) else r, ctxnull)
        }
    }
    return finalizeScaled(sign, s.z, s.n, rounding, ctxnull)
}

// If y = cy*10^qy is exactly |x|^(1/n), return +/-y at the exponent nearest the
// preferred floor(Q(x)/n) (RootnGeneralNWorkOrder.md RN-3); nil otherwise. Integers
// only, with x and y stripped of trailing zeros: n > 0 needs qx = n*qy and
// cy^n = cx (cx < 10^34, so the power is abandoned once it passes cx); n < 0
// needs cx*cy^|n| = 10^k with k = n*qy - qx, so both coefficients are 2^a*5^b
// and it reduces to exponent arithmetic.
private fun rootnExactGeneral(
    x: Decimal128, n: Int, cy: U128, qy: Long, rounding: Int, ctxnull: Context?
): Decimal128? {
    val ys = stripTens(cy, qy)
    val xs = stripTens(d128_u128(x), d128_qExp(x).toLong())
    val nqy = n.toLong() * ys.q   // |n| < 2^31, |qy| < 2^14: no overflow
    val yIsOne = (ys.c.dw0 == 1L) && (ys.c.dw1 == 0L)
    if (n > 0) {
        if (nqy != xs.q) {
            return null
        }
        var p = U128(1L, 0L)
        if (!yIsOne) {
            var j = 0
            while (cmp_int_128x128(p.dw0, p.dw1, xs.c.dw0, xs.c.dw1) < 0) {   // cy >= 2: at most 113 rounds
                val t = mul_256_128x128(p.dw0, p.dw1, ys.c.dw0, ys.c.dw1)
                if ((t.dw2 or t.dw3) != 0L) {
                    return null
                }
                p = U128(t.dw0, t.dw1)
                j += 1
            }
            if (j != n) {
                return null
            }
        }
        if ((p.dw0 != xs.c.dw0) || (p.dw1 != xs.c.dw1)) {
            return null
        }
    } else {
        val k = nqy - xs.q
        val fy = twoFive(ys.c)
        val fx = twoFive(xs.c)
        if ((fy == null) || (fx == null)) {
            return null
        }
        // cx·cy^m = 2^(fx.a + m·fy.a) · 5^(fx.b + m·fy.b); both exponents must be k.
        val m = abs(n.toLong())
        var a = fx[0]
        var b = fx[1]
        if (!yIsOne) {
            if (m > 400L) {
                return null   // cy >= 2: cy^m would dwarf any 10^k in range
            }
            a += m * fy[0]
            b += m * fy[1]
        }
        if ((a != k) || (b != k)) {
            return null
        }
    }
    val q = d128_qExp(x)
    var preferred = q / n
    if (((q % n) != 0) && ((q < 0) != (n < 0))) {
        preferred -= 1   // ⌊Q(x)/n⌋
    }
    return d48_exactWithPreferred(d128_signFlag(x), ys.c, ys.q.toInt(), preferred, rounding, ctxnull)
}

// x^(+/-1/2^shifts) for x > 0 over D48, rounded once. The boundary test gates the
// exactness check (rootnExact); a result it doesn't decide is rounded as is, and
// is inexact. Error bound: each sqrt halves the error so far and adds 1/2 ulp (< 1
// ulp in total), 1/z adds 1/2: under 1.5 units; 40 leaves wide slack.
private fun rootnChain_d48(x: Decimal128, shifts: Int, invert: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    var z = d48_fromD128(x, false)
    var j = 0
    while (j < shifts) {
        z = d48_sqrt(z)
        j += 1
    }
    if (invert) {
        z = d48_divide(d48_fromInt32(1), z)
    }
    if (d48_ambiguous(U320(z.coeffDw0, z.coeffDw1, z.coeffDw2, 0L, 0L), d48_qExp(z), U320(40L))) {
        // Near a boundary. An exact root lands on a 34-digit point: check it exactly.
        val candidate = finalizeD48_ctxnull(z, ROUND_TIES_TO_EVEN, null)
        val exact = rootnExact(x, shifts, invert, candidate, rounding, ctxnull)
        if (exact != null) {
            return exact
        }
    }
    return d48_forceInexact(finalizeD48_ctxnull(z, rounding, ctxnull), ctxnull)
}

// (c, q) with c free of trailing zeros: the same value c·10^q. q is a Long (K-9:
// rootnExact shifts it by up to 31).
private value class Stripped(val c: U128, val q: Long)

// (c, q) with c free of trailing zeros: the same value c*10^q.
private fun stripTens(cIn: U128, qIn: Long): Stripped {
    var c = cIn
    var q = qIn
    while ((c.dw0 or c.dw1) != 0L) {
        val qr = divRem_q128r64_128x64(c.dw0, c.dw1, 10L)
        if (qr.remDw0 != 0L) {
            break
        }
        c = U128(qr.quotDw0, qr.quotDw1)
        q += 1L
    }
    return Stripped(c, q)
}

// c = 2^a * 5^b exactly, or nil.
private fun twoFive(cIn: U128): LongArray? {
    val p2 = ctz128(cIn)
    var c = shr_128_128(cIn.dw0, cIn.dw1, p2)
    var q5 = 0L
    while (true) {
        val qr = divRem_q128r64_128x64(c.dw0, c.dw1, 5L)
        if (qr.remDw0 != 0L) {
            break
        }
        c = U128(qr.quotDw0, qr.quotDw1)
        q5 += 1L
    }
    if ((c.dw0 != 1L) || (c.dw1 != 0L)) {
        return null
    }
    return longArrayOf(p2.toLong(), q5)
}

// If y = candidate is exactly x^(+/-1/2^shifts), return it at the exponent
// closest to the preferred one the Decimal128 chain would give (sqrt: floor(Q/2) per step;
// 1/z: -Q(z)). Exact test in integers: y^(2^s) == x, or y^(2^s)*x == 1.
//
// y^(2^s) == x needs the power to equal x's coefficient (< 2^113), so it is
// computed in U128 and abandoned on overflow; y^(2^s)*x = 10^k needs both
// stripped coefficients to be 2^a*5^b, which reduces it to exponent arithmetic.
private fun rootnExact(
    x: Decimal128, shifts: Int, invert: Boolean, candidate: Decimal128, rounding: Int, ctxnull: Context?
): Decimal128? {
    if (!d128_isFNZ(candidate)) {
        return null
    }
    val ys = stripTens(d128_u128(candidate), d128_qExp(candidate).toLong())
    val xs = stripTens(d128_u128(x), d128_qExp(x).toLong())
    // ys.q · 2^shifts, shifts <= 63 (|n| <= 2^63). An exact root has |ys.q · 2^shifts|
    // within a few thousand, so a product that doesn't fit Long is not exact: `shl` would
    // drop its high bits silently, hence the round-trip check.
    val qPow = ys.q shl shifts
    if ((qPow shr shifts) != ys.q) {
        return null
    }
    if (!invert) {
        var p = ys.c
        var j = 0
        while (j < shifts) {
            val t = mul_256_128x128(p.dw0, p.dw1, p.dw0, p.dw1)
            if ((t.dw2 or t.dw3) != 0L) {
                return null
            }
            p = U128(t.dw0, t.dw1)
            j += 1
        }
        if ((p.dw0 != xs.c.dw0) || (p.dw1 != xs.c.dw1) || (qPow != xs.q)) {
            return null
        }
    } else {
        // y^(2^s) · x = P·c_x · 10^(qPow + q_x) must equal 1.
        val qSum = qPow + xs.q
        val qSumOverflow = ((qPow xor qSum) and (xs.q xor qSum)) < 0L   // addingReportingOverflow
        if (qSumOverflow) {
            return null
        }
        val k = 0L - qSum
        val kOverflow = (qSum and k) < 0L                                // 0 - Long.MIN_VALUE
        if (kOverflow) {
            return null
        }
        if ((k < 0L) || (k > 231L)) {
            return null
        }
        val fy = twoFive(ys.c)
        val fx = twoFive(xs.c)
        if ((fy == null) || (fx == null)) {
            return null
        }
        // fy.a, fy.b <= 113 (cy < 2^113): past k <= 231 once shifted, unless they are 0.
        val ya = fy[0] shl shifts
        val yb = fy[1] shl shifts
        if (((ya shr shifts) != fy[0]) || ((yb shr shifts) != fy[1])) {
            return null
        }
        val a = ya + fx[0]
        val b = yb + fx[1]
        val aOverflow = ((ya xor a) and (fx[0] xor a)) < 0L
        val bOverflow = ((yb xor b) and (fx[1] xor b)) < 0L
        if (aOverflow || bOverflow || (a != k) || (b != k)) {
            return null
        }
    }
    var preferred = d128_qExp(x)
    var j = 0
    while (j < shifts) {
        preferred = preferred shr 1   // ⌊Q/2⌋ (arithmetic shift)
        j += 1
    }
    if (invert) {
        preferred = -preferred
    }
    return d48_exactWithPreferred(false, ys.c, ys.q.toInt(), preferred, rounding, ctxnull)
}
