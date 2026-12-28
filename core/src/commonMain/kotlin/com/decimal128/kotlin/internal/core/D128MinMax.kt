// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.verify

// IEEE 754-2019 Section 5.3.1 minimum / maximum operations. Eight variants from three
// orthogonal axes:
//   - min vs max
//   - numeric vs not (numeric: NaN treated as missing operand)
//   - magnitude vs not (compare |x| vs |y|; numeric value used to break ties)
// On magnitude ties, the numeric-value comparison determines the result (e.g.
// minimumMagnitude(-3, +3) returns -3). On numeric-value ties between distinct cohorts
// or signed zeros, totalOrder breaks the tie. These quiet forms raise no flags, even on
// a signaling NaN; the _ctx forms in D128CtxMinMax add flag observability.

internal fun d128_minimum(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MIN_OP)
}

internal fun d128_maximum(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MAX_OP)
}

internal fun d128_minimumNumber(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MIN_NUM_OP)
}

internal fun d128_maximumNumber(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MAX_NUM_OP)
}

internal fun d128_minimumMagnitude(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MIN_MAG_OP)
}

internal fun d128_maximumMagnitude(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MAX_MAG_OP)
}

internal fun d128_minimumMagnitudeNumber(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MIN_MAG_NUM_OP)
}

internal fun d128_maximumMagnitudeNumber(x: Decimal128, y: Decimal128): Decimal128 {
    return minMaxImpl(x, y, MAX_MAG_NUM_OP)
}

private const val MAX_MASK = 1
private const val MAG_MASK = 2
private const val NUM_MASK = 4

private const val MIN_OP = 0
private const val MAX_OP = MAX_MASK
private const val MIN_MAG_OP = MAG_MASK
private const val MAX_MAG_OP = MAX_MASK or MAG_MASK
private const val MIN_NUM_OP = NUM_MASK
private const val MAX_NUM_OP = MAX_MASK or NUM_MASK
private const val MIN_MAG_NUM_OP = MAG_MASK or NUM_MASK
private const val MAX_MAG_NUM_OP = MAX_MASK or MAG_MASK or NUM_MASK

private fun minMaxImpl(x: Decimal128, y: Decimal128, op: Int): Decimal128 {
    if (!d128_isNaN(x) && !d128_isNaN(y)) {
        return minMaxNonNaN(x, y, op)
    }
    return minMaxNaN(x, y, op)
}

private fun minMaxNonNaN(x: Decimal128, y: Decimal128, op: Int): Decimal128 {
    var cmp: Int
    if ((op and MAG_MASK) != 0) {
        cmp = cmpNumericMagnitude(x, y)
    } else {
        cmp = cmpNumericSigned(x, y)
    }
    if (cmp == 0) {
        cmp = d128_cmpTotal(x, y)
    }
    // cmp >= 0 means x >= y. For max we want x; for min we want y.
    val pickX = (cmp >= 0) == ((op and MAX_MASK) != 0)
    return if (pickX) x else y
}

private fun minMaxNaN(x: Decimal128, y: Decimal128, op: Int): Decimal128 {
    verify("") { d128_isNaN(x) || d128_isNaN(y) }
    if ((op and NUM_MASK) != 0) {
        // numeric variant: NaN treated as missing operand
        if (!d128_isNaN(x)) {
            if (d128_isSignaling(y)) {
                signalInvalidCmp754_quiet()
            }
            return x
        }
        if (!d128_isNaN(y)) {
            if (d128_isSignaling(x)) {
                signalInvalidCmp754_quiet()
            }
            return y
        }
        // both NaN: fall through to propagation
    }
    return propagateNaN(x, y)
}

private fun propagateNaN(x: Decimal128, y: Decimal128): Decimal128 {
    verify("") { d128_isNaN(x) || d128_isNaN(y) }
    if (d128_isSignaling(x)) {
        return d128_quieted(x)
    }
    if (d128_isSignaling(y)) {
        return d128_quieted(y)
    }
    if (d128_isNaN(x)) {
        return d128_quieted(x)
    }
    return d128_quieted(y)
}

// Signed numeric compare for min/max. Returns -1/0/1. Assumes no NaN.
// Treats +0 == -0. Cohort differences yield 0.
private fun cmpNumericSigned(x: Decimal128, y: Decimal128): Int {
    verify("") { !d128_isNaN(x) && !d128_isNaN(y) }
    if (d128_bothFinite(x, y)) {
        if (d128_isZero(x) && d128_isZero(y)) {
            return 0
        }
        if (d128_isZero(x)) {
            return if (d128_signFlag(y)) 1 else -1
        }
        if (d128_isZero(y)) {
            return if (d128_signFlag(x)) -1 else 1
        }
        val xSignFlag = d128_signFlag(x)
        if (xSignFlag != d128_signFlag(y)) {
            return if (xSignFlag) -1 else 1
        }
        val cmpMag = cmpMagFnzFnz(x, y)
        return if (xSignFlag) -cmpMag else cmpMag
    }
    if (d128_isInfinite(x) && d128_isInfinite(y)) {
        if (d128_signFlag(x) == d128_signFlag(y)) {
            return 0
        }
        return if (d128_signFlag(x)) -1 else 1
    }
    if (d128_isInfinite(x)) {
        return if (d128_signFlag(x)) -1 else 1
    }
    return if (d128_signFlag(y)) 1 else -1
}

// Unsigned magnitude compare for min/max. Returns -1/0/1. Assumes no NaN.
private fun cmpNumericMagnitude(x: Decimal128, y: Decimal128): Int {
    verify("") { !d128_isNaN(x) && !d128_isNaN(y) }
    if (d128_isFiniteNonzero(x) && d128_isFiniteNonzero(y)) {
        return cmpMagFnzFnz(x, y)
    }
    val xInf = if (d128_isInfinite(x)) 1 else 0
    val yInf = if (d128_isInfinite(y)) 1 else 0
    val xZer = if (d128_isZero(x)) 1 else 0
    val yZer = if (d128_isZero(y)) 1 else 0
    return (xInf - yInf) or (yZer - xZer)
}
