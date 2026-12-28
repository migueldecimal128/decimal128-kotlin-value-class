// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// A residue classifies the remainder discarded by a truncating operation,
// relative to half an ulp of the kept result (D17). Encoding:
// residue = (round << 1) | sticky.
//
//   RESIDUE_EXACT   (0) - remainder == 0
//   RESIDUE_LT_HALF (1) - 0 < 2*remainder < divisor
//   RESIDUE_HALF    (2) - 2*remainder == divisor
//   RESIDUE_GT_HALF (3) - 2*remainder > divisor
//
// D17: a residue is a plain 2-bit Int, not a wrapper type (Java cannot
// express a zero-cost value class, which is why D17 de-structed it across
// every core); the legacy Kotlin value-class Residue is dropped. This file
// holds only the named constants and helpers.
const val RESIDUE_EXACT: Int = 0
const val RESIDUE_LT_HALF: Int = 1
const val RESIDUE_HALF: Int = 2
const val RESIDUE_GT_HALF: Int = 3

// Residue of a single discarded decimal digit, two bits per digit.
private const val DIGIT_MAP: Int = 0b11_11_11_11_10_01_01_01_01_00

// Debug spelling of a residue value.
fun residueName(residue: Int): String {
    if (residue == RESIDUE_EXACT) {
        return "EXACT"
    }
    if (residue == RESIDUE_LT_HALF) {
        return "LT_HALF"
    }
    if (residue == RESIDUE_HALF) {
        return "HALF"
    }
    if (residue == RESIDUE_GT_HALF) {
        return "GT_HALF"
    }
    return "<<< INVALID RESIDUE >>>"
}

// Residue of a single discarded decimal digit: 0 -> EXACT, 1-4 -> LT_HALF, 5
// -> HALF, 6-9 -> GT_HALF.
fun residueFromDecimalDigit(digit: Int): Int {
    verify("") { digit < 10 }
    return (DIGIT_MAP shr (digit shl 1)) and 3
}

// Residue of the remainder of a truncating division. The divPow10 kernels
// classify in place and return Quot*Residue directly (the D17 shape). The
// _pow10 forms look up the 10^pow10 divisor; the _divisor forms take an
// arbitrary divisor (also used by Core's general-division residue).
fun residueFromRemainderPow10_64(remainder: Long, pow10: Int): Int {
    return residueFromRemainderDivisor_64(remainder, pow10_128_dw0(pow10))
}

fun residueFromRemainderDivisor_64(remainder: Long, divisor: Long): Int {
    if (ushr_64_64(remainder, 63) == 0L) {
        if (remainder == 0L) {
            return RESIDUE_EXACT
        }
        val doubled = remainder shl 1
        // doubled vs divisor: -1 -> LT, 0 -> HALF, +1 -> GT; residue LT=1,HALF=2,GT=3
        val c = ucmp_int_64x64(doubled, divisor)
        val ge = if (c >= 0) 1 else 0
        val eq = if (c == 0) 1 else 0
        // round = ge, sticky = !eq -> LT:0|1=1, HALF:1|0=2, GT:1|1=3
        return (ge shl 1) or (1 xor eq)
    }
    return RESIDUE_GT_HALF
}

// Residue of a 128-bit remainder against 10^pow10.
fun residueFromRemainderPow10_128(remDw0: Long, remDw1: Long, pow10: Int): Int {
    verify("") { pow10 >= 0 && pow10 <= 38 }
    return residueFromRemainderDivisor_128(remDw0, remDw1, pow10_128_dw0(pow10), pow10_128_dw1(pow10))
}

fun residueFromRemainderDivisor_128(remDw0: Long, remDw1: Long, divDw0: Long, divDw1: Long): Int {
    if ((remDw1 shr 63) == 0L) {
        if (isZero_bool_128(remDw0, remDw1)) {
            return RESIDUE_EXACT
        }
        val doubled = shl_128_128(remDw0, remDw1, 1)
        val c = cmp_int_128x128(doubled.dw0, doubled.dw1, divDw0, divDw1)
        val ge = if (c >= 0) 1 else 0
        val eq = if (c == 0) 1 else 0
        return (ge shl 1) or (1 xor eq)
    }
    return RESIDUE_GT_HALF
}
