// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.CONVERT_NON_FINITE_TO_INTEGER
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.recip5_64_m
import com.decimal128.kotlin.internal.primitive.recip5_64_s
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION

// IEEE 754-2019 Section 5.3.1 roundToIntegral{*} and Section 5.4.1 convertToInteger{*}
// for Long and ULong, plus the range predicates fitsInt64 / fitsUInt64.
// roundToIntegral comes in all five directions, each as a quiet form (no flags), a
// _ctx form, and a SignalInexact form that raises inexact when the result differs from
// the operand; in the shared body, suppressInexact tells them apart. The Long
// out-of-range / non-finite sentinel is Long.MIN_VALUE (the Intel bid128_to_int64_*
// convention).

// ----- roundToIntegral (Quiet, non-Exact: no inexact signal) -----

// Returns the integral value with the same sign as `x`, rounded
// using `tiesToEven`. Equivalent to `roundToIntegral_rnd(.ROUND_TIES_TO_EVEN)`.
//
// IEEE 754-2019 Section 5.3.1 `roundToIntegralTiesToEven`.
internal fun d128_roundToIntegral(x: Decimal128): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TIES_TO_EVEN, null, true)
}

// Returns the integral value with the same sign as `x`, rounded
// in the given direction. No exception flags are raised.
//
// This is the "value" form of IEEE 754-2019 Section 5.3.1
// `roundToIntegralTiesToEven` etc.; the "exact" form (which signals
// `inexact`) is available on `Context`.
internal fun d128_roundToIntegral_rnd(x: Decimal128, rounding: Int): Decimal128 {
    return roundToIntegral128_ctxnull(x, rounding, null, true)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralTiesToEven`.
internal fun d128_roundToIntegralTiesToEven(x: Decimal128): Decimal128 {
    return d128_roundToIntegral_rnd(x, ROUND_TIES_TO_EVEN)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralTiesToAway`.
internal fun d128_roundToIntegralTiesToAway(x: Decimal128): Decimal128 {
    return d128_roundToIntegral_rnd(x, ROUND_TIES_TO_AWAY)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralTowardZero`.
internal fun d128_roundToIntegralTowardZero(x: Decimal128): Decimal128 {
    return d128_roundToIntegral_rnd(x, ROUND_TOWARD_ZERO)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralTowardPositive`.
internal fun d128_roundToIntegralTowardPositive(x: Decimal128): Decimal128 {
    return d128_roundToIntegral_rnd(x, ROUND_TOWARD_POSITIVE)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralTowardNegative`.
internal fun d128_roundToIntegralTowardNegative(x: Decimal128): Decimal128 {
    return d128_roundToIntegral_rnd(x, ROUND_TOWARD_NEGATIVE)
}

// ----- Context-aware (non-Exact) -----

internal fun d128_roundToIntegralTiesToEven_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TIES_TO_EVEN, ctx, true)
}

internal fun d128_roundToIntegralTiesToAway_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TIES_TO_AWAY, ctx, true)
}

internal fun d128_roundToIntegralTowardZero_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TOWARD_ZERO, ctx, true)
}

internal fun d128_roundToIntegralTowardPositive_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TOWARD_POSITIVE, ctx, true)
}

internal fun d128_roundToIntegralTowardNegative_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TOWARD_NEGATIVE, ctx, true)
}

// ----- SignalInexact (Exact) variants -----

// IEEE 754-2019 Section 5.3.1 `roundToIntegralExact` under `tiesToEven`,
// exposed here as `roundToIntegralTiesToEvenSignalInexact`.
internal fun d128_roundToIntegralTiesToEvenSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TIES_TO_EVEN, ctxnull, false)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralExact` under `tiesToAway`,
// exposed here as `roundToIntegralTiesToAwaySignalInexact`.
internal fun d128_roundToIntegralTiesToAwaySignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TIES_TO_AWAY, ctxnull, false)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralExact` under `towardZero`,
// exposed here as `roundToIntegralTowardZeroSignalInexact`.
internal fun d128_roundToIntegralTowardZeroSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TOWARD_ZERO, ctxnull, false)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralExact` under `towardPositive`,
// exposed here as `roundToIntegralTowardPositiveSignalInexact`.
internal fun d128_roundToIntegralTowardPositiveSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TOWARD_POSITIVE, ctxnull, false)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralExact` under `towardNegative`,
// exposed here as `roundToIntegralTowardNegativeSignalInexact`.
internal fun d128_roundToIntegralTowardNegativeSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    return roundToIntegral128_ctxnull(x, ROUND_TOWARD_NEGATIVE, ctxnull, false)
}

// IEEE 754-2019 Section 5.3.1 `roundToIntegralExact`, exposed here as
// `roundToIntegralSignalInexact`. Rounds to integral using the
// supplied context's ambient rounding direction and signals
// `inexact` when the result differs from `x`.
internal fun d128_roundToIntegralSignalInexact(x: Decimal128, ctx: Context): Decimal128 {
    return roundToIntegral128_ctxnull(x, ctx.round, ctx, false)
}

// ----- roundToIntegral core -----

// Round `x` to an integral value in the given direction.
//
// - Parameters:
//   - x: The operand. May be any `Decimal128` (finite, zero, infinity, NaN).
//   - rounding: The rounding direction to apply.
//   - ctx: If non-nil, flags are signaled into `ctx.flags`.
//     If nil, no flags are signaled (Quiet).
//   - suppressInexact: If `true`, the `inexact` flag is not raised even
//     when rounding discards non-zero fractional digits. Matches the
//     IEEE 754-2019 Section 5.3.1 distinction between `roundToIntegral{Rule}`
//     (no inexact signal) and the `Exact` variants (signals inexact).
// - Returns: The rounded integral value, preserving the sign of `x`.
//
// NaN propagation honors signaling NaNs: when `ctx` is provided, an sNaN
// operand raises `invalidOperation` and the quieted NaN is returned;
// under Quiet, the same quieting happens but no flag is set.
//
// Non-finite inputs and inputs that are already integral (`qExp >= 0`)
// are returned unchanged.
internal fun roundToIntegral128_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?, suppressInexact: Boolean): Decimal128 {
    return roundToIntegralDirect(x, rounding, ctxnull, suppressInexact)
        ?: roundToIntegralGeneral(x, rounding, ctxnull, suppressInexact)
}

// floor(2^128 / 10^k) for k in [20, 34]: one word. The padding (zero) is unused.
private val RTI_RECIP10_WIDE = longArrayOf(
    0x2f394219248446baL, 0x04b8ed0283a6d3dfL, 0x0078e480405d7b96L, 0x000c16d9a0095928L,
    0x0001357c299a88eaL, 0x00001ef2d0f5da7dL, 0x00000318481895d9L, 0x0000004f3a68dbc8L,
    0x00000007ec3daf94L, 0x00000000cad2f7f5L, 0x0000000014484bfeL, 0x0000000002073accL,
    0x000000000033ec47L, 0x000000000005313aL, 0x00000000000084ecL, 0L,
)

private const val RTI_SIGN: Long = 1L shl 49

// The direct path: a finite x with k = -qExp fraction digits is divided by 10^k once,
// and the quotient rounded by comparing the remainder with half of 10^k. No digit
// count and no general finalize: the result is at exponent 0 and below 10^33 + 1, so
// it never overflows or needs a second rounding. A one-word coefficient with k <= 19
// divides by the reciprocal multiply of the inline quantize (recip5_64); a two-word
// one with k <= 34 by one word of floor(2^128 / 10^k) (k >= 20) or by
// divRemPow10_recip128. Past those, the coefficient (below 2^64 or 10^34) is under
// half of 10^k, so the quotient is 0 and only the directed roundings can make it 1.
// An integral finite x is returned unchanged. Returns null for Round05Up, unnecessary
// and the specials, which the general body takes.
private fun roundToIntegralDirect(x: Decimal128, rounding: Int, ctxnull: Context?, suppressInexact: Boolean): Decimal128? {
    if (!d128_isFinite(x)) {
        return null
    }
    val qExp = d128_qExp(x)
    if (qExp >= 0) {
        return x
    }
    val k = -qExp
    val sign = d128_signFlag(x)
    val c0 = x.ubdLo64
    val c1 = d128_hi49(x)
    var q0 = 0L
    var q1 = 0L
    var above = false // the remainder above half of 10^k
    var half = false // the remainder exactly half of 10^k
    var nz = (c0 or c1) != 0L // the remainder is nonzero
    if (c1 == 0L && k <= 19) {
        val d = pow10_128_dw0(k)
        q0 = umulHi_64_64x64(c0 ushr k, recip5_64_m(k)) ushr recip5_64_s(k)
        val r = c0 - q0 * d
        above = unsignedLT(d ushr 1, r)
        half = r == (d ushr 1)
        nz = r != 0L
    } else if (c1 != 0L && k <= 34) {
        val d0 = pow10_128_dw0(k)
        val d1 = pow10_128_dw1(k)
        var r0: Long
        var r1: Long
        if (k >= 20) {
            // m = floor(2^128 / 10^k) is one word, the quotient below 2^128 / 10^20 <
            // 2^62, and the estimate floor(c * m / 2^128) is the quotient or one less
            // (c < 2^113, so c * (2^128 / 10^k - m) < 2^128): one correction.
            val m = RTI_RECIP10_WIDE[(k - 20) and 15]
            val h00 = umulHi_64_64x64(c0, m)
            val l10 = c1 * m
            val h10 = umulHi_64_64x64(c1, m)
            q0 = h10 + carry(l10 + h00, l10)
            val pl = q0 * d0
            val ph = umulHi_64_64x64(q0, d0) + q0 * d1
            r0 = c0 - pl
            r1 = c1 - ph - borrow(c0, pl)
            val ge = 1L xor borrow128(r0, r1, d0, d1) // 1 when the remainder reaches 10^k
            q0 += ge
            val s0 = d0 and -ge
            r1 = r1 - (d1 and -ge) - borrow(r0, s0)
            r0 = r0 - s0
        } else {
            val w = divRemPow10_recip128(c0, c1, k)
            q0 = w.q0
            q1 = w.q1
            r0 = w.r0
            r1 = w.r1
        }
        val h0 = (d0 ushr 1) or (d1 shl 63)
        val h1 = d1 ushr 1
        above = unsignedLT(h1, r1) || (r1 == h1 && unsignedLT(h0, r0))
        half = r1 == h1 && r0 == h0
        nz = (r0 or r1) != 0L
    }
    val up = when (rounding) {
        ROUND_TIES_TO_EVEN -> above || (half && (q0 and 1L) != 0L)
        ROUND_TIES_TO_AWAY -> above || half
        ROUND_TOWARD_ZERO -> false
        ROUND_TOWARD_POSITIVE -> nz && !sign
        ROUND_TOWARD_NEGATIVE -> nz && sign
        ROUND_AWAY_FROM_ZERO -> nz
        else -> return null
    }
    val t = q0 + (if (up) 1L else 0L)
    q1 += carry(t, q0)
    q0 = t
    if (nz && !suppressInexact && ctxnull != null) {
        ctxnull.flags.set(EXC754_INEXACT)
    }
    return Decimal128(q0, (if (sign) RTI_SIGN else 0L) or q1)
}

// The rest: Round05Up, unnecessary and the specials (the direct path takes every
// finite x in the other directions).
private fun roundToIntegralGeneral(x: Decimal128, rounding: Int, ctxnull: Context?, suppressInexact: Boolean): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt). Both
        // need the inexact flag even when the caller suppresses it: round-05up to
        // fix the last digit, unnecessary to fail on a fractional input.
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = roundToIntegral128_ctxnull(x, ROUND_TOWARD_ZERO, tz, false)
        if (rounding == ROUND_UNNECESSARY) {
            roundUnnecessary_requireExact(tz.flags)
        }
        val r = round05Up_fromTowardZero(t, tz.flags.isSet(EXC754_INEXACT))
        if (suppressInexact) {
            tz.flags.clear(EXC754_INEXACT)
        }
        round05Up_mergeFlags_ctxnull(tz.flags, ctxnull)
        return r
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    // Infinities and already-integral finites (qExp >= 0) unchanged.
    if (!d128_isFinite(x) || d128_qExp(x) >= 0) {
        return x
    }
    val xSign = d128_signFlag(x)
    if (d128_isZero(x)) {
        return d128_zero(xSign, 0)
    }

    // x is FNZ with qExp < 0.
    val xDigitLen = d128_digitLen(x)
    val fracDigitLen = -d128_qExp(x)

    // Case A: all digits fractional (|x| < 1) -> 0 or +/-1 per rounding.
    if (fracDigitLen >= xDigitLen) {
        val residue: Int
        if (fracDigitLen > xDigitLen) {
            residue = RESIDUE_LT_HALF
        } else {
            val xU128 = d128_u128(x)
            residue = residueFromDecadeWithDigitLen_128(xU128.dw0, xU128.dw1, xDigitLen)
            verify("") { residue != RESIDUE_EXACT }
        }
        val isOdd = false
        val roundUp = needsRoundUp(rounding, xSign, isOdd, residue)
        val z = if (roundUp) decimalFNZ_64x64(xSign, 0, 1, 0) else d128_zero(xSign, 0)
        if (!suppressInexact && ctxnull != null) {
            return ctxSignalInexact_ctxnull(ctxnull, z)
        }
        return z
    }

    // Case B: mixed integral/fractional. Scale down to qExp=0, finalize.
    val qr = div_128_pow10_q128res(d128_u128(x), fracDigitLen)
    val coeff = fromLoHi_128_64x64(qr.quotDw0, qr.quotDw1)
    val residue = qr.residue
    val ctxForFinalize = if (suppressInexact) null else ctxnull
    return finalize_128_ctxnull(xSign, 0, coeff, residue, rounding, ctxForFinalize)
}

// ----- convertToInteger64 -----

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTiesToEven`.
internal fun d128_toInt64TiesToEven_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TIES_TO_EVEN, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTiesToAway`.
internal fun d128_toInt64TiesToAway_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TIES_TO_AWAY, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTowardZero`.
internal fun d128_toInt64TowardZero_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TOWARD_ZERO, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTowardPositive`.
internal fun d128_toInt64TowardPositive_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TOWARD_POSITIVE, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTowardNegative`.
internal fun d128_toInt64TowardNegative_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TOWARD_NEGATIVE, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTiesToEven`.
internal fun d128_toInt64TiesToEvenSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TIES_TO_EVEN, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTiesToAway`.
internal fun d128_toInt64TiesToAwaySignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TIES_TO_AWAY, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTowardZero`.
internal fun d128_toInt64TowardZeroSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TOWARD_ZERO, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTowardPositive`.
internal fun d128_toInt64TowardPositiveSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TOWARD_POSITIVE, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTowardNegative`.
internal fun d128_toInt64TowardNegativeSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, ROUND_TOWARD_NEGATIVE, false, ctxnull)
}

// `convertToInteger` (signed) in any rounding direction, including the GDAS
// extensions that have no IEEE 754 named operation (round-up, round-05up).
internal fun d128_toInt64_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, rounding, true, ctxnull)
}

// `convertToIntegerExact` (signed) in any rounding direction.
internal fun d128_toInt64SignalInexact_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Long {
    return d128ConvertToInt64_ctxnull(x, rounding, false, ctxnull)
}

// Core implementation for all decimal-to-Long conversions.
//
// Implements the IEEE 754-2019 `convertToInteger` family for signed
// 64-bit integers. The invalid sentinel `Long.MIN_VALUE` matches Intel's
// `bid128_to_int64_*` convention.
//
// - Parameters:
//   - x: The operand.
//   - rounding: Round mode applied when `x` has a fractional part.
//   - suppressInexact: If `true`, the `inexact` flag is not raised even
//     when rounding discards non-zero fractional digits (used by the
//     non-`Exact` IEEE 754 variants). `invalidOperation` is always
//     raised regardless of this flag.
//   - ctx: If non-nil, flags are accumulated into `ctx.flags`. If nil,
//     no flags are signaled (Quiet).
// - Returns: The converted `Long`, or `Long.MIN_VALUE` if `x` is NaN,
//   infinite, or out of range.
internal fun d128ConvertToInt64_ctxnull(x: Decimal128, rounding: Int, suppressInexact: Boolean, ctxnull: Context?): Long {
    if (rounding >= ROUND_05_UP) {
        // Cold route: round to an integral value in round-05up or unnecessary
        // (unnecessary fails there on a fractional input), then convert that
        // value, which is exact. A value that rounds out of range is invalid
        // only, so the rounding step's inexact is dropped then.
        val c05 = Context(rounding)
        val t = roundToIntegral128_ctxnull(x, rounding, c05, false)
        val tz = Context(ROUND_TOWARD_ZERO)
        val r = d128ConvertToInt64_ctxnull(t, ROUND_TOWARD_ZERO, true, tz)
        if (tz.flags.isSet(EXC754_INVALID_OPERATION)) {
            round05Up_mergeFlags_ctxnull(tz.flags, ctxnull)
            return r
        }
        if (suppressInexact) {
            c05.flags.clear(EXC754_INEXACT)
        }
        round05Up_mergeFlags_ctxnull(c05.flags, ctxnull)
        return r
    }
    if (d128_isFinite(x)) {
        // signMask is 0 (positive) or -1 (negative): (u ^ signMask) - signMask
        // negates u iff sign was set.
        val signMask = d128_signMask(x).toLong()
        val sign = d128_signFlag(x)
        val qExp = d128_qExp(x)
        val dw0 = x.ubdLo64

        if (d128_isZero(x)) {
            return 0
        }

        if (qExp == 0) {
            // Pure integer; fits low 64 bits if u128 < 2^64.
            val coeff = d128_u128(x)
            if (cmp_int_128x128(coeff.dw0, coeff.dw1, 0, 1) < 0) {
                val w0 = coeff.dw0
                if (w0 >= 0) {
                    return (w0 xor signMask) - signMask
                }
                if (w0 == Long.MIN_VALUE && sign) {
                    return Long.MIN_VALUE
                }
            }
            // falls through to signalInvalid
        } else if (qExp > 0) {
            // Integer with trailing zeros: coefficient * 10^qExp.
            val digitLen = d128_digitLen(x)
            if (digitLen + qExp <= 19) {
                val scaled = dw0 * pow10_128_dw0(qExp)
                if (scaled >= 0) {
                    return (scaled xor signMask) - signMask
                }
            }
            // falls through to signalInvalid
        } else {
            // qExp < 0: at least one fractional digit.
            val xDigitLen = d128_digitLen(x)
            val fracDigitLen = -qExp

            if (fracDigitLen >= xDigitLen) {
                val residue: Int
                if (fracDigitLen > xDigitLen) {
                    residue = RESIDUE_LT_HALF
                } else {
                    val xU128 = d128_u128(x)
                    residue = residueFromDecadeWithDigitLen_128(xU128.dw0, xU128.dw1, xDigitLen)
                    verify("") { residue != RESIDUE_EXACT }
                }
                val isOdd = false
                val roundUp = needsRoundUp(rounding, sign, isOdd, residue)
                val ret: Long
                if (!roundUp) {
                    ret = 0
                } else {
                    ret = (signMask shl 1) or 1 // +1 if positive, -1 if negative
                }
                if (!suppressInexact && ctxnull != null) {
                    ctxSignalInexact_ctxnull(ctxnull, x)
                }
                return ret
            }

            val intDigitLen = xDigitLen - fracDigitLen
            if (intDigitLen <= 19) {
                val qr = div_128_pow10_q128res(d128_u128(x), fracDigitLen)
                val residue = qr.residue
                verify("") { qr.quotDw1 == 0L }
                val r0Initial = qr.quotDw0
                val isOdd = (r0Initial and 1L) != 0L
                val roundUp = needsRoundUp(rounding, sign, isOdd, residue)
                val r0 = if (roundUp) r0Initial + 1 else r0Initial

                if (r0 >= 0 || (r0 == Long.MIN_VALUE && sign)) {
                    val ret = (r0 xor signMask) - signMask
                    if (!suppressInexact && residue != RESIDUE_EXACT && ctxnull != null) {
                        ctxSignalInexact_ctxnull(ctxnull, x)
                    }
                    return ret
                }
            }
            // falls through to signalInvalid
        }
    }

    // signalInvalid: NaN, Infinity, or out-of-range finite.
    ctxSignalInvalidOperation_ctxnull(ctxnull, CONVERT_NON_FINITE_TO_INTEGER)
    return Long.MIN_VALUE
}

// ----- Range predicates -----

// `d128_fitsInt64` / `d128_fitsUInt64` report whether `x` is finite and lies
// within the target integer type's range, so a `convertToInt64` / UInt64
// conversion cannot overflow. The comparison is on the *real* value against the
// closed interval [MIN, MAX]. Because MIN and MAX are integers, `MIN <= x <= MAX`
// implies both `floor(x)` and `ceil(x)` are in range, so the converted result
// stays in range under *every* rounding direction -- no rounding parameter is
// needed. A value strictly between MAX and MAX+1 therefore reports `false` even
// though truncation alone would fit: the conservative, rounding-independent
// guarantee. NaN / infinity report `false`; `d128_fitsUInt64` also rejects
// negatives.

/** `true` iff `x` is finite and `Long.MIN_VALUE <= x <= Long.MAX_VALUE`. */
internal fun d128_fitsInt64(x: Decimal128): Boolean {
    if (!d128_isFinite(x)) {
        return false
    }
    val lo = d128_fromInt64(Long.MIN_VALUE)
    val hi = d128_fromInt64(Long.MAX_VALUE)
    return (d128_isLessEqual(lo, x) && d128_isLessEqual(x, hi))
}

/**
 * `true` iff `x` is finite, non-negative in value, and `x <= UInt64.max`.
 * Non-negativity is `isZero || !isNegative` (cheap bit tests -- no compare
 * against a constructed zero), so negative zero (`-0`) fits (it converts to
 * `0`); only a negative *nonzero* value is rejected.
 */
internal fun d128_fitsUInt64(x: Decimal128): Boolean {
    if (!d128_isFinite(x)) {
        return false
    }
    val nonNegative = (d128_isZero(x) || !d128_isSignMinus(x))
    // UInt64.max = all bits set; d128_fromUInt64 treats its Long arg as unsigned.
    val hi = d128_fromUInt64(-1L)
    return (nonNegative && d128_isLessEqual(x, hi))
}

/**
 * IEEE 754-2019 Section 5.4.1 `convertToInteger` for unsigned 64-bit integers.
 *
 * Rounds `x` to an integral value in `rounding`'s direction, then requires the
 * result to lie in `[0, ULong.MAX_VALUE]`. Rounding first makes the range test
 * exact and *direction-dependent*: e.g. a value in `(-1, 0]` rounds to `0`
 * (valid) while `-0.7` toward-negative rounds to `-1` (invalid), and
 * `2^64 - 0.5` fits toward-zero but overflows toward-positive.
 *
 * - Parameters:
 *   - x: The operand.
 *   - rounding: Round mode applied when `x` has a fractional part.
 *   - suppressInexact: If `true`, `inexact` is not raised even when rounding
 *     discards a non-zero fraction (the non-`Exact` IEEE 754 variants).
 *     `invalidOperation` is always raised on the out-of-range/non-finite path,
 *     and -- matching IEEE's mutual exclusion -- `inexact` is never raised there.
 *   - ctxnull: If non-nil, flags accumulate into `ctxnull.flags`; if nil, no
 *     flags are signaled (Quiet).
 * - Returns: The converted `ULong`, or `0` if `x` is NaN, infinite, or out of
 *   range.
 */
internal fun d128ConvertToUInt64_ctxnull(x: Decimal128, rounding: Int, suppressInexact: Boolean, ctxnull: Context?): Long {
    // Rounds QUIETLY. NaN/infinity survive rounding as non-finite and are rejected
    // by fitsUInt64, so the out-of-range branch is the single INVALID signal (an
    // sNaN is quieted here without a separate signal -- the invalid it deserves is
    // raised below). The result Long carries the UNSIGNED bit pattern; on the
    // invalid path it is 0.
    // Round-05up and unnecessary need no route of their own here:
    // d128_roundToIntegral_rnd routes them, and every later step is exact.
    val t = d128_roundToIntegral_rnd(x, rounding)
    if (!d128_fitsUInt64(t)) {
        ctxSignalInvalidOperation_ctxnull(ctxnull, CONVERT_NON_FINITE_TO_INTEGER)
        return 0
    }
    // In range. For the `Exact` variants, signal `inexact` iff a fraction was
    // discarded -- i.e. the integral result differs in value from the operand.
    // `isEqual` compares values (not cohorts), so `5.00 -> 5` is exact.
    if (!suppressInexact && ctxnull != null && !d128_isEqual(t, x)) {
        ctxSignalInexact_ctxnull(ctxnull, x)
    }
    // t is an integral value in [0, UInt64.max]; its magnitude is coeff * 10^qExp
    // with qExp >= 0, and it is < 2^64, so the product stays in the low dword.
    // The Long multiply wraps but is exact here because the true product < 2^64.
    val cu = d128_u128(t)
    val qExp = d128_qExp(t)
    // A zero coefficient is zero at any exponent, and a zero can carry a large
    // qExp (e.g. 0E+100) that fitsUInt64 still accepts -- short-circuit before
    // scaling, since pow10_128_dw0 is only defined over the coefficient's digit
    // range. A NONZERO value that fitsUInt64 has qExp <= 19, always in range.
    if (cu.dw0 == 0L && cu.dw1 == 0L) {
        return 0L
    }
    val mag = if (qExp == 0) cu.dw0 else (cu.dw0 * pow10_128_dw0(qExp))
    return mag
}

// ----- convertToInteger — UInt64 (Quiet + Ctx-optional) -----
//
// The unsigned counterpart of the signed convertToInteger family, mirroring it
// one-to-one: a directed form per rounding direction plus a `SignalInexact`
// (IEEE 754-2019 §5.4.1 "Exact") twin for each. Naming follows the Intel libbid
// op surface:
//   bid128_to_uint64_rnint   -> toUInt64TiesToEven
//   bid128_to_uint64_rninta  -> toUInt64TiesToAway
//   bid128_to_uint64_int     -> toUInt64TowardZero
//   bid128_to_uint64_ceil    -> toUInt64TowardPositive
//   bid128_to_uint64_floor   -> toUInt64TowardNegative
//   bid128_to_uint64_xrnint  -> toUInt64TiesToEvenSignalInexact
//   ... and similarly for the other four "x"-prefixed (exact) variants.
//
// On invalid range (NaN, infinity, a negative value whose rounded magnitude is
// >= 1, or a magnitude >= 2^64) the result is `0` and `invalidOperation` is
// raised (matching Intel's bid128_to_uint64_* sentinel convention).
//
// The result Long carries the UNSIGNED bit pattern (like d128_fromUInt64 treats
// its Long arg as unsigned): values > Long.MAX_VALUE come back as negative Longs
// (e.g. UInt64.max -> -1L, 2^63 -> Long.MIN_VALUE bits).

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTiesToEven` (unsigned).
internal fun d128_toUInt64TiesToEven_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TIES_TO_EVEN, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTiesToAway` (unsigned).
internal fun d128_toUInt64TiesToAway_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TIES_TO_AWAY, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTowardZero` (unsigned).
//
// Truncate `x` toward zero to a `ULong`; `0` + `invalidOperation` when NaN,
// infinite, negative (magnitude >= 1), or `>= 2^64`.
internal fun d128_toUInt64TowardZero_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TOWARD_ZERO, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTowardPositive` (unsigned).
internal fun d128_toUInt64TowardPositive_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TOWARD_POSITIVE, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerTowardNegative` (unsigned).
internal fun d128_toUInt64TowardNegative_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TOWARD_NEGATIVE, true, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTiesToEven` (unsigned).
internal fun d128_toUInt64TiesToEvenSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TIES_TO_EVEN, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTiesToAway` (unsigned).
internal fun d128_toUInt64TiesToAwaySignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TIES_TO_AWAY, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTowardZero` (unsigned).
internal fun d128_toUInt64TowardZeroSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TOWARD_ZERO, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTowardPositive` (unsigned).
internal fun d128_toUInt64TowardPositiveSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TOWARD_POSITIVE, false, ctxnull)
}

// IEEE 754-2019 Section 5.4.1 `convertToIntegerExactTowardNegative` (unsigned).
internal fun d128_toUInt64TowardNegativeSignalInexact_ctxnull(x: Decimal128, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, ROUND_TOWARD_NEGATIVE, false, ctxnull)
}

// `convertToInteger` (unsigned) in any rounding direction, including the GDAS
// extensions that have no IEEE 754 named operation (round-up, round-05up).
internal fun d128_toUInt64_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, rounding, true, ctxnull)
}

// `convertToIntegerExact` (unsigned) in any rounding direction.
internal fun d128_toUInt64SignalInexact_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Long {
    return d128ConvertToUInt64_ctxnull(x, rounding, false, ctxnull)
}
