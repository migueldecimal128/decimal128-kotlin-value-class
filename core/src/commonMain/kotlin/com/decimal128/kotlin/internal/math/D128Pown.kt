// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 pown(x, n) = x^n, Go's math/decimal Pown: the special
// cases and the exact powers decided from the coefficients, and the rest computed in
// multiple precision (MultiPrecisionElementary) and rounded once, so that the results
// are Go's bit for bit under ties to even. Go rounds only to nearest with ties to even;
// the other rounding directions round the same 37 digits and sticky bit, which serve
// any direction. The flags are decimal128-c's: zero to a negative power is a division
// by zero, and the rounding signals inexact, overflow and underflow.

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand1_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.d128_divide_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_infinity
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isQuietNaN
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_square_rnd_ctxnull
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull
import com.decimal128.kotlin.internal.primitive.udiv128Pow10

// MARK: small n: the exact power, rounded once

/** The exact path keeps c^|n| whole when it fits in this many bits (16 words). */
private const val EXACT_POWER_MAX_BITS = 1024
private const val EXACT_POWER_MAX_U64_COUNT = EXACT_POWER_MAX_BITS / 64

/**
 * The digits the exact path hands to the rounding: the format's 34 and 3 more, as the
 * multiple-precision path does, so a nonzero remainder below them only needs to be
 * marked (RESIDUE_LT_HALF), never compared with a half.
 */
private const val EXACT_POWER_KEPT_DIGITS = 37

private fun trimmedU64Count(words: LongArray, countIn: Int): Int {
    var count = countIn
    while (count > 0 && words[count - 1] == 0L) {
        count--
    }
    return count
}

private fun u64StringBitLength(words: LongArray, count: Int): Int {
    return if (count == 0) 0 else 64 * (count - 1) + (64 - words[count - 1].countLeadingZeroBits())
}

/**
 * multiplyU64Strings sets product (room for aCount + bCount words) to a * b and returns
 * its word count without leading zero words.
 */
private fun multiplyU64Strings(product: LongArray, a: LongArray, aCount: Int, b: LongArray, bCount: Int): Int {
    for (i in 0 until aCount + bCount) {
        product[i] = 0L
    }
    for (i in 0 until aCount) {
        var carry = 0L
        val ai = a[i]
        for (j in 0 until bCount) {
            val bj = b[j]
            val high = umulHi_64_64x64(ai, bj)
            val low = ai * bj
            val pij = product[i + j]
            val s = low + pij
            val carryLo = if (unsignedLT(s, pij)) 1L else 0L
            val s2 = s + carry
            val carrySum = if (unsignedLT(s2, carry)) 1L else 0L
            product[i + j] = s2
            carry = high + carryLo + carrySum
        }
        product[i + bCount] = carry
    }
    return trimmedU64Count(product, aCount + bCount)
}

/**
 * multiplyU64StringBySmall multiplies words (count words, room for one more) by factor
 * in place and returns the new count.
 */
private fun multiplyU64StringBySmall(words: LongArray, count: Int, factor: Long): Int {
    var carry = 0L
    for (i in 0 until count) {
        val wi = words[i]
        val high = umulHi_64_64x64(wi, factor)
        val low = wi * factor
        val s = low + carry
        val carryLo = if (unsignedLT(s, carry)) 1L else 0L
        words[i] = s
        carry = high + carryLo
    }
    words[count] = carry
    return trimmedU64Count(words, count + 1)
}

/** powerOfTenU64String sets words (room for U64_STRING_MAX_COUNT) to 10^digits and returns its word count. */
private fun powerOfTenU64String(words: LongArray, digitsIn: Int): Int {
    var digits = digitsIn
    words[0] = 1L
    var count = 1
    while (digits >= 19) {
        count = multiplyU64StringBySmall(words, count, pow10_128_dw0(19))
        digits -= 19
    }
    if (digits > 0) {
        count = multiplyU64StringBySmall(words, count, pow10_128_dw0(digits))
    }
    return count
}

/**
 * exactCoefficientPower sets power (room for 2 * EXACT_POWER_MAX_U64_COUNT words) to
 * coefficient^count, by squaring and multiplying, and returns its word count. The caller
 * has checked that the power fits in EXACT_POWER_MAX_BITS.
 */
private fun exactCoefficientPower(power: LongArray, coefficient: LongArray, coefficientU64Count: Int, count: Long): Int {
    var current = LongArray(2 * EXACT_POWER_MAX_U64_COUNT)
    var next = LongArray(2 * EXACT_POWER_MAX_U64_COUNT)
    coefficient.copyInto(current, 0, 0, coefficientU64Count)
    var currentU64Count = coefficientU64Count
    for (bit in (64 - count.countLeadingZeroBits()) - 2 downTo 0) {
        currentU64Count = multiplyU64Strings(next, current, currentU64Count, current, currentU64Count)
        var swap = current
        current = next
        next = swap
        if (((count ushr bit) and 1L) != 0L) {
            currentU64Count = multiplyU64Strings(next, current, currentU64Count, coefficient, coefficientU64Count)
            swap = current
            current = next
            next = swap
        }
    }
    current.copyInto(power, 0, 0, currentU64Count)
    return currentU64Count
}

/**
 * decimalDigitsAtMost returns a lower bound on the number of decimal digits of a positive
 * integer of bitLength bits: the true count or one less.
 */
private fun decimalDigitsAtMost(bitLength: Int): Int {
    return (((bitLength - 1).toLong() * 1233) shr 12).toInt() + 1
}

/**
 * pownByExactPower computes x^n, for a finite nonzero x and |n| >= 2, from the exact
 * integer power of x's coefficient, rounded once: correctly rounded, so the result is the
 * one Go gives. It returns null, and leaves the work to the multiple-precision path, when
 * the power would not fit in EXACT_POWER_MAX_BITS or when the result is exact (whose
 * exponent then follows the preferred one).
 */
private fun pownByExactPower(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val c128 = d128_u128(x)
    val coefficient = longArrayOf(c128.dw0, c128.dw1)
    var exponent = d128_qExp(x)
    // Without trailing zeros, the power has none either, so a power longer than the
    // kept digits is never exact.
    while (true) {
        val high = udiv128Pow10(0L, coefficient[1], 1)
        val low = udiv128Pow10(coefficient[1] - high * 10L, coefficient[0], 1)
        if (coefficient[0] - low * 10 != 0L) {
            break
        }
        coefficient[0] = low
        coefficient[1] = high
        exponent++
    }
    val coefficientU64Count = if (coefficient[1] != 0L) 2 else 1
    val count = if (n < 0) -n.toLong() else n.toLong()
    val coefficientBits = u64StringBitLength(coefficient, coefficientU64Count)
    if (coefficientBits.toLong() * count > EXACT_POWER_MAX_BITS) {
        return null
    }
    val negative = d128_signFlag(x) && (n and 1) != 0
    val power = LongArray(2 * EXACT_POWER_MAX_U64_COUNT + 1)
    val powerU64Count = exactCoefficientPower(power, coefficient, coefficientU64Count, count)
    val powerBits = u64StringBitLength(power, powerU64Count)
    val powerExponent = exponent.toLong() * count
    val remainderNonzero: Boolean
    val kept = LongArray(U64_STRING_MAX_COUNT)
    val keptExponent: Long
    if (n > 0) {
        if (powerBits <= 126) {
            return null // at most 38 digits: exact, or the multiple-precision path is as quick
        }
        // Drop all but the first 37 or 38 digits: power / 10^dropped.
        val dropped = decimalDigitsAtMost(powerBits) - EXACT_POWER_KEPT_DIGITS
        val tenToDropped = LongArray(U64_STRING_MAX_COUNT)
        val tenU64Count = powerOfTenU64String(tenToDropped, dropped)
        remainderNonzero = divideU64Strings(kept, power, powerU64Count, tenToDropped, tenU64Count)
        keptExponent = powerExponent + dropped
    } else {
        // 1 / (power * 10^powerExponent) = (10^scale / power) * 10^(-scale - powerExponent),
        // with scale such that the quotient has 36 or 37 digits.
        val scale = decimalDigitsAtMost(powerBits) + EXACT_POWER_KEPT_DIGITS - 1
        val tenToScale = LongArray(U64_STRING_MAX_COUNT)
        val tenU64Count = powerOfTenU64String(tenToScale, scale)
        remainderNonzero = divideU64Strings(kept, tenToScale, tenU64Count, power, powerU64Count)
        keptExponent = -scale.toLong() - powerExponent
    }
    if (!remainderNonzero) {
        return null // exact: the multiple-precision path gives the preferred exponent
    }
    // keptExponent is within a few million of zero: |exponent| <= 6177 + 33 and
    // count <= EXACT_POWER_MAX_BITS; finalize overflows or underflows it as needed.
    val keptCoefficient = fromLoHi_128_64x64(kept[0], kept[1])
    return finalize_128_ctxnull(negative, keptExponent.toInt(), keptCoefficient, RESIDUE_LT_HALF, rounding, ctxnull)
}

// MARK: entries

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
// Correctly rounded: Go's math/decimal Pown (MultiPrecisionElementary).
internal fun d128_pown_rnd_ctxnull(x: Decimal128, n: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_pown_rnd_ctxnull(x, n, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x)) {
        // pown(x, 0) is 1 unless x is a signaling NaN (IEEE 754-2019 §9.2).
        if (n == 0 && d128_isQuietNaN(x)) {
            return d128_fromInt64(1L)
        }
        return ctxNanOperand1_ctxnull(ctxnull, x)
    }
    if (d128_isFinite(x) && !d128_isZero(x)) {
        // One correctly rounded operation, whose preferred exponent is pown's
        // n * Q(x): the same result as the evaluation below, without it.
        when (n) {
            1 -> return x
            2 -> return d128_square_rnd_ctxnull(x, rounding, ctxnull)
            -1 -> return d128_divide_rnd_ctxnull(d128_fromInt64(1L), x, rounding, ctxnull)
            0 -> return d128_fromInt64(1L)
            else -> {
                val result = pownByExactPower(x, n, rounding, ctxnull)
                if (result != null) {
                    return result
                }
            }
        }
    }
    val r = multiPrecisionPown128(unpackedFromD128(x), n.toLong())
    if (r.value.kind == UNPACKED_INFINITY) {
        if (!d128_isInfinite(x)) {
            return ctxSignalDivByZero_ctxnull(ctxnull, r.value.negative) // 0^(n<0)
        }
        return d128_infinity(r.value.negative) // inf^(n>0)
    }
    // r has 37 digits when sticky is set, so the rounding drops at least three and the
    // fraction below its last digit only breaks a tie among them.
    return roundUnroundedResult_ctxnull(r, rounding, ctxnull)
}

// MARK: exact builders

// +/-1 carrying quantum exponent `qExp` (in [-33, 0]); coefficient is 10^(-qExp).
internal fun d128_oneWithQExp(sign: Boolean, qExp: Int): Decimal128 {
    val p = -qExp
    return Decimal128(sign, qExp, fromLoHi_128_64x64(pow10_128_dw0(p), pow10_128_dw1(p)))
}
