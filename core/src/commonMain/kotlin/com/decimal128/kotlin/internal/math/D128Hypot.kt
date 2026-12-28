// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.bitLen_u64
import com.decimal128.kotlin.internal.core.ctxNanOperand2_ctxnull
import com.decimal128.kotlin.internal.core.d128_isFiniteNonzero
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isQuietNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.digitLen_u128
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.p10lo
import com.decimal128.kotlin.internal.core.pow10w
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.unsignedLT
import kotlin.math.sqrt

// hypot(x, y) = sqrt(x^2 + y^2), ported from decimal128-c-libbid 7180e91 (src/bid128_hypot.c,
// d128bid_hypot) by way of decimal128-c 423c4ed's D128Hypot.c: both operands as whole numbers
// of a common power of ten, below 10^54, their squares summed exactly, and the whole-number
// square root of the sum with whether it is exact. That decides every result, rounded once:
// correctly rounded in every rounding direction. An exact result takes the preferred exponent
// min(Q(x), Q(y)) (IEEE 754-2019 9.2.2), or as near to it as 34 digits allow.
//
// In Kotlin: a three-word fraction (the C's FixedThreeWords) is a LongArray(3), and a 128-bit value (the
// C's u128) its two words. shl, ushr, and, or and xor bind more loosely than arithmetic, so
// every expression that mixes them is parenthesized.

internal fun d128_hypot_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_hypot_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_hypot_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_hypot_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_hypot_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_hypot_rnd_ctxnull(x, y, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 hypot(x, y) = sqrt(x^2 + y^2), correctly rounded.
internal fun d128_hypot_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_hypot_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isFiniteNonzero(x) && d128_isFiniteNonzero(y)) {
        return hypotFnzFnz(x, y, rounding, ctxnull)
    }
    return hypotSpecial(x, y, ctxnull)
}

// NaNs, infinities and zeros (IEEE 754-2019 9.2.1): hypot(+-inf, qNaN) and hypot(qNaN, +-inf)
// are +inf; a signaling NaN signals invalid; hypot(+-0, +-0) is +0. A zero gives the other
// operand's magnitude, exactly.
private fun hypotSpecial(x: Decimal128, y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_isNaN(x) || d128_isNaN(y)) {
        if ((d128_isInfinite(x) && d128_isQuietNaN(y)) || (d128_isQuietNaN(x) && d128_isInfinite(y))) {
            return D128_POS_INFINITY
        }
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    if (d128_isInfinite(x) || d128_isInfinite(y)) {
        return D128_POS_INFINITY
    }
    // A zero: the other operand's magnitude, with the smaller of the two exponents, or as near
    // to it as 34 digits allow.
    val qx = d128_qExp(x)
    val qy = d128_qExp(y)
    val low = if (qx < qy) qx else qy
    if (d128_isZero(x) && d128_isZero(y)) {
        return d128_zero(false, low)
    }
    val other = if (d128_isZero(x)) y else x
    val c = d128_u128(other)
    val q = d128_qExp(other)
    var pad = q - low
    val room = 34 - digitLen_u128(c.dw0, c.dw1)
    pad = if (pad > room) room else pad
    var paddedLo = c.dw0
    var paddedHi = c.dw1
    if (pad > 0) {
        val t = LongArray(4)
        timesPow10(t, paddedLo, paddedHi, pad)
        paddedLo = t[0]
        paddedHi = t[1]
    }
    return Decimal128(false, q - pad, U128(paddedLo, paddedHi))
}

// r = (cHi:cLo) * 10^k, below 2^256 (the C's timesPow10).
private fun timesPow10(r: LongArray, cLo: Long, cHi: Long, k: Int) {
    val t = longArrayOf(pow10w(k, 0), pow10w(k, 1), pow10w(k, 2), pow10w(k, 3))
    val cw = longArrayOf(cLo, cHi)
    val p = LongArray(6)
    wordsMultiply(p, 0, t, 4, cw, 2)
    for (i in 0 until 4) {
        r[i] = p[i]
    }
}

// The borrow out of a - b - c (c 0 or 1), whose 64-bit difference is difference (the C's
// subBorrow64).
private fun hypotBorrowOut(a: Long, b: Long, difference: Long): Long {
    return ((a.inv() and b) or ((a xor b).inv() and difference)) ushr 63
}

// The carry out of a + b + c (c 0 or 1), whose 64-bit sum is sum (the C's addCarry64).
private fun hypotCarryOut(a: Long, b: Long, sum: Long): Long {
    return ((a and b) or ((a or b) and sum.inv())) ushr 63
}

private const val TWO_TO_THE_MINUS_64: Double = 1.0 / 18446744073709551616.0
private const val TWO_TO_THE_64: Double = 18446744073709551616.0

// r = floor(sqrt(n)), of at most 188 bits, and whether it is exact (the C's rootExact).
private fun rootExact(r: LongArray, n: LongArray): Boolean {
    var top = 5
    while (n[top] == 0L) {
        top--
    }
    val sh = (384 - 64 * top - bitLen_u64(n[top])) and 1.inv() // n 2^sh / 2^384 is in [1/4, 1)
    val m = LongArray(6)
    for (i in 5 downTo 0) {
        val ws = sh shr 6
        val bs = sh and 63
        val hi = if (i >= ws) n[i - ws] else 0L
        val lo = if (i - 1 >= ws) n[i - ws - 1] else 0L
        m[i] = if (bs == 0) hi else ((hi shl bs) or (lo ushr (64 - bs)))
    }
    val a = longArrayOf(m[3], m[4], m[5])
    // q = 1 / (2 sqrt a), in (1/2, 1]: from 50 bits by two Newton steps
    val d = 0.5 / sqrt(a[2].toULong().toDouble() * TWO_TO_THE_MINUS_64)
    val q = longArrayOf(0L, 0L, if (d >= 0.99999999999999) -1L else (d * TWO_TO_THE_64).toULong().toLong())
    val quarter = longArrayOf(0L, 0L, 1L shl 62)
    val u = LongArray(3)
    val t = LongArray(3)
    for (i in 0 until 2) {
        fixedSquare(u, q)
        fixedMultiply(u, u, a) // near 1/4
        val low = unsignedLT(u[2], quarter[2])
        if (low) {
            fixedSubtract(t, quarter, u)
        } else {
            fixedSubtract(t, u, quarter)
        }
        fixedMultiply(t, t, q)
        fixedAdd(t, t, t)
        if (low) {
            fixedAdd(q, q, t)
        } else {
            fixedSubtract(q, q, t)
        }
    }
    val s = LongArray(3)
    fixedMultiply(s, a, q) // sqrt(a) / 2, low by a few last bits
    wordsShiftRight(r, 3, s, 3, sh / 2 - 1)
    val p = LongArray(6)
    val e = LongArray(6)
    while (true) { // r is right, or off by one
        wordsSquare(p, r, 3)
        var b = 0L
        var any = 0L
        for (i in 0 until 6) {
            val v = n[i] - p[i] - b
            b = hypotBorrowOut(n[i], p[i], v)
            e[i] = v
            any = any or v
        }
        if (b != 0L) {
            val r0 = r[0] - 1L
            b = hypotBorrowOut(r[0], 1L, r0)
            r[0] = r0
            val r1 = r[1] - b
            b = hypotBorrowOut(r[1], 0L, r1)
            r[1] = r1
            r[2] -= b
            continue
        }
        if (any == 0L) {
            return true
        }
        val two0 = r[0] shl 1
        val two1 = (r[1] shl 1) or (r[0] ushr 63)
        val two2 = (r[2] shl 1) or (r[1] ushr 63)
        if ((e[5] or e[4] or e[3]) == 0L) {
            val more = if (e[2] != two2) unsignedLT(two2, e[2])
            else if (e[1] != two1) unsignedLT(two1, e[1])
            else unsignedLT(two0, e[0])
            if (!more) {
                return false
            }
        }
        val r0 = r[0] + 1L
        var c = hypotCarryOut(r[0], 1L, r0)
        r[0] = r0
        val r1 = r[1] + c
        c = hypotCarryOut(r[1], 0L, r1)
        r[1] = r1
        r[2] += c
    }
}

// z * 10^e, and residue for what follows it, rounded (the C's hypotResult).
private fun hypotResult(zLo: Long, zHi: Long, e: Int, residue: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    return finalize_128_ctxnull(false, e, U128(zLo, zHi), residue, rounding, ctxnull)
}

private fun hypotFnzFnz(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val cx = d128_u128(x)
    val cy = d128_u128(y)
    var aLo = cx.dw0
    var aHi = cx.dw1
    var bLo = cy.dw0
    var bHi = cy.dw1
    var qa = d128_qExp(x)
    var qb = d128_qExp(y)
    // The power of ten just above each operand's first digit.
    var sa = qa + digitLen_u128(cx.dw0, cx.dw1)
    var sb = qb + digitLen_u128(cy.dw0, cy.dw1)
    if (sa < sb) {
        var w = aLo
        aLo = bLo
        bLo = w
        w = aHi
        aHi = bHi
        bHi = w
        var i = qa
        qa = qb
        qb = i
        i = sa
        sa = sb
        sb = i
    }
    if (sa - sb >= 20) { // a, and a relative 10^-38 at most
        val k = 34 - (sa - qa)
        val t = LongArray(4)
        timesPow10(t, aLo, aHi, k)
        return hypotResult(t[0], t[1], qa - k, RESIDUE_LT_HALF, rounding, ctxnull)
    }
    // Both as whole numbers of 10^e, below 10^54, with at least 36 digits in the larger.
    val low = if (qa < qb) qa else qb
    var e = low
    if (sa - e < 36) {
        e = sa - 36
    }
    val u = LongArray(4)
    val v = LongArray(4)
    val p = LongArray(6)
    val s = LongArray(6)
    val r = LongArray(3)
    timesPow10(u, aLo, aHi, qa - e)
    timesPow10(v, bLo, bHi, qb - e)
    wordsSquare(p, u, 3)
    wordsSquare(s, v, 3)
    var c = 0L
    for (i in 0 until 6) {
        val sum = p[i] + s[i] + c
        c = hypotCarryOut(p[i], s[i], sum)
        s[i] = sum
    }
    val exact = rootExact(r, s)
    var drop = sa - e - 36 // the root has sa - e or sa - e + 1 digits; keep 36 or 37
    if (exact && (drop == 0)) {
        // Back to the exponent 10^low, or as near as 34 digits allow
        var zLo = r[0]
        var zHi = r[1]
        val q10 = LongArray(2)
        while (e < low) {
            unsignedDividePow10(q10, zLo, zHi, 1)
            if (zLo - q10[0] * 10L != 0L) {
                break
            }
            zLo = q10[0]
            zHi = q10[1]
            e++
        }
        return hypotResult(zLo, zHi, e, RESIDUE_EXACT, rounding, ctxnull)
    }
    var sticky = if (exact) 0L else 1L
    while (drop > 0) {
        val step = if (drop < 18) drop else 18
        val t = p10lo(step)
        var rem = 0L
        for (i in 2 downTo 0) {
            val qi = udiv128Pow10(rem, r[i], step)
            rem = r[i] - qi * t
            r[i] = qi
        }
        sticky = sticky or rem
        e += step
        drop -= 18
    }
    return hypotResult(r[0], r[1], e, if (sticky != 0L) RESIDUE_LT_HALF else RESIDUE_EXACT, rounding, ctxnull)
}
