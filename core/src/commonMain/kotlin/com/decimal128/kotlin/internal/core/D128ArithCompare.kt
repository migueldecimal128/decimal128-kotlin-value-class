// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Comparison754.CMP754_EQ
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_GT
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_LT
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_UNORDERED
import com.decimal128.kotlin.internal.core.Comparison754.fromSignum
import com.decimal128.kotlin.internal.core.InvalidCause.NAN_OPERAND
import com.decimal128.kotlin.internal.core.InvalidCause.SNAN_OPERAND
import com.decimal128.kotlin.internal.primitive.bitLen_int_128
import com.decimal128.kotlin.internal.primitive.digitLen_int_128_withBitLen
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128

// IEEE 754-2019 Section 5.6.1 comparison: the quiet and signaling tri-state cores over
// Comparison754, the Int boundary shims (`d128_comparePartial`,
// `d128_comparePartialSignaling`), the FNZ magnitude compare `cmpMagFnzFnz` (shared
// with the other operations) with its binary-exponent bracket pre-check, and the
// Boolean comparison predicates, each in a quiet and a `_ctx` form. NaN operands yield
// UNORDERED; the quiet cores signal invalid only on sNaN, the signaling cores on any
// NaN.

// ----- IEEE 754 compare cores -----

// IEEE 754 quiet compare core. NaN operands yield `.unordered`.
// Signaling NaNs do not signal under `Quiet` (flags discarded).
internal fun comparePartialQuiet754(x: Decimal128, y: Decimal128): Int {
    if (bothFinite(x, y)) {
        return compareFinFin(x, y)
    }
    if (d128_isNAN(x) || d128_isNAN(y)) {
        return CMP754_UNORDERED
    }
    return compareNonFinite(x, y)
}

// IEEE 754 signaling compare core. Same as `comparePartialQuiet754` but signals
// invalid on any NaN (quiet or signaling). Under `Quiet`, signaling is a no-op.
internal fun comparePartialSignaling754(x: Decimal128, y: Decimal128): Int {
    if (bothFinite(x, y)) {
        return compareFinFin(x, y)
    }
    if (d128_isNAN(x) || d128_isNAN(y)) {
        signalInvalidCompare_quiet()
        return CMP754_UNORDERED
    }
    return compareNonFinite(x, y)
}

// ----- Public Int boundary -----

// IEEE 754 quiet compare. Returns a `CMP754_*` code; NaN operands yield
// `CMP754_UNORDERED`.
internal fun d128_comparePartial(x: Decimal128, y: Decimal128): Int {
    return comparePartialQuiet754(x, y)
}

// IEEE 754 signaling compare. As `d128_comparePartial`, but signals invalid on any
// NaN. Returns a `CMP754_*` code.
internal fun d128_comparePartialSignaling(x: Decimal128, y: Decimal128): Int {
    return comparePartialSignaling754(x, y)
}

// ----- Magnitude compare (FNZ vs FNZ) -----

// Magnitude compare of two finite-nonzero values: -1 / 0 / +1. Shared with the
// add and subtract cores.
internal fun cmpMagFnzFnz(x: Decimal128, y: Decimal128): Int {
    verify("") { d128_isFNZ(x) && d128_isFNZ(y) }
    val qDelta = d128_qExp(x) - d128_qExp(y)
    if (qDelta >= 34) { return 1 }
    if (qDelta <= -34) { return -1 }
    val xCoeff = d128_u128(x)
    val yCoeff = d128_u128(y)
    val xBitLen = bitLen_int_128(xCoeff.dw0, xCoeff.dw1)
    val yBitLen = bitLen_int_128(yCoeff.dw0, yCoeff.dw1)
    val xDigitLen = digitLen_int_128_withBitLen(xCoeff.dw0, xCoeff.dw1, xBitLen)
    val yDigitLen = digitLen_int_128_withBitLen(yCoeff.dw0, yCoeff.dw1, yBitLen)
    val cmpBExp = compareBExpMagnitudeFnzFnz(
        d128_qExp(x), xBitLen, xDigitLen,
        d128_qExp(y), yBitLen, yDigitLen
    )
    if (cmpBExp != 0) {
        return cmpBExp
    }
    var xAligned = xCoeff
    var yAligned = yCoeff
    // |qDelta| is bounded by digitLen_max (34 for decimal128) because sciExps
    // match, so qDelta = digitLen_y - digitLen_x. The binary-bracket pre-check
    // makes typical qDelta small but doesn't tighten this worst-case bound.
    if (qDelta > 0) {
        xAligned = mulPow10_128_128(xAligned.dw0, xAligned.dw1, qDelta)
    } else if (qDelta < 0) {
        yAligned = mulPow10_128_128(yAligned.dw0, yAligned.dw1, -qDelta)
    }
    return cmp_int_128x128(xAligned.dw0, xAligned.dw1, yAligned.dw0, yAligned.dw1)
}

internal fun compareBExpMagnitudeFnzFnz(
    xQExp: Int, xBitLen: Int, xDigitLen: Int,
    yQExp: Int, yBitLen: Int, yDigitLen: Int
): Int {
    val xE = eExpFnz(xQExp, xDigitLen)
    val yE = eExpFnz(yQExp, yDigitLen)
    if (xE != yE) {
        return ((xE - yE) shr 31) or 1 // -1 or 1
    }
    if (calcBExpMin(xBitLen, xQExp) > calcBExpMax(yBitLen, yQExp)) {
        return 1
    }
    if (calcBExpMax(xBitLen, xQExp) < calcBExpMin(yBitLen, yQExp)) {
        return -1
    }
    return 0
}

private fun eExpFnz(qExp: Int, digitLen: Int): Int {
    verify("") { digitLen > 0 }
    return qExp + digitLen - 1
}

// ----- Quiet Boolean predicates (11) -----

internal fun d128_isEqual(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) == CMP754_EQ
}

internal fun d128_isNotEqual(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) != CMP754_EQ
}

internal fun d128_isLess(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) == CMP754_LT
}

internal fun d128_isLessEqual(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialQuiet754(x, y)
    return r == CMP754_LT || r == CMP754_EQ
}

internal fun d128_isGreater(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) == CMP754_GT
}

internal fun d128_isGreaterEqual(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialQuiet754(x, y)
    return r == CMP754_GT || r == CMP754_EQ
}

internal fun d128_isUnordered(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) == CMP754_UNORDERED
}

internal fun d128_isOrdered(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) != CMP754_UNORDERED
}

// `not(x > y)` -- true when `x <= y` or unordered. Distinct from
// `isLessEqual` because NaN cases differ: this returns true on
// unordered, the other false.
internal fun d128_isNotGreater(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) != CMP754_GT
}

// `not(x < y)` -- true when `x >= y` or unordered.
internal fun d128_isNotLess(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialQuiet754(x, y) != CMP754_LT
}

// True when `x > y` or unordered.
internal fun d128_isGreaterUnordered(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialQuiet754(x, y)
    return r == CMP754_GT || r == CMP754_UNORDERED
}

// True when `x < y` or unordered.
internal fun d128_isLessUnordered(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialQuiet754(x, y)
    return r == CMP754_LT || r == CMP754_UNORDERED
}

// ----- Signaling Boolean predicates (11) -----

internal fun d128_isEqualSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) == CMP754_EQ
}

internal fun d128_isNotEqualSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) != CMP754_EQ
}

internal fun d128_isLessSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) == CMP754_LT
}

internal fun d128_isLessEqualSignaling(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialSignaling754(x, y)
    return r == CMP754_LT || r == CMP754_EQ
}

internal fun d128_isGreaterSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) == CMP754_GT
}

internal fun d128_isGreaterEqualSignaling(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialSignaling754(x, y)
    return r == CMP754_GT || r == CMP754_EQ
}

internal fun d128_isUnorderedSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) == CMP754_UNORDERED
}

internal fun d128_isOrderedSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) != CMP754_UNORDERED
}

internal fun d128_isNotGreaterSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) != CMP754_GT
}

internal fun d128_isNotLessSignaling(x: Decimal128, y: Decimal128): Boolean {
    return comparePartialSignaling754(x, y) != CMP754_LT
}

internal fun d128_isGreaterUnorderedSignaling(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialSignaling754(x, y)
    return r == CMP754_GT || r == CMP754_UNORDERED
}

internal fun d128_isLessUnorderedSignaling(x: Decimal128, y: Decimal128): Boolean {
    val r = comparePartialSignaling754(x, y)
    return r == CMP754_LT || r == CMP754_UNORDERED
}

private fun compareFinFin(x: Decimal128, y: Decimal128): Int {
    verify("") { bothFinite(x, y) }
    if (d128_isZER(x)) {
        if (d128_isZER(y)) {
            return CMP754_EQ
        }
        return if (d128_signFlag(y)) CMP754_GT else CMP754_LT
    }
    if (d128_isZER(y)) {
        return if (d128_signFlag(x)) CMP754_LT else CMP754_GT
    }
    // both FNZ
    val xSignFlag = d128_signFlag(x)
    if (xSignFlag != d128_signFlag(y)) {
        return if (xSignFlag) CMP754_LT else CMP754_GT
    }
    val cmpMag = cmpMagFnzFnz(x, y)
    if (cmpMag == 0) {
        return CMP754_EQ
    }
    val signed = if (xSignFlag) -cmpMag else cmpMag
    return fromSignum(signed)
}

private fun compareNonFinite(x: Decimal128, y: Decimal128): Int {
    verify("") { !d128_isNAN(x) && !d128_isNAN(y) }
    verify("") { d128_isINF(x) || d128_isINF(y) }
    if (d128_isINF(x) && d128_isINF(y)) {
        if (d128_signFlag(x) == d128_signFlag(y)) {
            return CMP754_EQ
        }
        return if (d128_signFlag(x)) CMP754_LT else CMP754_GT
    }
    if (d128_isINF(x)) {
        return if (d128_signFlag(x)) CMP754_LT else CMP754_GT
    }
    return if (d128_signFlag(y)) CMP754_GT else CMP754_LT
}

// ----- Context-aware compare cores -----

internal fun comparePartialQuiet754_ctx(x: Decimal128, y: Decimal128, ctx: Context): Int {
    if (bothFinite(x, y)) {
        return compareFinFin(x, y)
    }
    if (d128_isNAN(x) || d128_isNAN(y)) {
        if (d128_isSNAN(x) || d128_isSNAN(y)) {
            ctxSignalInvalidOperation_ctxnull(ctx, SNAN_OPERAND)
        }
        return CMP754_UNORDERED
    }
    return compareNonFinite(x, y)
}

internal fun comparePartialSignaling754_ctx(x: Decimal128, y: Decimal128, ctx: Context): Int {
    if (bothFinite(x, y)) {
        return compareFinFin(x, y)
    }
    if (d128_isNAN(x) || d128_isNAN(y)) {
        val cause = if (d128_isSNAN(x) || d128_isSNAN(y)) SNAN_OPERAND else NAN_OPERAND
        ctxSignalInvalidOperation_ctxnull(ctx, cause)
        return CMP754_UNORDERED
    }
    return compareNonFinite(x, y)
}

internal fun d128_comparePartial_ctx(x: Decimal128, y: Decimal128, ctx: Context): Int {
    return comparePartialQuiet754_ctx(x, y, ctx)
}

internal fun d128_comparePartialSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Int {
    return comparePartialSignaling754_ctx(x, y, ctx)
}

// ----- Quiet Boolean predicates (ctx) -----

internal fun d128_isEqual_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) == CMP754_EQ
}

internal fun d128_isNotEqual_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) != CMP754_EQ
}

internal fun d128_isLess_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) == CMP754_LT
}

internal fun d128_isLessEqual_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialQuiet754_ctx(x, y, ctx)
    return r == CMP754_LT || r == CMP754_EQ
}

internal fun d128_isGreater_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) == CMP754_GT
}

internal fun d128_isGreaterEqual_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialQuiet754_ctx(x, y, ctx)
    return r == CMP754_GT || r == CMP754_EQ
}

internal fun d128_isUnordered_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) == CMP754_UNORDERED
}

internal fun d128_isOrdered_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) != CMP754_UNORDERED
}

internal fun d128_isNotGreater_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) != CMP754_GT
}

internal fun d128_isNotLess_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialQuiet754_ctx(x, y, ctx) != CMP754_LT
}

internal fun d128_isGreaterUnordered_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialQuiet754_ctx(x, y, ctx)
    return r == CMP754_GT || r == CMP754_UNORDERED
}

internal fun d128_isLessUnordered_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialQuiet754_ctx(x, y, ctx)
    return r == CMP754_LT || r == CMP754_UNORDERED
}

// ----- Signaling Boolean predicates (ctx) -----

internal fun d128_isEqualSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) == CMP754_EQ
}

internal fun d128_isNotEqualSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) != CMP754_EQ
}

internal fun d128_isLessSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) == CMP754_LT
}

internal fun d128_isLessEqualSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialSignaling754_ctx(x, y, ctx)
    return r == CMP754_LT || r == CMP754_EQ
}

internal fun d128_isGreaterSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) == CMP754_GT
}

internal fun d128_isGreaterEqualSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialSignaling754_ctx(x, y, ctx)
    return r == CMP754_GT || r == CMP754_EQ
}

internal fun d128_isUnorderedSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) == CMP754_UNORDERED
}

internal fun d128_isOrderedSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) != CMP754_UNORDERED
}

internal fun d128_isNotGreaterSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) != CMP754_GT
}

internal fun d128_isNotLessSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    return comparePartialSignaling754_ctx(x, y, ctx) != CMP754_LT
}

internal fun d128_isGreaterUnorderedSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialSignaling754_ctx(x, y, ctx)
    return r == CMP754_GT || r == CMP754_UNORDERED
}

internal fun d128_isLessUnorderedSignaling_ctx(x: Decimal128, y: Decimal128, ctx: Context): Boolean {
    val r = comparePartialSignaling754_ctx(x, y, ctx)
    return r == CMP754_LT || r == CMP754_UNORDERED
}
