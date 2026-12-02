// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 lnp1, log2p1, log10p1, expm1, exp10m1
// (LogP1ExpM1WorkOrder.md), each in D48 with one final rounding. Correctly rounded
// except in the documented 1-ulp gap (CrossPlatformArchitecture.md Section 12,
// "Transcendental Accuracy").
//
// Log family, L = ln(1 + x): |x| < 10^-5 runs the log1p series on x (exact in D48,
// accurate relative to x however small); otherwise t = 1 + x is formed in D48 -- exact
// for 10^-5 <= |x| < 10^48 -- and d48_logMagnitude(t) sees t - 1 = x exactly. log10p1
// / log2p1 divide L by ln 10 / ln 2.
//
// Exp family: |x| < 10^-5 runs the expm1 series (on x * ln10 for exp10m1); otherwise
// the exp / exp10 kernel gives S = e^x / 10^x and r = S - 1 in D48, with the ambiguity
// bound scaled by the digits the subtraction cancels.
//
// A result near a rounding boundary goes, in order, to the exact rules, the tiny
// rules, then R2 / RN / RP (LogP1ExpM1WorkOrder.md Section 3); one none of them
// decides is rounded as is.

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D48
import com.decimal128.kotlin.internal.core.InvalidCause.LOG_OF_NEG_NUMBER
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.TINY_SCI_EXP
import com.decimal128.kotlin.internal.core.cmpMagFnzFnz
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFIN
import com.decimal128.kotlin.internal.core.d128_isINF
import com.decimal128.kotlin.internal.core.d128_isNAN
import com.decimal128.kotlin.internal.core.d128_isZER
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d48_add
import com.decimal128.kotlin.internal.core.d48_ambiguous48
import com.decimal128.kotlin.internal.core.d48_cmpMag
import com.decimal128.kotlin.internal.core.d48_divide
import com.decimal128.kotlin.internal.core.d48_fma
import com.decimal128.kotlin.internal.core.d48_forceInexact
import com.decimal128.kotlin.internal.core.d48_fromInt32
import com.decimal128.kotlin.internal.core.d48_fromSignQExp_64x64x64
import com.decimal128.kotlin.internal.core.d48_isZero
import com.decimal128.kotlin.internal.core.d48_multiply
import com.decimal128.kotlin.internal.core.d48_nudge_320
import com.decimal128.kotlin.internal.core.d48_qExp
import com.decimal128.kotlin.internal.core.d48_roundToIntegralTiesToAway
import com.decimal128.kotlin.internal.core.d48_sciExp
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.d48_subtract
import com.decimal128.kotlin.internal.core.d48_toLongOrMin
import com.decimal128.kotlin.internal.core.d48_u320
import com.decimal128.kotlin.internal.core.finalizeD48_ctxnull
import com.decimal128.kotlin.internal.core.finalizeOverflow_ctxnull
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul_1
import com.decimal128.kotlin.internal.primitive.divRem_q128r64_128x64
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.mul_128_128x128
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.sub_128_128x128
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D48_EXP10M1_MINUS_ONE: D48 = d48_fromInt32(50)

private val D48_EXP10M1_OVERFLOW: D48 = d48_fromInt32(6200)

private val D128_LOGP1_ONE: Decimal128 = d128_fromInt64(1L)

// IEEE 754-2019 §9.2 lnp1, log2p1, log10p1, expm1, exp10m1
// (LogP1ExpM1WorkOrder.md), each in D48 with one final rounding. Correctly
// rounded except in the documented 1-ulp gap (CrossPlatformArchitecture.md,
// "Transcendental accuracy").
//
// Log family, L = ln(1 + x): |x| < 10^-5 runs the log1p series on x (exact in
// D48, accurate relative to x however small); otherwise t = 1 + x is formed in
// D48 -- exact for 10^-5 <= |x| < 10^48 -- and d48_logMagnitude(t) sees t − 1 = x
// exactly. log10p1 / log2p1 divide L by ln 10 / ln 2.
// Exp family: |x| < 10^-5 runs the expm1 series (on x·ln10 for exp10m1);
// otherwise the exp / exp10 kernel gives S = e^x / 10^x and r = S − 1 in D48,
// with the ambiguity bound scaled by the digits the subtraction cancels.
// A result near a rounding boundary goes, in order, to the exact rules, the tiny
// rules, then R2 / RN / RP (§3); one none of them decides is rounded as is.

// Ambiguity bounds, in units of the D48 result's 48th digit (§2; Phase 0 maxima:
// series 6, log kernel 570, exp kernel 45 units of S). The +1 is the divide by
// ln 10 / ln 2 (log family). Self-contained constants (no cross-file init).
private val E_SERIES_D48: U320 = U320(100L)
private val E_LOG_D48: U320 = U320(10_000L)

// The series / kernel switch: |x| < 10^-5, i.e. sciExp(x) < -5.
private const val SERIES_SCI_EXP: Int = -5

// R2 holds for sciExp(x) < R2_SCI_EXP (Phase 0: valid through −18, fails at −17).
private const val R2_SCI_EXP: Int = -17

// RN holds for sciExp(δ) + k < RN_SCI_EXP (valid through −36, fails at −35).
private const val RN_SCI_EXP: Int = -35

private const val LOGP1_BASE_E: Int = 0
private const val LOGP1_BASE_2: Int = 2
private const val LOGP1_BASE_10: Int = 10

// MARK: - lnp1 / log2p1 / log10p1 ladders

internal fun d128_lnp1_tte(x: Decimal128): Decimal128 {
    return d128_lnp1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_lnp1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_lnp1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_lnp1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_lnp1_rnd_ctxnull(x, ctx.round, ctx)
}
// IEEE 754-2019 Section 9.2 lnp1(x) = ln(1 + x), computed in D48 with one
// final rounding: accurate for x near 0, where ln(1 + x) composed in
// decimal128 loses digits. Correctly rounded, except within the documented
// 1-ulp gap (CrossPlatformArchitecture.md, "Transcendental accuracy").
internal fun d128_lnp1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_lnp1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logP1Dispatch(x, LOGP1_BASE_E, rounding, ctxnull)
}

internal fun d128_log2p1_tte(x: Decimal128): Decimal128 {
    return d128_log2p1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_log2p1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log2p1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_log2p1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log2p1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_log2p1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log2p1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logP1Dispatch(x, LOGP1_BASE_2, rounding, ctxnull)
}

internal fun d128_log10p1_tte(x: Decimal128): Decimal128 {
    return d128_log10p1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_log10p1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_log10p1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_log10p1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_log10p1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_log10p1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_log10p1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    return logP1Dispatch(x, LOGP1_BASE_10, rounding, ctxnull)
}

// MARK: - expm1 / exp10m1 ladders

internal fun d128_expm1_tte(x: Decimal128): Decimal128 {
    return d128_expm1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_expm1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_expm1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_expm1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_expm1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_expm1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_expm1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            return x                                         // expm1(±0) = ±0
        }
        return expM1FNZ(x, rounding, ctxnull)
    }
    return expM1NonFinite(x, ctxnull)
}

internal fun d128_exp10m1_tte(x: Decimal128): Decimal128 {
    return d128_exp10m1_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_exp10m1_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_exp10m1_rnd_ctxnull(x, rnd, null)
}
internal fun d128_exp10m1_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_exp10m1_rnd_ctxnull(x, ctx.round, ctx)
}
internal fun d128_exp10m1_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_exp10m1_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            return x                                         // exp10m1(±0) = ±0
        }
        return exp10M1FNZ(x, rounding, ctxnull)
    }
    return expM1NonFinite(x, ctxnull)
}

// MARK: - Special values (IEEE 754-2019 §9.2, LP-6)

// Log family: -1 -> -inf with divideByZero; below -1 (and -inf) -> invalid; +inf -> +inf.
private fun logP1Dispatch(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            return x                                         // ±0, sign and exponent kept
        }
        if (d128_signFlag(x)) {
            val cmp = cmpMagFnzFnz(x, D128_LOGP1_ONE)
            if (cmp == 0) {
                return ctxSignalDivByZero_ctxnull(ctxnull, true)
            }
            if (cmp > 0) {
                return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
            }
        }
        return logP1FNZ(x, base, rounding, ctxnull)
    }
    if (d128_isNAN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isINF(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, LOG_OF_NEG_NUMBER)
    }
    return D128_POS_INFINITY
}

// Exp family: +inf -> +inf, -inf -> -1 exactly, NaN propagates.
private fun expM1NonFinite(x: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_isNAN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isINF(x) }
    return if (d128_signFlag(x)) d128_fromInt64(-1L) else D128_POS_INFINITY
}

// MARK: - Log family

// ln(1 + x) / ln(base) for a finite non-zero x > -1.
private fun logP1FNZ(x: Decimal128, base: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val xd = d48_fromD128(x, d128_signFlag(x))
    val series = d128_sciExp(x) < SERIES_SCI_EXP
    val t = if (series) null else d48_add(D48_ONE, xd)       // 1 + x, kernel path only
    val l = if (t == null) d48_log1pSeries(xd) else d48_logMagnitude(t, false)
    if (base == LOGP1_BASE_E) {
        // The kernel path has no rule after it, so (as ln) it skips the test.
        if (series && d48_ambiguous48(l, E_SERIES_D48)) {
            if (d128_sciExp(x) < TINY_SCI_EXP) {
                return nudgeD128(x, false, rounding, ctxnull)    // x − x²/2: x nudged down
            }
            val r2 = secondOrder(x, false, rounding, ctxnull)
            if (r2 != null) {
                return r2
            }
        }
        return d48_forceInexact(finalizeD48_ctxnull(l, rounding, ctxnull), ctxnull)
    }
    val r = d48_divide(l, if (base == LOGP1_BASE_10) D48_LN10 else D48_LN_TABLE[2])
    // The series path has no rule (x/ln2, x/ln10 are irrational): only the kernel
    // path runs the test.
    if (t != null && d48_ambiguous48(r, add_320_320x320(E_LOG_D48.dw0, E_LOG_D48.dw1, E_LOG_D48.dw2, E_LOG_D48.dw3, E_LOG_D48.dw4, 1L, 0L, 0L, 0L, 0L))) {
        if (d128_sciExp(x) < 34) {
            // 1 + x is exact (t); every exact case is below 10^34.
            val k = logP1ExactPower(t, base)
            if (k != 0) {
                return d128_fromInt64(k.toLong())
            }
        } else if ((base == LOGP1_BASE_10) && isExactPowerOf10(x)) {
            // RP: log10(10^k + 1) = k + 1/(10^k·ln10) − …: k nudged up.
            return d48_nudge_320(false, 0, U320(d128_sciExp(x).toLong()), true, rounding, ctxnull)
        }
    }
    return d48_forceInexact(finalizeD48_ctxnull(r, rounding, ctxnull), ctxnull)
}

// k if the exact t = 1 + x is base^k (base 2 or 10, k != 0), else nil.
private fun logP1ExactPower(t: D48, base: Int): Int {
    var c = d48_u320(t)
    var q = d48_qExp(t)
    while (true) {
        val qr = divPow10_q320res_320_recipmul_1(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4)
        if (qr.residue != 0) {
            break
        }
        c = qr.quot()
        q += 1
    }
    if ((c.dw2 or c.dw3 or c.dw4) != 0L) {
        return 0                      // c' >= 2^128: neither 1, 2^k (k <= 112) nor 5^k (k <= 34)
    }
    val u = U128(c.dw0, c.dw1)
    if (base == LOGP1_BASE_10) {
        return if ((u.dw0 == 1L) && (u.dw1 == 0L) && (q != 0)) q else 0
    }
    if (q == 0) {
        // t = c': a power of two other than 1
        val uMinus1 = sub_128_128x128(u.dw0, u.dw1, 1L, 0L)
        return if (!((u.dw0 == 1L) && (u.dw1 == 0L)) && (((u.dw0 and uMinus1.dw0) or (u.dw1 and uMinus1.dw1)) == 0L)) ctz128(u) else 0
    }
    if ((q > 0) || (q < -34)) {
        return 0                      // c'·10^q has a factor 5; 2^k needs k >= −34
    }
    var p = U128(1L, 0L)              // t = 2^q = 5^−q · 10^q; 5^34 < 2^80
    var i = 0
    while (i < -q) {
        p = mul_128_128x128(p.dw0, p.dw1, 5L, 0L)
        i += 1
    }
    return if ((u.dw0 == p.dw0) && (u.dw1 == p.dw1)) q else 0
}

// MARK: - Exp family

// expm1(x) = x*sum x^(k-1)/k!, Horner in D48 (D48_EXPM1_WEIGHTS, 9 terms): 48 digits
// relative to x for |x| < 10^-5.
internal fun d48_expm1Series(x: D48): D48 {
    val w = D48_EXPM1_WEIGHTS
    var acc = w[w.size - 1]
    var k = w.size - 2
    while (k >= 0) {
        acc = d48_fma(acc, x, w[k])
        k -= 1
    }
    return d48_multiply(acc, x)
}

// e^x - 1 for a finite non-zero x.
private fun expM1FNZ(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val neg = d128_signFlag(x)
    val sci = d128_sciExp(x)
    if (!neg && (sci >= 6)) {
        return finalizeOverflow_ctxnull(false, rounding, ctxnull)
    }
    if (neg && (sci >= 2)) {
        return minusOnePlusTiny(rounding, ctxnull)                // x <= −100: e^x < 10^-43
    }
    if (sci < SERIES_SCI_EXP) {
        val r = d48_expm1Series(d48_fromD128(x, neg))
        if (d48_ambiguous48(r, E_SERIES_D48)) {
            if (sci < TINY_SCI_EXP) {
                return nudgeD128(x, true, rounding, ctxnull)      // x + x²/2: x nudged up
            }
            val v = secondOrder(x, true, rounding, ctxnull)
            if (v != null) {
                return v
            }
        }
        return d48_forceInexact(finalizeD48_ctxnull(r, rounding, ctxnull), ctxnull)
    }
    return expM1Kernel(expScaled_d48(x), null, rounding, ctxnull)
}

// 10^x - 1 for a finite non-zero x.
private fun exp10M1FNZ(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isExactIntegral(x)) {
        return exp10M1Integer(x, rounding, ctxnull)
    }
    val neg = d128_signFlag(x)
    val xd = d48_fromD128(x, neg)
    if (!neg && (d48_cmpMag(xd, D48_EXP10M1_OVERFLOW) > 0)) {
        return finalizeOverflow_ctxnull(false, rounding, ctxnull)     // x > 6200
    }
    if (neg && (d48_cmpMag(xd, D48_EXP10M1_MINUS_ONE) > 0)) {
        return minusOnePlusTiny(rounding, ctxnull)                     // x < −50
    }
    if (d128_sciExp(x) < SERIES_SCI_EXP) {
        // u = x·ln10 is irrational: no rule applies, so no ambiguity test.
        val r = d48_expm1Series(d48_multiply(xd, D48_LN10))
        return d48_forceInexact(finalizeD48_ctxnull(r, rounding, ctxnull), ctxnull)
    }
    return expM1Kernel(exp10Scaled_d48(xd), xd, rounding, ctxnull)
}

// r = S - 1 for the kernel's S = z*10^n, rounded once. The bound scales with
// the digits the subtraction cancels: E_EXP_D48*10^max(0, sciExp(S) - sciExp(r))
// + 1 units of r's 48th digit. `xd` is exp10m1's argument (for RN), nil for expm1.
private fun expM1Kernel(s: Scaled, xd: D48?, rounding: Int, ctxnull: Context?): Decimal128 {
    val bigS = d48_fromSignQExp_64x64x64(false, d48_qExp(s.z) + s.n, s.z.coeffDw0, s.z.coeffDw1, s.z.coeffDw2)
    val r = d48_subtract(bigS, D48_ONE)
    val shift = maxOf(0, d48_sciExp(bigS) - d48_sciExp(r))
    val ex = E_EXP_D48
    val scaled = mulPow10_320(ex.dw0, ex.dw1, ex.dw2, ex.dw3, ex.dw4, shift)
    val e = add_320_320x320(scaled.dw0, scaled.dw1, scaled.dw2, scaled.dw3, scaled.dw4, 1L, 0L, 0L, 0L, 0L)
    if (d48_ambiguous48(r, e)) {
        if (d48_sciExp(bigS) < TINY_SCI_EXP) {
            return minusOnePlusTiny(rounding, ctxnull)
        }
        if (xd != null) {
            val v = nearNegativeInteger(xd, rounding, ctxnull)
            if (v != null) {
                return v
            }
        }
    }
    return d48_forceInexact(finalizeD48_ctxnull(r, rounding, ctxnull), ctxnull)
}

// exp10m1's integer exit (LP-4): 10^k - 1 exact for |k| <= 34 (99...9 at exponent
// 0, -0.99...9 at exponent k); 10^k nudged down for k >= 35; -1 nudged up for
// k <= -35. Never through D48: for |k| >= 48 the D48 10^k - 1 is rounded.
private fun exp10M1Integer(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val neg = d128_signFlag(x)
    val k: Long = if (d128_sciExp(x) >= 10) (if (neg) -1_000_000_000L else 1_000_000_000L)
                  else d48_toLongOrMin(d48_fromD128(x, neg))
    if (k > 6145) {
        return finalizeOverflow_ctxnull(false, rounding, ctxnull)
    }
    if (k > 34) {
        return d48_nudge_320(false, k.toInt(), U320(1L), false, rounding, ctxnull)
    }
    if (k < -34) {
        return minusOnePlusTiny(rounding, ctxnull)
    }
    val p = U128(pow10_128_dw0(kotlin.math.abs(k).toInt()), pow10_128_dw1(kotlin.math.abs(k).toInt()))
    val nines = sub_128_128x128(p.dw0, p.dw1, 1L, 0L)
    return if (k > 0) Decimal128(false, 0, nines) else Decimal128(true, k.toInt(), nines)
}

// RN (Section 3): exp10m1 at x = k + delta, k = round(x) in [-34, -1], sciExp(delta) + k <
// RN_SCI_EXP: 10^x - 1 = (10^k - 1) + 10^k*(10^delta - 1), whose second term is below
// D48's resolution; the result is 10^k - 1 nudged by delta's sign. nil otherwise.
private fun nearNegativeInteger(xd: D48, rounding: Int, ctxnull: Context?): Decimal128? {
    if (!d48_signFlag(xd)) {
        return null
    }
    val kd = d48_roundToIntegralTiesToAway(xd)
    val k = d48_toLongOrMin(kd)
    if ((k < -34) || (k > -1)) {
        return null
    }
    val delta = d48_subtract(xd, kd)                      // exact: x has at most 34 digits
    if (d48_isZero(delta) || (d48_sciExp(delta) + k >= RN_SCI_EXP)) {
        return null
    }
    val p = mulPow10_320(1L, 0L, 0L, 0L, 0L, (-k).toInt())
    val nines = sub_320_320x320(p.dw0, p.dw1, p.dw2, p.dw3, p.dw4, 1L, 0L, 0L, 0L, 0L)
    return d48_nudge_320(true, k.toInt(), nines, !d48_signFlag(delta), rounding, ctxnull)
}

// MARK: - Shared rules

// -1 + tiny (Inexact): e^x or 10^x below every rounding step of -1.
private fun minusOnePlusTiny(rounding: Int, ctxnull: Context?): Decimal128 {
    return d48_nudge_320(true, 0, U320(1L), true, rounding, ctxnull)
}

// The decimal128 x nudged toward +inf (`up`) or -inf: the tiny rules.
private fun nudgeD128(x: Decimal128, up: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    val c = d128_u128(x)
    return d48_nudge_320(d128_signFlag(x), d128_qExp(x), U320(c.dw0, c.dw1, 0L, 0L, 0L), up, rounding, ctxnull)
}

// R2 (Section 3), lnp1 / expm1 series path, TINY_SCI_EXP <= sciExp(x) < R2_SCI_EXP, x of
// at most 8 significant digits: v2 = x -/+ x^2/2 (lnp1 -, expm1 +), exact, nudged
// toward x's sign (the x^3 term has x's sign in both). Only such x can put v2 on
// a decimal128 point or midpoint. nil when the gate fails.
private fun secondOrder(x: Decimal128, isExpm1: Boolean, rounding: Int, ctxnull: Context?): Decimal128? {
    if (d128_sciExp(x) >= R2_SCI_EXP) {
        return null
    }
    val cw = d128_u128(x)
    var c0 = cw.dw0
    var c1 = cw.dw1
    var q = d128_qExp(x)
    while (true) {
        val qr = divRem_q128r64_128x64(c0, c1, 10L)
        if (qr.remDw0 != 0L) {
            break
        }
        c0 = qr.quotDw0
        c1 = qr.quotDw1
        q += 1
    }
    if ((c1 != 0L) || (c0 < 0L) || (c0 >= 100_000_000L)) {
        return null
    }
    // x = c·10^q, x²/2 = 5c²·10^(2q−1): v2 = ±(c·10^(1−q) ± 5c²)·10^(2q−1), with
    // 1 − q = digitLen(c) − sciExp(x) <= 8 + 35, so the lead stays below 10^51.
    val lead = mulPow10_320(c0, 0L, 0L, 0L, 0L, 1 - q)
    val half = 5L * c0 * c0                               // 5c² < 5·10^16
    val neg = d128_signFlag(x)
    val mag = if (isExpm1 != neg) {
        add_320_320x320(lead.dw0, lead.dw1, lead.dw2, lead.dw3, lead.dw4, half, 0L, 0L, 0L, 0L)
    } else {
        sub_320_320x320(lead.dw0, lead.dw1, lead.dw2, lead.dw3, lead.dw4, half, 0L, 0L, 0L, 0L)
    }
    return d48_nudge_320(neg, 2 * q - 1, mag, !neg, rounding, ctxnull)
}
