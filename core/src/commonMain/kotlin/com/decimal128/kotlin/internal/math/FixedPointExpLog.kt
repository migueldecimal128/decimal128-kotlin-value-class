// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT

// Fixed-point exp and ln, for pow (D128PowFixedPoint) and the elementary functions
// (FixedPointElementary). Words are least significant first. Products keep the high words
// and drop the rest, so each is low by less than one last bit. A port of decimal128-c's
// FixedPointExpLog.h, copied there from decimal128-c-libbid 7180e91 (src/bid_fixed.h and
// src/bid_explog.h); only expFixed differs from libbid: it returns the digits, the
// exponent and whether the fraction is above a half, which the caller rounds, instead of a
// BID value. divPow10_q128r64_128 and unitOverTen_fixed128 (the C's divPow10_q128r64_128 and
// unitOverTen_fixed128) are decimal128-c's.
//
// In Kotlin: a three-word fraction (the C's Fixed192) is a LongArray(3); the functions that
// make one write it into an array the caller passes (which may be one of the operands:
// each reads its operands before it writes), and never into a table. A 128-bit value
// (the C's u128) is its two words, high and low; a function that returns one writes it
// into a LongArray(2) {low, high}. shl, shr, ushr, and, or and xor bind more loosely
// than arithmetic, so every expression that mixes them is parenthesized.

/** fixedPowerOfTenLow / fixedPowerOfTenHigh are the words of 10^k, for k from 0 to 38 (the C's p10lo, p10hi). */
internal fun fixedPowerOfTenLow(k: Int): Long {
    return pow10_128_dw0(k)
}

internal fun fixedPowerOfTenHigh(k: Int): Long {
    return pow10_128_dw1(k)
}

/** The carry out of a 64-bit sum s = a + b (no carry in). */
private fun carryOf(s: Long, b: Long): Long {
    return if (unsignedLT(s, b)) 1L else 0L
}

/** The carry out of a + b + c (c 0 or 1), whose 64-bit sum is sum (the C's addCarry64). */
private fun carryOfSum(a: Long, b: Long, sum: Long): Long {
    return ((a and b) or ((a or b) and sum.inv())) ushr 63
}

/**
 * The borrow out of a - b - c (c 0 or 1), whose 64-bit difference is difference (the C's
 * subBorrow64).
 */
private fun borrowOfDifference(a: Long, b: Long, difference: Long): Long {
    return ((a.inv() and b) or ((a xor b).inv() and difference)) ushr 63
}

/**
 * The high word of the 128-bit x * y + p + q (which cannot overflow 128 bits); its low
 * word is x * y + p + q.
 */
internal fun multiplyAddHigh(x: Long, y: Long, p: Long, q: Long): Long {
    val lo = x * y
    var hi = umulHi_64_64x64(x, y)
    val s = lo + p
    hi += carryOf(s, p)
    val s2 = s + q
    hi += carryOf(s2, q)
    return hi
}

// MARK: - Three-word fractions (the C's Fixed192)

/** r = a + b; returns the carry out (the C's add_fixed192). */
internal fun add_fixed192(r: LongArray, a: LongArray, b: LongArray): Long {
    val a0 = a[0]
    val a1 = a[1]
    val a2 = a[2]
    val b0 = b[0]
    val b1 = b[1]
    val b2 = b[2]
    val r0 = a0 + b0
    var c = carryOfSum(a0, b0, r0)
    val r1 = a1 + b1 + c
    c = carryOfSum(a1, b1, r1)
    val r2 = a2 + b2 + c
    c = carryOfSum(a2, b2, r2)
    r[0] = r0
    r[1] = r1
    r[2] = r2
    return c
}

/** r = a - b, modulo 2^192 (the C's sub_fixed192). */
internal fun sub_fixed192(r: LongArray, a: LongArray, b: LongArray) {
    val a0 = a[0]
    val a1 = a[1]
    val a2 = a[2]
    val b0 = b[0]
    val b1 = b[1]
    val b2 = b[2]
    val r0 = a0 - b0
    var c = borrowOfDifference(a0, b0, r0)
    val r1 = a1 - b1 - c
    c = borrowOfDifference(a1, b1, r1)
    val r2 = a2 - b2 - c
    r[0] = r0
    r[1] = r1
    r[2] = r2
}

/** r = the high 192 bits of a * b (the C's mul_fixed192). */
internal fun mul_fixed192(r: LongArray, a: LongArray, b: LongArray) {
    val a0 = a[0]
    val a1 = a[1]
    val a2 = a[2]
    val b0 = b[0]
    val b1 = b[1]
    val b2 = b[2]
    val h = umulHi_64_64x64(a0, b0)
    val r1 = a0 * b1 + h
    val t = multiplyAddHigh(a0, b1, h, 0L)
    var r2 = a0 * b2 + t
    var r3 = multiplyAddHigh(a0, b2, t, 0L)
    var c = multiplyAddHigh(a1, b0, r1, 0L)
    val n2 = a1 * b1 + r2 + c
    c = multiplyAddHigh(a1, b1, r2, c)
    r2 = n2
    var n3 = a1 * b2 + r3 + c
    val r4 = multiplyAddHigh(a1, b2, r3, c)
    r3 = n3
    c = multiplyAddHigh(a2, b0, r2, 0L)
    n3 = a2 * b1 + r3 + c
    c = multiplyAddHigh(a2, b1, r3, c)
    r3 = n3
    val w1 = a2 * b2 + r4 + c
    val w2 = multiplyAddHigh(a2, b2, r4, c)
    r[0] = r3
    r[1] = w1
    r[2] = w2
}

/** r = the high 192 bits of a * a (the C's sqr_fixed192). */
internal fun sqr_fixed192(r: LongArray, a: LongArray) {
    val a0 = a[0]
    val a1 = a[1]
    val a2 = a[2]
    // The products of two different words, doubled, and the squares of the words.
    val c1 = a0 * a1
    var h = umulHi_64_64x64(a0, a1)
    val c2 = a0 * a2 + h
    h = multiplyAddHigh(a0, a2, h, 0L)
    val c3 = a1 * a2 + h
    val c4 = multiplyAddHigh(a1, a2, h, 0L)
    val s0Hi = umulHi_64_64x64(a0, a0)
    val s1Lo = a1 * a1
    val s1Hi = umulHi_64_64x64(a1, a1)
    val s2Lo = a2 * a2
    val s2Hi = umulHi_64_64x64(a2, a2)
    var x = c1 shl 1
    var low = x + s0Hi
    var c = carryOfSum(x, s0Hi, low)
    x = (c2 shl 1) or (c1 ushr 63)
    low = x + s1Lo + c
    c = carryOfSum(x, s1Lo, low)
    x = (c3 shl 1) or (c2 ushr 63)
    val r0 = x + s1Hi + c
    c = carryOfSum(x, s1Hi, r0)
    x = (c4 shl 1) or (c3 ushr 63)
    val r1 = x + s2Lo + c
    c = carryOfSum(x, s2Lo, r1)
    r[0] = r0
    r[1] = r1
    r[2] = s2Hi + (c4 ushr 63) + c
}

/** The high 128 bits of the 128-bit a * b, into out {low, high} (the C's mul_fixed128). */
private fun mul_fixed128(out: LongArray, aLo: Long, aHi: Long, bLo: Long, bHi: Long) {
    val xLo = aLo * bHi
    val xHi = umulHi_64_64x64(aLo, bHi)
    val yLo = aHi * bLo
    val yHi = umulHi_64_64x64(aHi, bLo)
    var mLo = umulHi_64_64x64(aLo, bLo)
    var mHi = 0L
    var s = mLo + xLo
    mHi += carryOf(s, xLo)
    mLo = s
    s = mLo + yLo
    mHi += carryOf(s, yLo)
    mLo = s
    var rLo = aHi * bHi
    var rHi = umulHi_64_64x64(aHi, bHi)
    s = rLo + xHi
    rHi += carryOf(s, xHi)
    rLo = s
    s = rLo + yHi
    rHi += carryOf(s, yHi)
    rLo = s
    s = rLo + mHi
    rHi += carryOf(s, mHi)
    rLo = s
    out[0] = rLo
    out[1] = rHi
}

// MARK: - Word strings

/** r[ro ..< ro + na + nb] = a * b (the C's mul_u64Array). */
internal fun mul_u64Array(r: LongArray, ro: Int, a: LongArray, na: Int, b: LongArray, nb: Int) {
    for (i in 0 until na + nb) {
        r[ro + i] = 0L
    }
    for (i in 0 until na) {
        var c = 0L
        val ai = a[i]
        for (j in 0 until nb) {
            val bj = b[j]
            val rij = r[ro + i + j]
            val hi = multiplyAddHigh(ai, bj, rij, c)
            r[ro + i + j] = ai * bj + rij + c
            c = hi
        }
        r[ro + i + nb] = c
    }
}

/**
 * r[0 ..< 2n] = a * a, as mul_u64Array(r, 0, a, n, a, n) gives it: the products of two different
 * words once, doubled, then the squares of the words (the C's sqr_u64Array).
 */
internal fun sqr_u64Array(r: LongArray, a: LongArray, n: Int) {
    for (i in 0 until 2 * n) {
        r[i] = 0L
    }
    for (i in 0 until n) {
        var c = 0L
        val ai = a[i]
        for (j in i + 1 until n) {
            val aj = a[j]
            val rij = r[i + j]
            val hi = multiplyAddHigh(ai, aj, rij, c)
            r[i + j] = ai * aj + rij + c
            c = hi
        }
        r[i + n] = c
    }
    var top = 0L
    for (i in 0 until 2 * n) {
        val w = r[i]
        r[i] = (w shl 1) or top
        top = w ushr 63
    }
    var c = 0L
    for (i in 0 until n) {
        val ai = a[i]
        val sLo = ai * ai
        val sHi = umulHi_64_64x64(ai, ai)
        var w = r[2 * i]
        var sum = w + sLo + c
        c = carryOfSum(w, sLo, sum)
        r[2 * i] = sum
        w = r[2 * i + 1]
        sum = w + sHi + c
        c = carryOfSum(w, sHi, sum)
        r[2 * i + 1] = sum
    }
}

/** r[0 ..< n] = a[0 ..< na] >> s (the C's shr_u64Array). */
internal fun shr_u64Array(r: LongArray, n: Int, a: LongArray, na: Int, s: Int) {
    val ws = s shr 6
    val bs = s and 63
    for (i in 0 until n) {
        val lo = if (i + ws < na) a[i + ws] else 0L
        val hi = if (i + ws + 1 < na) a[i + ws + 1] else 0L
        r[i] = if (bs == 0) lo else ((lo ushr bs) or (hi shl (64 - bs)))
    }
}

/** a[0 ..< n] = -a, modulo 2^(64 n) (the C's neg_u64Array). */
internal fun neg_u64Array(a: LongArray, n: Int) {
    var b = 0L
    for (i in 0 until n) {
        val ai = a[i]
        val v = 0L - ai - b
        b = borrowOfDifference(0L, ai, v)
        a[i] = v
    }
}

/**
 * c * 10^q for c < 10^34 and -80 <= q < 0, as p / 2^(the return value) (the C's
 * ofDecimal_u64Array); p has seven words.
 */
internal fun ofDecimal_u64Array(p: LongArray, cLo: Long, cHi: Long, q: Int): Int {
    val j = (15 - q) shr 4
    val m = fixedPowerOfTenLow(16 * j + q)
    val cw = LongArray(3)
    val h = umulHi_64_64x64(cLo, m)
    cw[0] = cLo * m
    cw[1] = cHi * m + h
    cw[2] = multiplyAddHigh(cHi, m, h, 0L)
    mul_u64Array(p, 0, cw, 3, FIXED_P10[j], 4)
    return FIXED_P10_SHIFT[j]
}

/**
 * |c * 10^q|, below 10^18 and at least 10^-35, into o as 256 fraction bits and an integer
 * word (the C's ofDecimal_fixed64_256).
 */
internal fun ofDecimal_fixed64_256(o: LongArray, cLo: Long, cHi: Long, q: Int) {
    if (q >= 0) {
        o[0] = 0L
        o[1] = 0L
        o[2] = 0L
        o[3] = 0L
        o[4] = cLo * fixedPowerOfTenLow(q)
    } else {
        val p = LongArray(7)
        val sh = ofDecimal_u64Array(p, cLo, cHi, q)
        shr_u64Array(o, 5, p, 7, sh - 256)
    }
}

/**
 * floor((aHi:aLo) / 10^k), k from 0 to 19, into out {low, high}: reciprocal multiplies, no
 * divide (the C's divPow10_q128r64_128). The remainder is aLo - out[0] * 10^k.
 */
internal fun divPow10_q128r64_128(out: LongArray, aLo: Long, aHi: Long, k: Int) {
    val hi = udiv128Pow10(0L, aHi, k)
    out[0] = udiv128Pow10(aHi - hi * fixedPowerOfTenLow(k), aLo, k)
    out[1] = hi
}

/**
 * floor((2^128 - 1) / 10^m), m from 1 to 38, into out {low, high}: 10^-m in 128 fraction
 * bits, low by less than a bit (the C's unitOverTen_fixed128).
 */
internal fun unitOverTen_fixed128(out: LongArray, m: Int) {
    out[0] = -1L
    out[1] = -1L
    var k = m
    if (k > 19) {
        divPow10_q128r64_128(out, out[0], out[1], 19)
        k -= 19
    }
    divPow10_q128r64_128(out, out[0], out[1], k)
}

// MARK: - exp

/** The k of expCore when it gives no result. */
internal const val NO_EXPONENT: Long = Long.MIN_VALUE

/**
 * e^x for |x| = o, at most 14200, as y 10^k: y (three words, into y) has 188 fraction
 * bits, its error is below 6 of the last, and it is 1 or a last bit less, to 10. It
 * returns k, or NO_EXPONENT (never in practice) when r is not below ln 10 as computed. o
 * has 256 fraction bits and an integer word; expCore overwrites it.
 */
internal fun expCore(o: LongArray, neg: Boolean, y: LongArray): Long {
    var whole = o[4]
    if (neg) { // x, rounded down
        whole = -whole - (if ((o[0] or o[1] or o[2] or o[3]) != 0L) 1L else 0L)
        neg_u64Array(o, 4)
    }
    // k, then r in [0, ln 10). The estimate of k is off by at most 1.
    val t = (whole.toDouble() + unsignedToDouble(o[3]) * TWO_TO_MINUS_64) * 0.43429448190325182765
    var k = t.toLong()
    if (k.toDouble() > t) {
        k--
    }
    val ak = if (k < 0) -k else k
    val kl = LongArray(5)
    val r = LongArray(4)
    var b = 0L
    mul_u64Array(kl, 0, longArrayOf(ak), 1, FIXED_LN10, 4)
    val ki = 2 * ak + kl[4]
    if (k >= 0) {
        for (i in 0 until 4) {
            val d = o[i] - kl[i] - b
            b = borrowOfDifference(o[i], kl[i], d)
            r[i] = d
        }
        whole -= ki + b
    } else {
        for (i in 0 until 4) {
            val s = o[i] + kl[i] + b
            b = carryOfSum(o[i], kl[i], s)
            r[i] = s
        }
        whole += ki + b
    }
    if (whole < 0) {
        k--
        b = 0L
        for (i in 0 until 4) {
            val s = r[i] + FIXED_LN10[i] + b
            b = carryOfSum(r[i], FIXED_LN10[i], s)
            r[i] = s
        }
        whole += 2 + b
    } else if ((whole > 2) || ((whole == 2L) && unsignedLT(FIXED_LN10[3], r[3]))) {
        k++
        b = 0L
        for (i in 0 until 4) {
            val d = r[i] - FIXED_LN10[i] - b
            b = borrowOfDifference(r[i], FIXED_LN10[i], d)
            r[i] = d
        }
        whole -= 2 + b
    }
    // r = i1/4 + i2/32 + i3/256 + s, the s < 2^-8 being low by at most 1.1 last bits
    val i1 = (whole.toInt() shl 2) or (r[3] ushr 62).toInt()
    val i2 = (r[3] ushr 59).toInt() and 7
    val i3 = (r[3] ushr 56).toInt() and 7
    if (unsignedLT(9L, i1.toLong() and 0xffffffffL)) {
        return NO_EXPONENT
    }
    val s = longArrayOf(r[1], r[2], r[3] and ((1L shl 56) - 1))
    // e = e^s - 1 = s + s^2 (1/2! + s/3! + ... + s^18/20!). The high terms need 128 bits.
    val s2Lo = s[1]
    val s2Hi = s[2]
    var hLo = FIXED_FACT[20][1]
    var hHi = FIXED_FACT[20][2]
    val product = LongArray(2)
    for (n in 19 downTo 9) {
        mul_fixed128(product, hLo, hHi, s2Lo, s2Hi)
        val lo = FIXED_FACT[n][1] + product[0]
        hHi = FIXED_FACT[n][2] + product[1] + carryOf(lo, product[0])
        hLo = lo
    }
    val p = longArrayOf(0L, hLo, hHi)
    val tmp = LongArray(3)
    for (n in 8 downTo 2) {
        mul_fixed192(tmp, p, s)
        add_fixed192(p, FIXED_FACT[n], tmp)
    }
    val e = LongArray(3)
    sqr_fixed192(e, s)
    mul_fixed192(e, e, p)
    add_fixed192(e, s, e)
    // Last bits of error, all told: e below 2.7, m below 4.5 (2^-192); a below 1.9, and y
    // below 6 (2^-188). Times 10^33, that is below 2^-75 of a unit in the last place.
    val m = LongArray(3)
    mul_fixed192(tmp, EXP_T3[i3], e)
    add_fixed192(m, EXP_T3[i3], e)
    add_fixed192(m, m, tmp)
    val a = LongArray(3)
    mul_fixed192(tmp, EXP_T1[i1], EXP_T2[i2])
    add_fixed192(a, EXP_T1[i1], tmp)
    mul_fixed192(tmp, a, m)
    add_fixed192(y, a, tmp)
    return k
}

/** 2^-64, the C's 0x1p-64. */
private val TWO_TO_MINUS_64: Double = Double.fromBits((1023L - 64L) shl 52)

/**
 * The result of expFixed: its 34 digits z (zHi:zLo) * 10^e10, and whether the fraction
 * after z is above a half.
 */
internal value class ExpFixedResult(val zLo: Long, val zHi: Long, val aboveHalf: Boolean, val e10: Int)

/**
 * The same times 10^n or, when less1, minus 1, as its 34 digits z * 10^e10 and whether the
 * fraction after z is above a half; the error is below 2^-window of a unit. With less1 the
 * result must be at least 10^33 (x at least 77). null when that does not decide the
 * rounding, or near the ends of the range.
 */
internal fun expFixed(o: LongArray, neg: Boolean, n: Int, less1: Boolean, window: Int): ExpFixedResult? {
    val y = LongArray(3)
    val kk = expCore(o, neg, y)
    if (kk == NO_EXPONENT) {
        return null
    }
    val k = kk.toInt()
    val w = LongArray(5)
    mul_u64Array(w, 0, y, 3, longArrayOf(fixedPowerOfTenLow(33), fixedPowerOfTenHigh(33)), 2)
    var zHi = (w[3] ushr 60) or (w[4] shl 4)
    var zLo = (w[2] ushr 60) or (w[3] shl 4)
    var frHi = (w[2] shl 4) or (w[1] ushr 60)
    var frLo = (w[1] shl 4) or (w[0] ushr 60)
    if (less1) {
        if (k < 33) {
            return null
        }
        // 1 is 10^(33 - k) of a unit: the whole unit at k = 33, a fraction of 128 bits up to
        // k = 71, and beyond that below the error.
        val one = LongArray(2)
        if (k == 33) {
            zHi -= if (zLo == 0L) 1L else 0L
            zLo -= 1L
        } else if (k - 33 <= 38) {
            unitOverTen_fixed128(one, k - 33)
        }
        if (isBelow128(frLo, frHi, one[0], one[1])) {
            zHi -= if (zLo == 0L) 1L else 0L
            zLo -= 1L
        }
        frHi = frHi - one[1] - (if (unsignedLT(frLo, one[0])) 1L else 0L)
        frLo -= one[0]
    }
    // gap = 2^(128 - window), half = 2^127; window is from 1 to 127 (42 or 74 here).
    val gapBit = 128 - window
    val gapLo = if (gapBit < 64) (1L shl gapBit) else 0L
    val gapHi = if (gapBit < 64) 0L else (1L shl (gapBit - 64))
    val twoGapLo = gapLo shl 1
    val twoGapHi = (gapHi shl 1) or (gapLo ushr 63)
    // fr + gap < 2 gap, and fr - half + gap < 2 gap, modulo 2^128
    val aLo = frLo + gapLo
    val aHi = frHi + gapHi + carryOf(aLo, gapLo)
    var bHi = frHi - (1L shl 63)
    val bLo = frLo + gapLo
    bHi = bHi + gapHi + carryOf(bLo, gapLo)
    if (isBelow128(aLo, aHi, twoGapLo, twoGapHi) || isBelow128(bLo, bHi, twoGapLo, twoGapHi)) {
        return null
    }
    // The last exponent in range is left out, for rounding up to the next.
    val e10 = k + n - 33
    val t33Lo = fixedPowerOfTenLow(33)
    val t33Hi = fixedPowerOfTenHigh(33)
    val t34Lo = fixedPowerOfTenLow(34)
    val t34Hi = fixedPowerOfTenHigh(34)
    if (isBelow128(zLo, zHi, t33Lo, t33Hi) || !isBelow128(zLo, zHi, t34Lo, t34Hi) || (e10 < -6176) ||
        (e10 > 6110)
    ) {
        return null
    }
    return ExpFixedResult(zLo, zHi, frHi < 0, e10)
}

/** The unsigned 128-bit (aHi:aLo) < (bHi:bLo). */
internal fun isBelow128(aLo: Long, aHi: Long, bLo: Long, bHi: Long): Boolean {
    return if (aHi != bHi) unsignedLT(aHi, bHi) else unsignedLT(aLo, bLo)
}

// MARK: - ln

/** s += f, s four words and f three (the C's addFraction). */
private fun addFraction(s: LongArray, f: LongArray) {
    var b = 0L
    for (i in 0 until 3) {
        val v = s[i] + f[i] + b
        b = carryOfSum(s[i], f[i], v)
        s[i] = v
    }
    s[3] += b
}

/** s += k (whole + f / 2^256), to within a last bit (the C's addMultiple). */
internal fun addMultiple(s: LongArray, f: LongArray, whole: Long, k: Int) {
    val a = if (k < 0) -k.toLong() else k.toLong()
    val p = LongArray(5)
    var b = 0L
    mul_u64Array(p, 0, longArrayOf(a), 1, f, 4)
    p[4] += whole * a
    if (k >= 0) {
        for (i in 0 until 4) {
            val v = s[i] + p[i + 1] + b
            b = carryOfSum(s[i], p[i + 1], v)
            s[i] = v
        }
    } else {
        for (i in 0 until 4) {
            val v = s[i] - p[i + 1] - b
            b = borrowOfDifference(s[i], p[i + 1], v)
            s[i] = v
        }
    }
}

/**
 * v = (1 + v) a / 2^bits - 1, exactly, with a / 2^bits just above 1 / (1 + v) (the C's
 * shrink).
 */
private fun shrink(v: LongArray, a: Long, bits: Int) {
    val w = LongArray(4)
    mul_u64Array(w, 0, longArrayOf(a), 1, v, 3)
    w[3] += a
    for (i in 0 until 3) {
        v[i] = (w[i] ushr bits) or (w[i + 1] shl (64 - bits))
    }
}

/** s += ln(1 + v), to within 3 last bits. It overwrites v (the C's lnCore). */
internal fun lnCore(v: LongArray, s: LongArray) {
    var i = (v[2] ushr 61).toInt()
    addFraction(s, LOG_T1[i])
    shrink(v, LOG_A1[i].toLong(), 6)
    i = (v[2] ushr 58).toInt()
    addFraction(s, LOG_T2[i])
    shrink(v, LOG_A2[i].toLong(), 9)
    i = (v[2] ushr 55).toInt()
    addFraction(s, LOG_T3[i])
    shrink(v, LOG_A3[i].toLong(), 12)
    // ln(1 + z) = z - z^2 (1/2 - z/3 + ... - z^23/25). The high terms need 128 bits.
    val z = longArrayOf(v[0], v[1], v[2])
    val z2Lo = z[1]
    val z2Hi = z[2]
    var hLo = FIXED_INV[25][1]
    var hHi = FIXED_INV[25][2]
    val product = LongArray(2)
    for (n in 24 downTo 9) {
        mul_fixed128(product, hLo, hHi, z2Lo, z2Hi)
        val lo = FIXED_INV[n][1] - product[0]
        hHi = FIXED_INV[n][2] - product[1] - (if (unsignedLT(FIXED_INV[n][1], product[0])) 1L else 0L)
        hLo = lo
    }
    val p = longArrayOf(0L, hLo, hHi)
    val tmp = LongArray(3)
    for (n in 8 downTo 2) {
        mul_fixed192(tmp, p, z)
        sub_fixed192(p, FIXED_INV[n], tmp)
    }
    val l = LongArray(3)
    sqr_fixed192(l, z)
    mul_fixed192(l, l, p)
    sub_fixed192(l, z, l)
    addFraction(s, l)
}

/**
 * |ln(1 + d * 10^q)| or, when neg, |ln(1 - d * 10^q)|, as m / 2^(the return value), for d *
 * 10^q below 2^-16. The error is below 2^-187 of it (the C's lnNear1).
 */
internal fun lnNear1(dLo: Long, dHi: Long, q: Int, neg: Boolean, m: LongArray): Int {
    val p = LongArray(7)
    val sh = ofDecimal_u64Array(p, dLo, dHi, q)
    var top = 6
    while (p[top] == 0L) {
        top--
    }
    val cut = 64 * top + (64 - p[top].countLeadingZeroBits()) - 192
    val z = LongArray(3) // |x - 1| = z / 2^(192 + g), and the same as a fraction
    val f = LongArray(3)
    shr_u64Array(z, 3, p, 7, cut)
    val g = sh - cut - 192
    shr_u64Array(f, 3, z, 3, g)
    val h = longArrayOf(FIXED_INV[13][0], FIXED_INV[13][1], FIXED_INV[13][2])
    val t = LongArray(3)
    for (n in 12 downTo 2) {
        mul_fixed192(t, h, f)
        if (neg) {
            add_fixed192(h, FIXED_INV[n], t)
        } else {
            sub_fixed192(h, FIXED_INV[n], t)
        }
    }
    mul_fixed192(t, f, h)
    mul_fixed192(t, z, t)
    var carry = 0L
    val y = LongArray(3)
    if (neg) {
        carry = add_fixed192(y, z, t)
    } else {
        sub_fixed192(y, z, t)
    }
    m[0] = y[0]
    m[1] = y[1]
    m[2] = y[2]
    m[3] = carry
    return 192 + g
}
