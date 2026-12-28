// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.digitLen_int_256
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.isLt_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128_pow10
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256

// The rounding/packing heart: take a sign, exponent, coefficient and a residue
// describing already-discarded digits, then round (per the rounding direction), handle
// the overflow / underflow / subnormal regions, signal the IEEE 754 flags on a
// (possibly null) context, and pack a canonical D128. finalize_128_ctxnull and
// finalize_256_ctxnull are the general entries; finalizeAddSubFnz_128_ctxnull and
// finalizeSwampedFnz_128_ctxnull are the FE fast-path entries with narrowed, provable
// contracts.

internal fun finalize_128_ctxnull(
    sign: Boolean, qExpIn: Int, coeffIn: U128, residueIn: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    // Step 1: Fast path — EXACT residue and already in valid range.
    if (residueIn == RESIDUE_EXACT) {
        if (isCanonical34_128(qExpIn, coeffIn)) {
            return Decimal128(sign, qExpIn, coeffIn)
        }
        if (isZero_bool_128(coeffIn.dw0, coeffIn.dw1)) {
            return d128_zero(sign, qExpIn)
        }
    }

    // Step 2: zero coefficient not caught by fast path.
    if (isZero_bool_128(coeffIn.dw0, coeffIn.dw1)) {
        return finalizeZero_ctxnull(sign, qExpIn, residueIn, rounding, ctxnull)
    }

    return finalize_128_nonTrivial_ctxnull(sign, qExpIn, coeffIn, residueIn, rounding, ctxnull)
}

// Specialized finalize entry point for the unaligned add/subtract paths.
//
// Contract (provable at the call sites, never fires the verifies):
//   qExp >= -6176  AND  coeff < 10^35.  coeff may be zero (subtract cancellation).
// In the unaligned helpers qAlign = mQ - shift with shift <= qDelta, so
// qAlign >= the smaller operand's exponent >= -6176; and the coefficient is a
// sum/difference of <=34-digit values plus at most one guard digit, so < 10^35
// (=> at most one divide-by-10 of precision trimming).
//
// Because the contract is narrowed and provable, this skips the general
// finalizer's underflow/subnormal diversion and full digit-length scan.
internal fun finalizeAddSubFnz_128_ctxnull(
    sign: Boolean, qExpIn: Int, coeffIn: U128, residueIn: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    // Contract: qExp >= -6176 and coeff < 10^35. The coefficient may be zero
    // (cancellation in the subtract path).
    verify("") { qExpIn >= -6176 }
    verify("") { cmp_int_128x128_pow10(coeffIn.dw0, coeffIn.dw1, 35) < 0 }
    if (isZero_bool_128(coeffIn.dw0, coeffIn.dw1)) {
        return finalizeZero_ctxnull(sign, qExpIn, residueIn, rounding, ctxnull)
    }
    // At most one decade over precision: a single 10^34 compare replaces the
    // general digit-length scan, and the trim is exactly divide-by-10.
    var coeff0 = coeffIn.dw0
    var coeff1 = coeffIn.dw1
    var totalResidue = residueIn
    var qExpOut = qExpIn
    if (cmp_int_128x128_pow10(coeff0, coeff1, 34) >= 0) {
        val qr = div_128_pow10_q128res(U128(coeff0, coeff1), 1)
        coeff0 = qr.quotDw0
        coeff1 = qr.quotDw1
        totalResidue = residueMerge(qr.residue, totalResidue)
        qExpOut += 1
    }
    return roundAndPack_128_ctxnull(sign, qExpOut, coeff0, coeff1, totalResidue, rounding, ctxnull)
}

// Further-specialized entry for the Fully/Borderline Swamped add and subtract
// cases, where the smaller operand lies at or below the result's least-
// significant digit and so contributes only a sub-ULP residue. The caller
// guarantees a narrower contract still:
//
// - coeff != 0 and coeff < 10^34 (the larger operand filled to <= 34 digits;
//   no precision trim is ever needed)
// - qExp in [-6176, 6111]
// - residue != RESIDUE_EXACT (a swamped operand is always inexact)
//
// This collapses finalize to: round, pack, and signal inexact -- skipping the
// 10^34 trim compare and the general round/pack machinery. The lone non-trivial
// case is a round-up that rolls 10^34-1 over the decade at the max exponent.
// (Add passes LT_HALF; subtract passes the borrow-inverted residue. The subtract
// caller pre-screens out coeff == 10^33, whose borrow would need the guard digit.)
internal fun finalizeSwampedFnz_128_ctxnull(
    sign: Boolean, qExpIn: Int, coeffIn: U128, residueIn: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    // Contract: coeff != 0, coeff < 10^34, qExp in [-6176, 6111], residue != EXACT
    // (a swamped operand is always inexact, so there is never a precision trim and
    // the result always signals inexact).
    verify("") { qExpIn >= -6176 && qExpIn <= 6111 }
    verify("") { !isZero_bool_128(coeffIn.dw0, coeffIn.dw1) }
    verify("") { cmp_int_128x128_pow10(coeffIn.dw0, coeffIn.dw1, 34) < 0 }
    verify("") { residueIn != RESIDUE_EXACT }
    var coeff0 = coeffIn.dw0
    var coeff1 = coeffIn.dw1
    var qExpOut = qExpIn
    val isOdd = (coeff0 and 1L) != 0L
    if (needsRoundUp(rounding, sign, isOdd, residueIn)) {
        val incremented = add_128_128x128(coeff0, coeff1, 1L, 0L)
        coeff0 = incremented.dw0
        coeff1 = incremented.dw1
        if (cmp_int_128x128_pow10(coeff0, coeff1, 34) == 0) { // rolled over the decade
            coeff0 = pow10_128_dw0(33)
            coeff1 = pow10_128_dw1(33)
            qExpOut += 1
            if (qExpOut > 6111) {
                // 10^33 cannot absorb the excess exponent within 34 digits, so a
                // rollover at the max exponent always overflows (never clamps).
                return finalizeOverflow_ctxnull(sign, rounding, ctxnull)
            }
        }
    }
    val z = decimalFNZ_64x64(sign, qExpOut, coeff0, coeff1)
    // The residue is never exact, so the result is always inexact.
    return if (ctxnull != null) ctxSignalInexact_ctxnull(ctxnull, z) else z
}

internal fun finalize_128_quiet(sign: Boolean, qExpIn: Int, coeffIn: U128, residueIn: Int): Decimal128 {
    if (residueIn == RESIDUE_EXACT) {
        if (isCanonical34_128(qExpIn, coeffIn)) {
            return Decimal128(sign, qExpIn, coeffIn)
        }
        if (isZero_bool_128(coeffIn.dw0, coeffIn.dw1)) {
            return d128_zero(sign, qExpIn)
        }
    }
    if (isZero_bool_128(coeffIn.dw0, coeffIn.dw1)) {
        return finalizeZero_quiet(sign, qExpIn, residueIn)
    }
    return finalize_128_nonTrivial_ctxnull(sign, qExpIn, coeffIn, residueIn, ROUND_TIES_TO_EVEN, null)
}

private fun finalize_128_nonTrivial_ctxnull(
    sign: Boolean, qExpIn: Int, coeffIn: U128, residueIn: Int, rounding: Int, ctxnull: Context?
): Decimal128 {

    // Step 4: underflow — divert iff range truncation exceeds precision truncation.
    val rangeTruncationNeeded = -6176 - qExpIn
    val precisionTruncationNeeded = maxOf(digitLen_int_128(coeffIn.dw0, coeffIn.dw1) - 34, 0)
    if (rangeTruncationNeeded > precisionTruncationNeeded) {
        return finalizeUnderflowRegion_128_ctxnull(sign, qExpIn, coeffIn, residueIn, rounding, ctxnull)
    }

    // Step 5: normalize to <= precision, accumulating residue.
    var totalResidue = residueIn
    var coeff0 = coeffIn.dw0
    var coeff1 = coeffIn.dw1
    var qExp = qExpIn
    if (precisionTruncationNeeded > 0) {
        val qr = div_128_pow10_q128res(coeffIn, precisionTruncationNeeded)
        coeff0 = qr.quotDw0
        coeff1 = qr.quotDw1
        totalResidue = residueMerge(qr.residue, totalResidue)
        qExp += precisionTruncationNeeded
        verify("") { digitLen_int_128(coeff0, coeff1) == 34 }
    }
    verify("") { digitLen_int_128(coeff0, coeff1) <= 34 }

    return roundAndPack_128_ctxnull(sign, qExp, coeff0, coeff1, totalResidue, rounding, ctxnull)
}

private fun finalizeZero_ctxnull(
    sign: Boolean, qExp: Int, residue: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    verify("") { qExp <= 6111 }
    val z: Decimal128
    val isOdd = false
    if (residue != RESIDUE_EXACT && needsRoundUp(rounding, sign, isOdd, residue)) {
        if (qExp < -6176) {
            return finalizeUnderflowRegion_128_ctxnull(sign, qExp, U128(1, 0), residue, rounding, ctxnull)
        } else {
            z = decimalFNZ_64x64(sign, qExp, 1, 0)
        }
    } else {
        z = d128_zero(sign, qExp)
    }
    if (residue != RESIDUE_EXACT && ctxnull != null) {
        return ctxSignalInexact_ctxnull(ctxnull, z)
    }
    return z
}

// Overflow saturation, shared with the arithmetic cores: the infinity of the
// given sign, or the largest finite magnitude when the rounding direction does
// not overflow to infinity. Signals overflow and inexact when ctxnull is
// non-nil.
internal fun finalizeOverflow_ctxnull(sign: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    val z: Decimal128
    if (roundingOverflowsToInfinity(rounding, sign)) {
        z = d128_infinity(sign)
    } else {
        z = maxFiniteMagnitude(sign)
    }
    if (ctxnull != null) {
        return ctxSignalInexactOverflow_ctxnull(ctxnull, z)
    }
    return z
}

private fun finalizeUnderflowRegion_128_ctxnull(
    sign: Boolean, qExp: Int, coeff: U128, residue: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    // IEEE 754 7.5 Underflow — subnormal region.
    verify("") { qExp < -6176 }
    val truncationNeeded = -6176 - qExp
    val digitLen = digitLen_int_128(coeff.dw0, coeff.dw1)
    if (truncationNeeded > digitLen) {
        return finalizeUnderflowFullySwamped(sign, rounding, ctxnull)
    }
    if (truncationNeeded == digitLen) {
        val scaleResidue = residueFromDecadeWithDigitLen_128(coeff.dw0, coeff.dw1, digitLen)
        val totalResidue = residueMerge(scaleResidue, residue)
        return finalizeUnderflowExactBoundary_ctxnull(sign, totalResidue, rounding, ctxnull)
    }
    verify("") { truncationNeeded > 0 && truncationNeeded < digitLen }
    val qr = div_128_pow10_q128res(coeff, truncationNeeded)
    val totalResidue = residueMerge(qr.residue, residue)
    return finalizeSubnormal_ctxnull(sign, qr.quotDw0, qr.quotDw1, totalResidue, rounding, ctxnull)
}

private fun finalizeUnderflowRegion_256_ctxnull(
    sign: Boolean, qExp: Int, u256: U256, residue: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    verify("") { qExp < -6176 }
    val truncationNeeded = -6176 - qExp
    val digitLen = digitLen_int_256(u256.dw0, u256.dw1, u256.dw2, u256.dw3)
    if (truncationNeeded > digitLen) {
        return finalizeUnderflowFullySwamped(sign, rounding, ctxnull)
    }
    if (truncationNeeded == digitLen) {
        val scaleResidue = residueFromDecadeWithDigitLen_256(u256, digitLen)
        val totalResidue = residueMerge(scaleResidue, residue)
        return finalizeUnderflowExactBoundary_ctxnull(sign, totalResidue, rounding, ctxnull)
    }
    verify("") { truncationNeeded > 0 && truncationNeeded < digitLen }
    val qr = div_256_pow10_q128res(u256, truncationNeeded)
    val totalResidue = residueMerge(qr.residue, residue)
    return finalizeSubnormal_ctxnull(sign, qr.quotDw0, qr.quotDw1, totalResidue, rounding, ctxnull)
}

internal fun finalizeUnderflowFullySwamped(sign: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    // Fully swamped — becomes zero or min finite, per rounding. Always inexact.
    val z: Decimal128
    if (roundingUnderflowsToZero(rounding, sign)) {
        z = d128_zero(sign, -6176)
    } else {
        z = minFiniteMagnitude(sign)
    }
    if (ctxnull != null) {
        return ctxSignalInexactUnderflow_ctxnull(ctxnull, z)
    }
    return z
}

private fun finalizeUnderflowExactBoundary_ctxnull(
    sign: Boolean, residue: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    val z: Decimal128
    val isOdd = false
    if (needsRoundUp(rounding, sign, isOdd, residue)) {
        z = minFiniteMagnitude(sign)
    } else {
        z = d128_zero(sign, -6176)
    }
    if (ctxnull != null) {
        return ctxSignalInexactUnderflow_ctxnull(ctxnull, z)
    }
    return z
}

private fun finalizeSubnormal_ctxnull(
    sign: Boolean, coeffDw0: Long, coeffDw1: Long, residue: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    verify("") { digitLen_int_128(coeffDw0, coeffDw1) <= 34 }
    var coeffT0 = coeffDw0
    var coeffT1 = coeffDw1
    var qExpT = -6176

    val isOdd = (coeffT0 and 1L) != 0L
    if (residue != RESIDUE_EXACT && needsRoundUp(rounding, sign, isOdd, residue)) {
        // apply rounding
        val rounded = add_128_128x128(coeffT0, coeffT1, 1L, 0L)
        coeffT0 = rounded.dw0
        coeffT1 = rounded.dw1
        // even after scaling down, the inbound coeff may have had > 34 digits and
        // the round-up can overflow.
        verify("") { cmp_int_128x128_pow10(coeffT0, coeffT1, 34) <= 0 }
        if (cmp_int_128x128_pow10(coeffT0, coeffT1, 34) == 0) {
            coeffT0 = pow10_128_dw0(33)
            coeffT1 = pow10_128_dw1(33)
            qExpT += 1
        }
    }
    val z = decimalFNZ_64x64(sign, qExpT, coeffT0, coeffT1)
    // IEEE 754 7.5: if the rounded result is exact, no underflow flag.
    if (residue != RESIDUE_EXACT && ctxnull != null) {
        return ctxSignalInexactUnderflow_ctxnull(ctxnull, z)
    }
    return z
}

private fun roundAndPack_128_ctxnull(
    sign: Boolean, qExpIn: Int, coeffDw0: Long, coeffDw1: Long, totalResidue: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    var qExp = qExpIn
    var coeff0 = coeffDw0
    var coeff1 = coeffDw1
    verify("") { digitLen_int_128(coeff0, coeff1) <= 34 }
    // step 6: rounding
    val applyRounding = totalResidue != RESIDUE_EXACT
    val isOdd = (coeff0 and 1L) != 0L
    if (applyRounding && needsRoundUp(rounding, sign, isOdd, totalResidue)) {
        // step 6.1: increment
        val incremented = add_128_128x128(coeff0, coeff1, 1L, 0L)
        coeff0 = incremented.dw0
        coeff1 = incremented.dw1
        // step 6.2: rollover
        if (cmp_int_128x128_pow10(coeff0, coeff1, 34) == 0) {
            coeff0 = pow10_128_dw0(33)
            coeff1 = pow10_128_dw1(33)
            qExp += 1
        }
    }

    // step 7: check final bounds
    verify("") { qExp >= -6176 }
    verify("") { digitLen_int_128(coeff0, coeff1) <= 34 }
    if (qExp > 6111) {
        val qExcess = qExp - 6111
        if (digitLen_int_128(coeff0, coeff1) + qExcess <= 34) {
            return finalizeClamping_128(sign, coeff0, coeff1, qExp)
        } else {
            return finalizeOverflow_ctxnull(sign, rounding, ctxnull)
        }
    }
    val z = decimalFNZ_64x64(sign, qExp, coeff0, coeff1)
    if (applyRounding && ctxnull != null) {
        return ctxSignalInexact_ctxnull(ctxnull, z)
    }
    return z
}

// Whether (qExp, coeff) is already a canonical decimal128: coeff < 10^34 and
// qExp in range.
internal fun isCanonical34_128(qExp: Int, coeff: U128): Boolean {
    return isLt_pow10_34_bool_128(coeff.dw0, coeff.dw1) && qExp >= -6176 && qExp <= 6111
}

private fun finalizeClamping_128(sign: Boolean, coeffDw0: Long, coeffDw1: Long, qExp: Int): Decimal128 {
    val qExcess = qExp - 6111
    verify("") { qExcess > 0 && qExcess <= 34 - digitLen_int_128(coeffDw0, coeffDw1) }

    val coeffScaled = mulPow10_128_128(coeffDw0, coeffDw1, qExcess)
    verify("") { digitLen_int_128(coeffScaled.dw0, coeffScaled.dw1) <= 34 }

    // successful clamping does not signal — the value is numerically equal.
    return decimalFNZ_64x64(sign, 6111, coeffScaled.dw0, coeffScaled.dw1)
}

// Finalizes a 256-bit wide product (multiply, fma): the 128-bit finalizer when
// the high half is zero, else the full-width path.
internal fun finalize_256_ctxnull(
    sign: Boolean, qExpIn: Int, u256In: U256, residueIn: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    if (isZero_bool_128(u256In.dw2, u256In.dw3)) {
        return finalize_128_ctxnull(sign, qExpIn, U128(u256In.dw0, u256In.dw1), residueIn, rounding, ctxnull)
    } else {
        return finalizeFullWidth_256_ctxnull(sign, qExpIn, u256In, residueIn, rounding, ctxnull)
    }
}

private fun finalizeFullWidth_256_ctxnull(
    sign: Boolean, qExpIn: Int, u256In: U256, residueIn: Int, rounding: Int, ctxnull: Context?
): Decimal128 {
    verify("") { !isZero_bool_128(u256In.dw2, u256In.dw3) }

    // Step 4: underflow — divert iff range truncation exceeds precision truncation.
    val rangeTruncationNeeded = -6176 - qExpIn
    val precisionTruncationNeeded =
        maxOf(digitLen_int_256(u256In.dw0, u256In.dw1, u256In.dw2, u256In.dw3) - 34, 0)
    if (rangeTruncationNeeded > precisionTruncationNeeded) {
        return finalizeUnderflowRegion_256_ctxnull(sign, qExpIn, u256In, residueIn, rounding, ctxnull)
    }

    // Step 5: normalize. At least 5 digits of truncation (all 129-bit values have
    // 39 digits).
    verify("") { precisionTruncationNeeded >= 5 }
    val qr = div_256_pow10_q128res(u256In, precisionTruncationNeeded)
    val totalResidue = residueMerge(qr.residue, residueIn)
    val qExp = qExpIn + precisionTruncationNeeded
    verify("") { digitLen_int_128(qr.quotDw0, qr.quotDw1) == 34 }

    return roundAndPack_128_ctxnull(sign, qExp, qr.quotDw0, qr.quotDw1, totalResidue, rounding, ctxnull)
}

private fun finalizeZero_quiet(sign: Boolean, qExp: Int, residue: Int): Decimal128 {
    verify("") { qExp <= 6111 }
    if (residue != RESIDUE_GT_HALF) {
        return d128_zero(sign, qExp)
    }
    if (qExp >= -6176) {
        return Decimal128(sign, qExp, U128(1, 0))
    }
    return finalizeUnderflowRegion_128_ctxnull(sign, qExp, U128(1, 0), residue, ROUND_TIES_TO_EVEN, null)
}
