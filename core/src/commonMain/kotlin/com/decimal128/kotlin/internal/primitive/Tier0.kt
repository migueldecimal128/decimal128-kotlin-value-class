// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Tier 0 (PrimitiveLayer.md Section 3.2): the irreducible scalar operations. Dword
// operands cross the uniform API as signed Long (the JVM's 64-bit contract); the u op
// prefix marks the unsigned semantics the bodies apply via bit-pattern
// reinterpretation (D11).
//
// In Kotlin: ULong arithmetic plus the stdlib bit ops (countLeadingZeroBits, ushr)
// realize most of tier 0 in commonMain, identically on every target. Only umulHi
// genuinely diverges -- a JVM intrinsic vs a portable decomposition -- so it is the one
// expect/actual (PrimitiveLayer.md Section 8.3: "tier 0 is contract, not mechanism").
// unsignedLT / carryBitOf live in Unsigned.kt (PrimitiveLayer.md Section 6.2), shared
// with the multi-word families.

/** High 64 bits of the unsigned 64x64 product. */
expect fun umulHi_64_64x64(a: Long, b: Long): Long

/**
 * Portable 32-bit-decomposition high product. The Native (and later JS)
 * realization of umulHi, where no 64x64->128 intrinsic is available in
 * common Kotlin. Carried in commonMain so the platform actuals just delegate.
 */
internal fun umulHiPortable(x: Long, y: Long): Long {
    val xLo = x and 0xFFFF_FFFFL
    val xHi = x ushr 32
    val yLo = y and 0xFFFF_FFFFL
    val yHi = y ushr 32

    val pp00 = xLo * yLo
    val pp01 = xHi * yLo
    val pp10 = xLo * yHi
    val pp11 = xHi * yHi

    val mid = pp01 + pp10 // may wrap
    val midCarryShifted = if (unsignedLT(mid, pp01)) (1L shl 32) else 0L
    val midWithLo = (pp00 ushr 32) + (mid and 0xFFFF_FFFFL) // cannot wrap

    return pp11 + (mid ushr 32) + midCarryShifted + (midWithLo ushr 32)
}

/** Unsigned 64/64 quotient. */
fun udiv_64_64x64(a: Long, b: Long): Long {
    return (a.toULong() / b.toULong()).toLong()
}

/** Unsigned 64/64 remainder. */
fun urem_64_64x64(a: Long, b: Long): Long {
    return (a.toULong() % b.toULong()).toLong()
}

/**
 * -1/0/+1 unsigned compare.
 */
fun ucmp_int_64x64(a: Long, b: Long): Int {
    return if (unsignedLT(a, b)) -1 else if (a == b) 0 else 1
}

/** Leading zero count; clz_int_64(0) == 64. */
fun clz_int_64(a: Long): Int {
    return a.countLeadingZeroBits()
}

/** Logical right shift; n in 0..<64. */
fun ushr_64_64(a: Long, n: Int): Long {
    // Explicit, so the contract holds on every target; Kotlin's compareTo only
    // guarantees sign, not magnitude.
    verify("") { n in 0..63 }
    return a ushr n
}

/**
 * High 32 bits of a dword, zero-extended (the value occupies bits 0..<32).
 */
fun hi32_64(dw: Long): Long {
    return dw ushr 32
}

/** Low 32 bits of a dword, zero-extended. */
fun lo32_64(dw: Long): Long {
    return dw and 0xFFFF_FFFFL
}
