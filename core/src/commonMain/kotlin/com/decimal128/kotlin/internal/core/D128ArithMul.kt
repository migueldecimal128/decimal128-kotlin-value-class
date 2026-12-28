// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.MUL_ZERO_BY_INFINITY
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.mul_128_64x64
import com.decimal128.kotlin.internal.primitive.mul_256_128x128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.recip10_128_m
import com.decimal128.kotlin.internal.primitive.recip10_128_s
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256

// IEEE 754 multiply and square. `d128_multiply_rnd_ctxnull` is the general body; the
// `_rnd` and `_ctx` forms are thin specializations of it (rounding/ctx folded in). The
// bare `_tte` multiply has its own compact entry and one-frame wide path
// (d128_multiply_slow_tte); `d128_square_tte` is the general body at ties to even. Fast/slow split (as in add): the fast entry carries the cheap 64x64
// compact-product guard inline and tail-calls the slow entry
// `d128_multiply_slow_rnd_ctxnull` for every other case. The slow entry does the full
// 128x128->256 product (with its own fits-in-112 early-out before finalize), plus the
// FNZ and non-finite cases. Square's fast entry carries an x^2-specialized guard and
// tail-calls the same slow entry.
//
// In Kotlin: the fast entry is small, so HotSpot inlines it into the caller.

// The ties-to-even multiply without a context. The compact product (both coefficients
// one word, the 64x64 product below 2^112, the exponent sum in [-4096, 4095]) is three
// tests folded into one, without a branch, with the sign XORed in place; everything else
// goes to d128_multiply_slow_tte. Go writes both into one frame; Kotlin keeps the compact
// product small enough for HotSpot to inline into the caller, as its other fast entries
// are (GoUbdKernelGapWorkOrder.md L1, C's measurement).
internal fun d128_multiply_tte(x: Decimal128, y: Decimal128): Decimal128 {
    val xh = x.ubdHi64
    val yh = y.ubdHi64
    val xl = x.ubdLo64
    val yl = y.ubdLo64
    val ph = umulHi_64_64x64(xl, yl)
    val prodQExp = (xh shr 50).toInt() + (yh shr 50).toInt()
    if ((((xh or yh) shl 15) or (ph ushr 48) or ((prodQExp + 4096).toLong() ushr 13)) == 0L) {
        // The sign is the XOR of the operands' sign bits (bit 49), taken in place.
        return Decimal128(xl * yl, (prodQExp.toLong() shl 50) or ((xh xor yh) and (1L shl 49)) or ph)
    }
    return d128_multiply_slow_tte(x, y)
}

// d128_multiply_slow_tte is the ties-to-even multiply without a context past the compact
// product (d128_multiply_tte), in one frame: the 128x128 product and its rounding. The
// general rounding (finalize_256_ctxnull: a digit count, a reciprocal division that
// classifies the discarded digits as a residue, then roundAndPack) serves every rounding
// mode and the context flags; ties to even without a context needs neither. Half of the
// divisor is added first, so the rounded quotient is the truncated one, and a tie is
// exactly a zero remainder, whose quotient is made even. Anything that is not a plain
// finite result in range (a special operand, an exponent that overflows or reaches the
// subnormal range) goes to d128_multiply_slow_rnd_ctxnull, which gives the same value
// there and handles those. GoUbdKernelGapWorkOrder.md L1.
internal fun d128_multiply_slow_tte(x: Decimal128, y: Decimal128): Decimal128 {
    if (!d128_bothFinite(x, y)) {
        return d128_multiply_slow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    }
    val signBit = (x.ubdHi64 xor y.ubdHi64) and (1L shl 49) // the product's sign, at bit 49
    val qExp = d128_qExp(x) + d128_qExp(y) // the product's exponent

    // The product, four words.
    val x0 = x.ubdLo64
    val x1 = d128_hi49(x)
    val y0 = y.ubdLo64
    val y1 = d128_hi49(y)
    var p0 = x0 * y0
    val g00 = umulHi_64_64x64(x0, y0)
    val f01 = x0 * y1
    val g01 = umulHi_64_64x64(x0, y1)
    val f10 = x1 * y0
    val g10 = umulHi_64_64x64(x1, y0)
    val f11 = x1 * y1
    val g11 = umulHi_64_64x64(x1, y1)
    var t = g00 + f01
    var k1 = carry(t, g00)
    var p1 = t + f10
    var k2 = carry(p1, t)
    t = g01 + g10
    val k1b = carry(t, g01)
    var p2 = t + k1
    k1 = k1b or carry(p2, t)
    t = p2 + f11
    val k2b = carry(t, p2)
    p2 = t + k2
    k2 = k2b or carry(p2, t)
    var p3 = g11 + k1 + k2

    // The digits of p, by the bit length and a borrow compare.
    val j = digitLen_u256(p0, p1, p2, p3) - 34
    if (j <= 0) {
        // Fewer than 35 digits: exact.
        if (qExp < -6176 || qExp > 6111) {
            return d128_multiply_slow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
        }
        return Decimal128(p0, (qExp.toLong() shl 50) or signBit or p1)
    }
    if (qExp + j < -6176) {
        // The subnormal range removes more digits than the precision does.
        return d128_multiply_slow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    }

    // Biased by half of d = 10^j.
    val d0 = pow10_128_dw0(j)
    val d1 = pow10_128_dw1(j)
    val h = (d0 ushr 1) or (d1 shl 63)
    t = p0 + h
    var c = carry(t, p0)
    p0 = t
    t = p1 + (d1 ushr 1)
    val cb = carry(t, p1)
    p1 = t + c
    c = cb or carry(p1, t)
    t = p2 + c
    c = carry(t, p2)
    p2 = t
    p3 += c

    // a = floor(p / 2^s), below 2^127.
    val s = recip10_128_s(j and 63)
    val w0 = if (s >= 64) p1 else p0
    val w1 = if (s >= 64) p2 else p1
    val w2 = if (s >= 64) p3 else p2
    val sh = s and 63
    val a0 = (w0 ushr sh) or shl64(w1, 64 - sh)
    val a1 = (w1 ushr sh) or shl64(w2, 64 - sh)

    // qe = floor(a * m / 2^128).
    val m0 = recip10_128_m((j shl 1) and 127)
    val m1 = recip10_128_m(((j shl 1) or 1) and 127)
    val h00 = umulHi_64_64x64(a0, m0)
    val l01 = a0 * m1
    val h01 = umulHi_64_64x64(a0, m1)
    val l10 = a1 * m0
    val h10 = umulHi_64_64x64(a1, m0)
    val l11 = a1 * m1
    val h11 = umulHi_64_64x64(a1, m1)
    val mid = h00 + l01
    val c1 = carry(mid, h00)
    val c2 = carry(mid + l10, mid)
    t = h01 + h10
    var q1c = carry(t, h01)
    var q0 = t + c1
    q1c = q1c or carry(q0, t)
    t = q0 + l11
    var q1d = carry(t, q0)
    q0 = t + c2
    q1d = q1d or carry(q0, t)
    var q1 = h11 + q1c + q1d

    // r = p - qe * d, exact in 128 bits; one correction when r >= d.
    val rl = q0 * d0
    val rh = umulHi_64_64x64(q0, d0) + q0 * d1 + q1 * d0
    val r0 = p0 - rl
    val r1 = p1 - rh - borrow(p0, rl)
    val ge = 1L xor borrow128(r0, r1, d0, d1) // 1 when r >= d
    t = q0 + ge
    q1 += carry(t, q0)
    q0 = t
    val s0 = d0 and -ge
    val s1 = d1 and -ge
    val n0 = r0 - s0
    val n1 = r1 - s1 - borrow(r0, s0)
    if ((n0 or n1) == 0L) {
        q0 = q0 and 1L.inv() // a tie: the even neighbour
    }

    var exp = qExp + j
    if (q0 == pow10_128_dw0(34) && q1 == pow10_128_dw1(34)) {
        // Rounded up to 10^34: one digit too many.
        q0 = pow10_128_dw0(33)
        q1 = pow10_128_dw1(33)
        exp = exp + 1
    }
    if (exp > 6111) {
        return d128_multiply_slow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    }
    return Decimal128(q0, (exp.toLong() shl 50) or signBit or q1)
}

internal fun d128_multiply_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_multiply_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_multiply_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_multiply_rnd_ctxnull(x, y, ctx.round, ctx)
}

// Fast entry: both coefficients fit in 64 bits, the exponent sum is in range,
// and the 64*64 product fits in 112 bits (a canonical coefficient): returns
// directly, no rounding, no flags. Every other case tail-calls the out-of-line
// d128_multiply_slow_rnd_ctxnull.
internal fun d128_multiply_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // ubdHi64 is [ qExp:14 | sign:1 | coeffHi:49 ]; a 15-bit left shift drops
    // sign+qExp, so the OR is zero iff both coeffHi49 fields are zero (both
    // coefficients fit in 64 bits) -- no per-operand mask needed.
    val allHiBits = (x.ubdHi64 or y.ubdHi64) shl 15
    val prodQExp = d128_qExp(x) + d128_qExp(y)
    if (allHiBits == 0L && prodQExp >= -6176 && prodQExp <= 6111) {
        val prodSignFlag = d128_signFlag(x) != d128_signFlag(y)
        val prod = mul_128_64x64(x.ubdLo64, y.ubdLo64)
        if (ushr_64_64(prod.dw1, 48) == 0L) {
            return Decimal128(prodSignFlag, prodQExp, prod)
        }
    }
    if (rounding == ROUND_TIES_TO_EVEN && ctxnull == null) {
        // A caller whose rounding direction is a variable: ties to even without a
        // context takes d128_multiply_tte's wide product. The test above takes every
        // product d128_multiply_tte's own test does, so it need not be repeated.
        return d128_multiply_slow_tte(x, y)
    }
    if (rounding >= ROUND_05_UP) {
        // Checked here, not in the slow entry, so that entry stays as it was.
        return d128_multiplyViaTowardZero_ctxnull(x, y, rounding, ctxnull)
    }
    return d128_multiply_slow_rnd_ctxnull(x, y, rounding, ctxnull)
}

// Slow entry: the wide 128*128->256 product (with its own fits-in-112
// early-out before finalize), plus the zero and non-finite cases. Kept out of
// line so the fast entry stays small; square's fast entry also tail-calls
// it.
internal fun d128_multiply_slow_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val xHi49 = d128_hi49(x)
    val yHi49 = d128_hi49(y)
    val prod = mul_256_128x128(x.ubdLo64, xHi49, y.ubdLo64, yHi49)
    val hi49Sum = xHi49 + yHi49
    val prodQExp = d128_qExp(x) + d128_qExp(y)
    val prodSignFlag = d128_signFlag(x) != d128_signFlag(y)
    if (ushr_64_64(hi49Sum, 48) == 0L && prodQExp >= -6176 && prodQExp <= 6111 &&
        ((prod.dw3 or prod.dw2) == 0L && ushr_64_64(prod.dw1, 48) == 0L)) {
        // Secondary fast return: coefficients too wide for the 64x64 guard, but the
        // full product still fits in 112 bits canonical -> skip finalize.
        return Decimal128(prodSignFlag, prodQExp, U128(prod.dw0, prod.dw1))
    }
    if (d128_bothFinite(x, y)) {
        // Reuse the product computed above (no recompute) and round.
        return finalize_256_ctxnull(prodSignFlag, prodQExp, prod, RESIDUE_EXACT, rounding, ctxnull)
    }
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    verify("") { d128_isInfinite(x) || d128_isInfinite(y) }
    if ((d128_isInfinite(x) && d128_isZero(y)) || (d128_isInfinite(y) && d128_isZero(x))) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, MUL_ZERO_BY_INFINITY)
    }
    return d128_infinity(prodSignFlag)
}

// Square: x*x. The fast entry carries an x²-specialized compact guard (single
// operand check, sign always non-negative) and tail-calls the shared multiply
// cold body for everything else.

internal fun d128_square_tte(x: Decimal128): Decimal128 {
    return d128_square_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_square_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_square_rnd_ctxnull(x, rnd, null)
}

internal fun d128_square_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_square_rnd_ctxnull(x, ctx.round, ctx)
}

// Square: x*x. The fast entry carries a square-specialized compact guard (one
// operand to check; the sign is always non-negative) and tail-calls the
// multiply slow entry for everything else.
internal fun d128_square_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // See d128_multiply_rnd_ctxnull: the 15-bit left shift drops sign+qExp, so
    // this is zero iff x's coeffHi49 is zero (x fits in 64 bits).
    val allHiBits = x.ubdHi64 shl 15
    val xQ = d128_qExp(x)
    val prodQExp = xQ + xQ
    if (allHiBits == 0L && prodQExp >= -6176 && prodQExp <= 6111) {
        val prod = mul_128_64x64(x.ubdLo64, x.ubdLo64)
        if (ushr_64_64(prod.dw1, 48) == 0L) {
            return Decimal128(false, prodQExp, prod) // a square is always non-negative
        }
    }
    if (rounding >= ROUND_05_UP) {
        // Checked here, not in the slow entry, so that entry stays as it was.
        return d128_multiplyViaTowardZero_ctxnull(x, x, rounding, ctxnull)
    }
    return d128_multiply_slow_rnd_ctxnull(x, x, rounding, ctxnull)
}

// The cold route for multiply under round-05up and unnecessary (RoundViaTowardZero.kt):
// toward zero with a local flag sink, then finish.
internal fun d128_multiplyViaTowardZero_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val tz = Context(ROUND_TOWARD_ZERO)
    val t = d128_multiply_slow_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
    return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
}
