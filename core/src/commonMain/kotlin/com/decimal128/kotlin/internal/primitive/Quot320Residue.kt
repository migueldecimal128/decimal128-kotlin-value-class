// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Division result aggregate for the 320-bit divPow10 kernels: a 320-bit quotient with the
// residue of the discarded digits (divPow10_q320res_*; D48KotlinWorkOrder.md K-1,
// Swift Quot320.swift). Stored as dword limbs (D23); immutable class,
// value-returned (P5). The Int `residue` is declared FIRST (JVM header-gap
// packing, CrossPlatformArchitecture.md Section 4.8, as Quot256Residue);
// constructor parameter order keeps the quotient first.
value class Quot320Residue private constructor(
    val residue: Int,
    val quotDw0: Long,
    val quotDw1: Long,
    val quotDw2: Long,
    val quotDw3: Long,
    val quotDw4: Long,
) {
    // A value class holds its state only in primary-constructor properties. The private
    // primary constructor keeps the Int field first (JVM convention, CrossPlatformArchitecture.md
    // Section 4.8); the public constructors keep the quotient-first parameter order.

    constructor(quotDw0: Long, quotDw1: Long, quotDw2: Long, quotDw3: Long, quotDw4: Long, residue: Int) :
        this(residue, quotDw0, quotDw1, quotDw2, quotDw3, quotDw4)

    constructor(quotient: U320, residue: Int) :
        this(quotient.dw0, quotient.dw1, quotient.dw2, quotient.dw3, quotient.dw4, residue)

    fun quot(): U320 {
        return U320(quotDw0, quotDw1, quotDw2, quotDw3, quotDw4)
    }

    override fun equals(other: Any?): Boolean {
        return other is Quot320Residue && residue == other.residue && quotDw0 == other.quotDw0 &&
            quotDw1 == other.quotDw1 && quotDw2 == other.quotDw2 && quotDw3 == other.quotDw3 &&
            quotDw4 == other.quotDw4
    }

    override fun hashCode(): Int {
        val h = quotDw0 xor (quotDw1 * 31L) xor (quotDw2 * 131L) xor (quotDw3 * 1311L) xor
            (quotDw4 * 13111L) xor residue.toLong()
        return (h xor (h ushr 32)).toInt()
    }
}
