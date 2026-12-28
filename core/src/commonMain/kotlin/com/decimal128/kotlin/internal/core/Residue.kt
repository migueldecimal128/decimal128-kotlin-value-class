// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.pow10_256_dw0
import com.decimal128.kotlin.internal.primitive.pow10_256_dw1
import com.decimal128.kotlin.internal.primitive.pow10_256_dw2
import com.decimal128.kotlin.internal.primitive.pow10_256_dw3
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.shr_128_128
import com.decimal128.kotlin.internal.primitive.cmp_int_256x256
import com.decimal128.kotlin.internal.primitive.shl1_256_256
import com.decimal128.kotlin.internal.primitive.shr1_256_256
import com.decimal128.kotlin.internal.primitive.impossible
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U256

// A residue classifies the remainder discarded by a truncating operation, relative to
// half an ulp of the kept result (D17):
//   RESIDUE_EXACT   (0) -- remainder == 0
//   RESIDUE_LT_HALF (1) -- 0 < 2*remainder < divisor
//   RESIDUE_HALF    (2) -- 2*remainder == divisor
//   RESIDUE_GT_HALF (3) -- 2*remainder > divisor
// Encoding: bit 1 is the round bit (>= half), bit 0 is the sticky bit -- residue =
// (round << 1) | sticky. A residue is a plain 2-bit Int defined at the primitive layer
// (no wrapper type). The primitive layer holds the constants and the classifiers over
// 64- and 128-bit remainders; the Core helpers merge residues, map them through
// subtraction, and classify 256-bit remainders and decades. Direction semantics -- what
// a residue means under a rounding mode -- live in Round.

// Merges two residues from a single quantity (left = the higher-order
// truncation).
internal fun residueMerge(leftResidue: Int, rightResidue: Int): Int {
    verify("") { ((leftResidue or rightResidue) and 3.inv()) == 0 }
    // the final & 3 masking does not actually have to be here
    return (leftResidue or (rightResidue shr 1) or (rightResidue and 1)) and 3
}

// The residue of the additive inverse (subtraction) of a value.
internal fun residueSubtractionInverse(residue: Int): Int {
    verify("") { (residue and 3.inv()) == 0 }
    // Subtraction inverse map, packed as nybbles into an int:
    //   0 (EXACT) -> 0, 1 (LT_HALF) -> 3, 2 (HALF) -> 2, 3 (GT_HALF) -> 1
    // Nybble layout (low nybble = index 0): 0,3,2,1 = 0x1230
    val INVERSE_MAP = 0x1230
    return (INVERSE_MAP shr (residue shl 2)) and 0x3
}

// Residue of a 256-bit remainder against a 256-bit divisor.
internal fun residueFromRemainderDivisor_256(remainder: U256, divisor: U256): Int {
    if ((remainder.dw3 shr 63) == 0L) {
        if (isZero_bool_128(remainder.dw2 or remainder.dw0, remainder.dw3 or remainder.dw1)) {
            return RESIDUE_EXACT
        }
        val doubled = shl1_256_256(remainder.dw0, remainder.dw1, remainder.dw2, remainder.dw3)
        val c = cmp_int_256x256(
            doubled.dw0, doubled.dw1, doubled.dw2, doubled.dw3,
            divisor.dw0, divisor.dw1, divisor.dw2, divisor.dw3
        )
        val ge = if (c >= 0) 1 else 0
        val eq = if (c == 0) 1 else 0
        return (ge shl 1) or (1 xor eq)
    }
    return RESIDUE_GT_HALF
}

// Residue of truncating an entire decade (all digitLen digits) from a value.
internal fun residueFromDecadeWithDigitLen_128(dw0: Long, dw1: Long, digitLen: Int): Int {
    // cannot be merged with residueFromRemainderDivisor_128 because digitLen
    // could be 39 but 10**39 will not fit in 128 bits
    if (digitLen >= 0 && digitLen <= 38) {
        val halfPow10 = shr_128_128(pow10_128_dw0(digitLen), pow10_128_dw1(digitLen), 1)
        val c = cmp_int_128x128(dw0, dw1, halfPow10.dw0, halfPow10.dw1)
        val ge = if (c >= 0) 1 else 0
        val eq = if (c == 0) 1 else 0
        return (ge shl 1) or (1 xor eq)
    }
    verify("") { digitLen == 39 }
    return RESIDUE_LT_HALF
}

internal fun residueFromDecadeWithDigitLen_256(u256: U256, digitLen: Int): Int {
    if (isZero_bool_128(u256.dw2, u256.dw3)) {
        verify("") { digitLen >= 0 && digitLen <= 39 }
        return residueFromDecadeWithDigitLen_128(u256.dw0, u256.dw1, digitLen)
    }
    if (digitLen >= 39 && digitLen <= 77) {
        val i = digitLen - 39
        val halfPow10 = shr1_256_256(pow10_256_dw0(i), pow10_256_dw1(i), pow10_256_dw2(i), pow10_256_dw3(i))
        val c = cmp_int_256x256(
            u256.dw0, u256.dw1, u256.dw2, u256.dw3,
            halfPow10.dw0, halfPow10.dw1, halfPow10.dw2, halfPow10.dw3
        )
        val ge = if (c >= 0) 1 else 0
        val eq = if (c == 0) 1 else 0
        return (ge shl 1) or (1 xor eq)
    }
    // not possible
    impossible("invalid digitLen")
}
