// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 compound(x, n) = (1+x)^n for x >= -1 and integer n.
// Form t = 1+x, reject x < -1, then raise t to the n -- never from a t rounded to 34
// digits, whose error the power multiplies by |n| (CompoundD48OnePlusXWorkOrder.md).
// Three cases by the digit span of 1 + x:
//   - at most 34 digits: t is an exact D128, so the D128 add and pown are already
//     correctly rounded (the fast path, and the common case for rates);
//   - 35..48 digits: t is exact in D48;
//   - more than 48: t is 1 + x rounded to odd at 48 digits, which keeps the side
//     of the dropped part for the final rounding in the directed modes.
// Past the fast path, t^n runs on pown's D48 bodies (n = 2 and n = -1 included,
// CX-3) and is rounded once; n = 1 is the single D128 add. x = -1 (t = 0) and the
// special classes are handled directly; a zero result carries the preferred
// exponent |n| * min(0, Q(x)), clamped to the exponent range.

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import kotlin.math.abs

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_add_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isFIN
import com.decimal128.kotlin.internal.core.d128_isINF
import com.decimal128.kotlin.internal.core.d128_isNAN
import com.decimal128.kotlin.internal.core.d128_isQNAN
import com.decimal128.kotlin.internal.core.d128_isZER
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.D48
import com.decimal128.kotlin.internal.core.D48_DIGITS
import com.decimal128.kotlin.internal.core.d48_add
import com.decimal128.kotlin.internal.core.d48_fromInt32
import com.decimal128.kotlin.internal.core.d48_fromSignQExp_64x64x64
import com.decimal128.kotlin.internal.core.d48_isZero
import com.decimal128.kotlin.internal.core.d48_qExp
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.d48_subtract
import com.decimal128.kotlin.internal.core.d48_u320
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.digitLen_320
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul_1
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.InvalidCause
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D48_COMPOUND_ONE: D48 = d48_fromInt32(1)

private val D128_COMPOUND_ONE: Decimal128 = d128_fromInt64(1L)

// IEEE 754-2019 §9.2 compound(x, n) = (1+x)^n for x >= -1 and integer n. Ported
// from the Swift reference (D128Compound.swift): form t = 1+x, reject x < -1, then
// raise t to the n -- never from a t rounded to 34 digits, whose error the power
// multiplies by |n| (CompoundD48OnePlusXWorkOrder.md). Three cases by the digit
// span of 1 + x:
//   - at most 34 digits: t is an exact D128, so the D128 add and pown are already
//     correctly rounded (the fast path, and the common case for rates);
//   - 35..48 digits: t is exact in D48;
//   - more than 48: t is 1 + x rounded to odd at 48 digits, which keeps the side
//     of the dropped part for the final rounding in the directed modes.
// Past the fast path, t^n runs on pown's D48 bodies (n = 2 and n = -1 included,
// CX-3) and is rounded once; n = 1 is the single D128 add. x = -1 (t = 0) and the
// special classes are handled directly; a zero result carries floor(|n|*min(0, Q(x))).

internal fun d128_compound_tte(x: Decimal128, n: Int): Decimal128 {
    return d128_compound_rnd_ctxnull(x, n, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_compound_rnd(x: Decimal128, n: Int, rnd: Int): Decimal128 {
    return d128_compound_rnd_ctxnull(x, n, rnd, null)
}
internal fun d128_compound_ctx(x: Decimal128, n: Int, ctx: Context): Decimal128 {
    return d128_compound_rnd_ctxnull(x, n, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 compound(x, n) = (1 + x)^n for x >= -1 and integer
// n. Correctly rounded, except within the documented 1-ulp gap
// (CrossPlatformArchitecture.md, "Transcendental accuracy").
internal fun d128_compound_rnd_ctxnull(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_compound_rnd_ctxnull(x, n, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFIN(x)) {
        if (d128_isZER(x)) {
            return d128_fromInt64(1L) // (1 +- 0)^n = 1
        }
        return compoundFNZ(x, n, rounding, ctxnull)
    }
    if (d128_isNAN(x)) {
        // compound(x, 0) is 1 for a quiet NaN (IEEE 754-2019 §9.2).
        if (n == 0 && d128_isQNAN(x)) {
            return d128_fromInt64(1L)
        }
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isINF(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.COMPOUND_X_LT_NEG_ONE) // -inf < -1
    }
    if (n > 0) {  // (1 + inf)^(n>0) = +inf
        return D128_POS_INFINITY
    }
    if (n == 0) {  // compound(+inf, 0) = 1
        return d128_fromInt64(1L)
    }
    return D128_ZERO           // n < 0 -> +0
}

private fun compoundFNZ(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val span = compoundOnePlusXSpan(x)
    if (span <= 34) {
        // 1 + x is an exact D128: the add below never rounds.
        val t = d128_add_rnd_ctxnull(D128_COMPOUND_ONE, x, rounding, ctxnull)
        if (d128_signFlag(t) && !d128_isZER(t)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.COMPOUND_X_LT_NEG_ONE) // x < -1
        }
        if (n == 0) {
            return d128_fromInt64(1L)
        }
        if (d128_isZER(t)) {
            return compoundMinusOne(x, n, ctxnull)
        }
        return compoundZeroResult(x, n, d128_pown_rnd_ctxnull(t, n, rounding, ctxnull))
    }
    // t = 1 + x in D48. Rounding to 48 digits never changes the sign or makes a
    // non-zero sum zero, so the sign and zero tests below are exact.
    var t = d48_add(D48_COMPOUND_ONE, d48_fromD128(x, d128_signFlag(x)))
    if (d48_signFlag(t) && !d48_isZero(t)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.COMPOUND_X_LT_NEG_ONE) // x < -1
    }
    if (n == 0) {
        return d128_fromInt64(1L)
    }
    if (d48_isZero(t)) {
        return compoundMinusOne(x, n, ctxnull)
    }
    if (n == 1) {
        return d128_add_rnd_ctxnull(D128_COMPOUND_ONE, x, rounding, ctxnull) // one rounding already
    }
    if (span > D48_DIGITS) {
        t = compoundRoundToOdd(x, t)
    }
    return compoundZeroResult(x, n, compoundPowerD48(t, span <= D48_DIGITS, n, rounding, ctxnull))
}

// x = -1 exactly (n != 0): +inf with divideByZero for n < 0, else +0 with the
// preferred exponent floor(n*min(0, Q(x))).
private fun compoundMinusOne(x: Decimal128, n: Int, ctxnull: Context?): Decimal128 {
    if (n < 0) {
        return ctxSignalDivByZero_ctxnull(ctxnull, false) // +inf
    }
    val nCapped = minOf(n, 10000)
    return d128_zero(false, nCapped * minOf(0, d128_qExp(x)))
}

// A zero power takes the preferred exponent floor(|n|*min(0, Q(x))).
private fun compoundZeroResult(x: Decimal128, n: Int, result: Decimal128): Decimal128 {
    if (d128_isZER(result)) {
        // |n| capped so the product stays in range; Q(x) <= -1 already gives <= -10^4.
        val absN = minOf(abs(n.toLong()), 10_000L)
        val qPreferred = maxOf(minOf(absN * minOf(0, d128_qExp(x)).toLong(), 6111L), -6176L).toInt()
        return d128_zero(false, qPreferred)
    }
    return result
}

// t^n (n not in {0, 1}) for t = 1 + x > 0 held in D48, rounded once into
// decimal128. `tExact`: t is 1 + x exactly (else it is rounded to odd and the
// result inexact).
private fun compoundPowerD48(t: D48, tExact: Boolean, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    // The exact rules need t exact and its stripped coefficient in a U128.
    var s = t
    var rulesApply = false
    if (tExact) {
        s = compoundStripToU128(t)
        rulesApply = (s.coeffDw2 == 0L)
    }
    if (n > 0) {
        val exact = rulesApply && pown_positiveExactCoeff(U128(s.coeffDw0, s.coeffDw1), n.toLong())
        return pown_d48Positive(t, n.toLong(), exact, rounding, ctxnull)
    }
    val absPow = -(n.toLong())   // Int.MIN_VALUE safe
    if (rulesApply) {
        // The preferred exponent is -absPow*Q(t), from t before stripping.
        val exact = pown_negativeExactCoeff(false, U128(s.coeffDw0, s.coeffDw1), d48_qExp(s), d48_qExp(t), absPow, rounding, ctxnull)
        if (exact != null) {
            return exact
        }
    }
    return pown_d48Negative(t, absPow, rounding, ctxnull)
}

// The digit span of 1 + x: from 10^max(sciExp(x), 0) down to 10^min(qExp(x), 0).
// A span of at most k means 1 + x is exact in k digits. Over 48 it is not exact:
// that needs |x| < 10^-14 or x >= 10^48, where nothing cancels. (Cancellation only
// shortens span-35 sums, x in (-1, -0.1] with qExp -34; they take the D48 path.)
private fun compoundOnePlusXSpan(x: Decimal128): Int {
    return maxOf(d128_sciExp(x), 0) - minOf(d128_qExp(x), 0) + 1
}

// 1 + x rounded to odd at 48 digits, from t = 1 + x rounded ties-to-even (span >
// 48). Round-to-odd truncates and, if anything was dropped, makes the last digit
// odd: of the two 48-digit neighbours of 1 + x exactly one is odd, and t is one of
// them. If t is even, step one unit toward 1 + x. The side comes from the residual
// r = (1 + x) - t, whose inner difference is exact in D48: span > 48 means
// x >= 10^48 (t - x is a few units of t's last digit) or |x| < 10^-14 (t - 1 has
// at most 34 digits); the outer one only needs its sign, which rounding keeps.
private fun compoundRoundToOdd(x: Decimal128, t48: D48): D48 {
    val one = D48_COMPOUND_ONE
    val x48 = d48_fromD128(x, d128_signFlag(x))
    val r = if (d128_sciExp(x) >= D48_DIGITS) {
        d48_subtract(one, d48_subtract(t48, x48))
    } else {
        d48_subtract(x48, d48_subtract(t48, one))
    }
    if (d48_isZero(r)) {
        return t48   // 1 + x was exact after all
    }
    // Put t on the 48-digit grid so a unit is its last digit.
    var c: U320 = d48_u320(t48)
    var q = d48_qExp(t48)
    val len = digitLen_320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4)
    if (len < D48_DIGITS) {
        c = mulPow10_320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4, D48_DIGITS - len)
        q -= D48_DIGITS - len
    }
    if ((c.dw0 and 1L) == 0L) {
        // t is even: 999...9 is odd, so a step up never reaches 49 digits.
        c = if (d48_signFlag(r)) {
            sub_320_320x320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4, 1L, 0L, 0L, 0L, 0L)
        } else {
            add_320_320x320(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4, 1L, 0L, 0L, 0L, 0L)
        }
    }
    return d48_fromSignQExp_64x64x64(false, q, c.dw0, c.dw1, c.dw2)
}

// t with trailing zeros stripped while its coefficient needs the third limb. A
// stripped coefficient >= 2^128 satisfies neither exact rule for t = 1 + x with a
// 34-digit x: c'^n < 10^34 fails outright, and c' = 5^b >= 2^128 (b = 56, m = 2)
// would need x to span at least 39 digits.
private fun compoundStripToU128(t: D48): D48 {
    var c = d48_u320(t)
    var q = d48_qExp(t)
    while (c.dw2 != 0L) {
        val qr = divPow10_q320res_320_recipmul_1(c.dw0, c.dw1, c.dw2, c.dw3, c.dw4)
        if (qr.residue != RESIDUE_EXACT) {
            break
        }
        c = qr.quot()
        q += 1
    }
    return d48_fromSignQExp_64x64x64(false, q, c.dw0, c.dw1, c.dw2)
}
