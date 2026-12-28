// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.InvalidCause.SQUARE_ROOT_OF_NEG_FINITE_NON_ZERO
import com.decimal128.kotlin.internal.core.InvalidCause.SQUARE_ROOT_OF_NEG_INFINITY
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_stripTrailingZeros
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.finalize_256_ctxnull
import com.decimal128.kotlin.internal.core.isqrtFloor
import com.decimal128.kotlin.internal.core.p10lo
import com.decimal128.kotlin.internal.core.pow10w
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U256
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.primitive.verify

// rSqrt(x) = 1/sqrt(x), in whole numbers, as squareRoot is (U256Sqrt.kt); a port of
// decimal128-c 423c4ed's D128RSqrt.c. For x = c * 10^q with q even (an odd q gives 10c and
// q - 1), 1/sqrt(x) = sqrt(10^m / c) * 10^-((m + q)/2) for an even m chosen so that R =
// floor(10^m / c) has 75 or 76 digits. Its floor square root s has 38 or 39 digits, and the
// remainders of the division and of the root give where 1/sqrt(x) lies against s and s + 1/2
// exactly: correctly rounded in every rounding direction, the exact results included. An exact
// result takes the preferred exponent -floor(Q(x)/2) (IEEE 754-2019 9.2.2), or as near to it
// as 34 digits allow. 1/sqrt(x) is between 10^-3073 and 10^3089, so it neither overflows nor
// underflows. rSqrt(+-0) is +-inf with divideByZero; rSqrt(+inf) is +0.

internal fun d128_rSqrt_tte(x: Decimal128): Decimal128 {
    return d128_rSqrt_rnd_ctxnull(x, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_rSqrt_rnd(x: Decimal128, rnd: Int): Decimal128 {
    return d128_rSqrt_rnd_ctxnull(x, rnd, null)
}

internal fun d128_rSqrt_ctx(x: Decimal128, ctx: Context): Decimal128 {
    return d128_rSqrt_rnd_ctxnull(x, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 rSqrt(x) = 1/sqrt(x), correctly rounded.
internal fun d128_rSqrt_rnd_ctxnull(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_rSqrt_rnd_ctxnull(x, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFinite(x)) {
        if (d128_isZero(x)) {
            // rSqrt(+-0) = +-inf, a pole: divideByZero (IEEE 754-2019 9.2.1).
            return ctxSignalDivByZero_ctxnull(ctxnull, d128_signFlag(x))
        }
        if (d128_signFlag(x)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, SQUARE_ROOT_OF_NEG_FINITE_NON_ZERO)
        }
        return rSqrtFnz(x, rounding, ctxnull)
    }
    if (d128_isNaN(x)) {
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    verify("") { d128_isInfinite(x) }
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, SQUARE_ROOT_OF_NEG_INFINITY)
    }
    return D128_ZERO // rSqrt(+inf) = +0, no exception
}

// The number of words of w[0 ..< n] up to its top nonzero one (the C's wordCount).
private fun rSqrtWordCount(w: LongArray, nIn: Int): Int {
    var n = nIn
    while ((n > 1) && (w[n - 1] == 0L)) {
        n--
    }
    return n
}

// Whether w (n words) is a multiple of 10^k, k at most 19 (the C's multipleOfPow10).
private fun rSqrtMultipleOfPow10(w: LongArray, n: Int, k: Int): Boolean {
    val d = p10lo(k)
    var rem = 0L
    for (i in n - 1 downTo 0) {
        val q = udiv128Pow10(rem, w[i], k)
        rem = w[i] - q * d
    }
    return rem == 0L
}

// The borrow out of a - b - c (c 0 or 1), whose 64-bit difference is difference (the C's
// subBorrow64).
private fun rSqrtBorrowOut(a: Long, b: Long, difference: Long): Long {
    return ((a.inv() and b) or ((a xor b).inv() and difference)) ushr 63
}

private fun rSqrtFnz(x: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val cx = d128_u128(x)
    val q = d128_qExp(x)
    val c = longArrayOf(cx.dw0, cx.dw1)
    var qe = q
    if ((q and 1) != 0) { // 10c * 10^(q - 1), below 10^35 < 2^117
        val lo8 = c[0] shl 3
        val hi8 = (c[1] shl 3) or (c[0] ushr 61)
        val lo2 = c[0] shl 1
        val hi2 = (c[1] shl 1) or (c[0] ushr 63)
        val lo = lo8 + lo2
        c[0] = lo
        c[1] = hi8 + hi2 + (if (unsignedLT(lo, lo8)) 1L else 0L)
        qe = q - 1
    }
    val d = digitLen_u128(c[0], c[1])
    val m = 74 + d + ((74 + d) and 1) // even; 10^m / c is in (10^(m - d), 10^(m - d + 1)]
    // N = 10^m, m at most 110: below 2^366.
    val m1 = if (m > 77) 77 else m
    val m2 = m - m1
    val t1 = longArrayOf(pow10w(m1, 0), pow10w(m1, 1), pow10w(m1, 2), pow10w(m1, 3))
    val t2 = longArrayOf(pow10w(m2, 0), pow10w(m2, 1), pow10w(m2, 2), pow10w(m2, 3))
    val n = LongArray(8)
    wordsMultiply(n, 0, t1, 4, t2, 4)
    val nn = rSqrtWordCount(n, 8)
    val nc = rSqrtWordCount(c, 2)
    // R = floor(N / c), below 10^76 < 2^253, and whether anything is left over.
    val quotient = LongArray(WORD_STRING_MAX_WORDS)
    val fraction = divideWordStrings(quotient, n, nn, c, nc)
    val r = longArrayOf(quotient[0], quotient[1], quotient[2], quotient[3])
    val sU = isqrtFloor(U256(r[0], r[1], r[2], r[3])) // s^2 <= R < (s + 1)^2
    val s = longArrayOf(sU.dw0, sU.dw1, sU.dw2, sU.dw3)
    // rem = R - s^2, at most 2s
    val sq = LongArray(8)
    val rem = LongArray(4)
    wordsSquare(sq, s, 4)
    var b = 0L
    for (i in 0 until 4) {
        val v = r[i] - sq[i] - b
        b = rSqrtBorrowOut(r[i], sq[i], v)
        rem[i] = v
    }
    // N / c - s^2 = rem + f, with f = (N mod c) / c in [0, 1). Against (s + 1/2)^2 - s^2 = s + 1/4:
    // rem < s is below a half, rem > s above; at rem = s it is f against 1/4.
    var cmp = 0
    var i = 3
    while (i >= 0 && cmp == 0) {
        cmp = if (unsignedLT(rem[i], s[i])) -1 else (if (unsignedLT(s[i], rem[i])) 1 else 0)
        i--
    }
    val remZero = (rem[0] or rem[1] or rem[2] or rem[3]) == 0L
    val residue: Int
    if (remZero && !fraction) {
        residue = RESIDUE_EXACT
    } else if (cmp < 0) {
        residue = RESIDUE_LT_HALF
    } else if (cmp > 0) {
        residue = RESIDUE_GT_HALF
    } else {
        // N mod c = N - R c, below c < 2^117; 4 (N mod c) against c.
        val rc = LongArray(6)
        wordsMultiply(rc, 0, r, 4, c, 2)
        val left0 = n[0] - rc[0]
        val bl = rSqrtBorrowOut(n[0], rc[0], left0)
        val left1 = n[1] - rc[1] - bl
        val fourLo = left0 shl 2
        val fourHi = (left1 shl 2) or (left0 ushr 62)
        val fourBelow = unsignedLT(fourHi, c[1]) || (fourHi == c[1] && unsignedLT(fourLo, c[0]))
        val cBelow = unsignedLT(c[1], fourHi) || (c[1] == fourHi && unsignedLT(c[0], fourLo))
        residue = if (fourBelow) RESIDUE_LT_HALF else (if (cBelow) RESIDUE_GT_HALF else RESIDUE_HALF)
    }
    val resultQExp = -((qe + m) / 2) // qe and m even
    val result = finalize_256_ctxnull(false, resultQExp, sU, residue, rounding, ctxnull)
    if (residue == RESIDUE_EXACT) {
        // Exact if the digits the rounding dropped were zeros; then the preferred exponent
        // -floor(Q(x)/2), or as near as 34 digits allow.
        val sd = digitLen_u128(s[0], s[1]) // s <= 10^38 < 2^127
        if (sd > 34 && !rSqrtMultipleOfPow10(s, 2, sd - 34)) {
            return result
        }
        val maxToStrip = -(q shr 1) - d128_qExp(result)
        if (maxToStrip > 0) {
            return d128_stripTrailingZeros(result, maxToStrip)
        }
    }
    return result
}
