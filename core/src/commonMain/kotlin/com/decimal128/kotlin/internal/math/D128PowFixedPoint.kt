// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.pow10_256_dw0
import com.decimal128.kotlin.internal.primitive.pow10_256_dw1
import com.decimal128.kotlin.internal.primitive.pow10_256_dw2
import com.decimal128.kotlin.internal.primitive.pow10_256_dw3
import com.decimal128.kotlin.internal.primitive.unsignedLT

// pow(x, y) = e^(y ln x) in fixed point, decimal128-c-libbid's method: ln x in 256-bit
// fixed point, times y, then e^u to 34 digits with an error below 2^-42 of a unit in the
// last place. That error decides the rounding of nearly every result. A port of
// decimal128-c's D128PowFixedPoint.c, itself ported from decimal128-c-libbid 7180e91
// (src/bid128_transcendental.c, d128bid_pow, from "|u| = |y ln x|" to expFixed).

/**
 * TEN_POWERS_DOUBLE[k + TEN_POWERS_BIAS] is 10^k as the nearest double, for k from
 * -TEN_POWERS_BIAS to TEN_POWERS_BIAS: the C's pow(10, k), which the platform's libm
 * gives correctly rounded for these k.
 */
private const val TEN_POWERS_BIAS = 100
private val TEN_POWERS_DOUBLE: DoubleArray = DoubleArray(2 * TEN_POWERS_BIAS + 1) { i -> "1e${i - TEN_POWERS_BIAS}".toDouble() }

/** 2^64, the C's 0x1p64. */
private val TWO_TO_64: Double = Double.fromBits((1023L + 64L) shl 52)

/**
 * The C's (double) of an unsigned 128-bit (hi:lo), correctly rounded: the top 64 bits with
 * a sticky bit for the rest round as the whole does, as they keep more than 53 + 2 bits.
 */
private fun unsigned128ToDouble(lo: Long, hi: Long): Double {
    if (hi == 0L) {
        return unsignedToDouble(lo)
    }
    val s = 64 - hi.countLeadingZeroBits() // 1 to 64: the bits below the top 64
    val top = if (s == 64) hi else ((hi shl (64 - s)) or (lo ushr s))
    val rest = if (s == 64) lo else (lo shl (64 - s))
    return scaleDoubleByPowerOfTwo(unsignedToDouble(top or (if (rest != 0L) 1L else 0L)), s)
}

/**
 * x^y for a finite x > 0 other than 1 and a finite nonzero y that is not an integer. The
 * correctly rounded result when the fixed-point value decides the rounding; null, with no
 * flags, when it does not: an exact result (which takes the preferred exponent), one
 * within the error of half way between two decimal128 values, a result near or beyond the
 * ends of the range, or |y ln x| below 10^-36. The caller computes those another way. The
 * callers have already taken every special value, a negative x and an integer y.
 */
internal fun d128_powFixedPoint(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128? {
    val cx = d128_u128(x)
    val cy = d128_u128(y)
    val cLo = cx.dw0
    val cHi = cx.dw1
    val ycLo = cy.dw0
    val ycHi = cy.dw1
    val q = d128_qExp(x)
    val yq = d128_qExp(y)
    val yneg = d128_signFlag(y)

    // |u| = |y ln x|. ln x is from 10^-34 to 14300 in size.
    val ysci = yq + digitLen_int_128(ycLo, ycHi) - 1
    val m = LongArray(4)
    var shift = 192
    val lneg: Boolean
    var unitLo = 0L
    var unitHi = 0L
    if ((q <= 0) && (q >= -34)) {
        unitLo = fixedPowerOfTenLow(-q)
        unitHi = fixedPowerOfTenHigh(-q)
    }
    val cAboveUnit = if (cHi != unitHi) unsignedLT(unitHi, cHi) else unsignedLT(unitLo, cLo)
    val dLo: Long
    val dHi: Long
    if (cAboveUnit) {
        dLo = cLo - unitLo
        dHi = cHi - unitHi - (if (unsignedLT(cLo, unitLo)) 1L else 0L)
    } else {
        dLo = unitLo - cLo
        dHi = unitHi - cHi - (if (unsignedLT(unitLo, cLo)) 1L else 0L)
    }
    if ((dLo or dHi) == 0L) {
        return null // x = 1
    }
    val u16Lo = (unitLo ushr 16) or (unitHi shl 48)
    val u16Hi = unitHi ushr 16
    val dBelow = if (dHi != u16Hi) unsignedLT(dHi, u16Hi) else unsignedLT(dLo, u16Lo)
    if (dBelow) {
        lneg = !cAboveUnit // c < unit (c == unit is d == 0, taken above)
        shift = lnNear1(dLo, dHi, q, lneg, m)
    } else {
        val e = (if (cHi != 0L) 64 + (64 - cHi.countLeadingZeroBits()) else (64 - cLo.countLeadingZeroBits())) - 1
        // cf = c << (128 - e), 0 when e is 0
        var cfLo = 0L
        var cfHi = 0L
        if (e != 0) {
            val sh = 128 - e // 1 to 127
            if (sh >= 64) {
                cfHi = cLo shl (sh - 64)
            } else {
                cfHi = (cHi shl sh) or (cLo ushr (64 - sh))
                cfLo = cLo shl sh
            }
        }
        val v = longArrayOf(0L, cfLo, cfHi)
        addMultiple(m, FIXED_LN10, 2L, q)
        addMultiple(m, FIXED_LN2, 0L, e)
        lnCore(v, m)
        lneg = m[3] < 0
        if (lneg) {
            wordsNegate(m, 4)
        }
    }
    val neg = lneg != yneg
    var size = 0.0
    if ((ysci > -50) && (ysci < 50)) {
        val l = scaleDoubleByPowerOfTwo(unsignedToDouble(m[3]) * TWO_TO_64 + unsignedToDouble(m[2]), 128 - shift)
        size = l * unsigned128ToDouble(ycLo, ycHi) * TEN_POWERS_DOUBLE[yq + TEN_POWERS_BIAS]
    } else if (ysci >= 50) {
        size = 1e9
    }
    // Beyond the range, or so close to 1 that the result is 1 nudged: the caller's.
    if ((size > 14300) || (size < 1e-36)) {
        return null
    }

    // u with 256 fraction bits. The error of ln x is below 2^-189, or 2^-172 of it as ln x is at
    // least 2^-17, and u is below 2^14, so e^u is off by less than 2^-45 of a unit in the last place.
    val p = LongArray(7)
    val w = LongArray(11)
    val o = LongArray(5)
    p[0] = 0L // 64 more fraction bits
    wordsMultiply(p, 1, m, 4, longArrayOf(ycLo, ycHi), 2)
    shift += 64
    if (yq >= 0) {
        val t = LongArray(4)
        if (yq <= 38) {
            t[0] = fixedPowerOfTenLow(yq)
            t[1] = fixedPowerOfTenHigh(yq)
        } else {
            t[0] = pow10_256_dw0(yq - 39)
            t[1] = pow10_256_dw1(yq - 39)
            t[2] = pow10_256_dw2(yq - 39)
            t[3] = pow10_256_dw3(yq - 39)
        }
        wordsMultiply(w, 0, p, 7, t, 4)
    } else {
        val j = (15 - yq) shr 4
        val tens = longArrayOf(fixedPowerOfTenLow(16 * j + yq))
        val s = LongArray(7)
        wordsMultiply(w, 0, p, 7, tens, 1)
        // The lowest word is 0, and the highest too: m yc < 2^240 2^113, and 10^15 more fits.
        for (i in 0 until 7) {
            s[i] = w[i + 1]
        }
        shift -= 64
        wordsMultiply(w, 0, s, 7, FIXED_P10[j], 4)
        shift += FIXED_P10_SHIFT[j]
    }
    wordsShiftRight(o, 5, w, 11, shift - 256)

    val r = expFixed(o, neg, 0, false, 42) ?: return null
    // The fraction after z is neither 0 nor a half (expFixed), so the residue is one of the two.
    val coeff = fromLoHi_128_64x64(r.zLo, r.zHi)
    return finalize_128_ctxnull(
        false, r.e10, coeff, if (r.aboveHalf) RESIDUE_GT_HALF else RESIDUE_LT_HALF, rounding, ctxnull,
    )
}
