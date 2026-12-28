// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Result aggregate for the `div_*_pow10_q256res_*` family: a 256-bit
// quotient magnitude paired with the `Residue` categorizing the digits
// shifted out to the right (the remainder).
//
// Stored as dword limbs (PrimitiveLayer.md D23): the field list -- names,
// types, declaration order (role-major, ascending; non-limb scalars
// last) -- is the uniform cross-platform surface; constructors and typed
// accessors are platform-local spellings.
//
// Primitive-owned by the D11 shape rule since D17 made `Residue` a
// 2-bit Int: every field is a regime scalar. Cross-platform shape
// (CrossPlatformArchitecture.md Section 5): Swift and C return this struct by
// value; Java and Kotlin value-return under verified escape analysis,
// with measured fallback to fill-in.
value class Quot256Residue private constructor(
    val residue: Int,
    val quotDw0: Long,
    val quotDw1: Long,
    val quotDw2: Long,
    val quotDw3: Long,
) {
    // A value class holds its state only in primary-constructor properties. The private
    // primary constructor keeps the Int field first (JVM convention, CrossPlatformArchitecture.md
    // Section 4.8); the public constructors keep the quotient-first parameter order.

    constructor(quotDw0: Long, quotDw1: Long, quotDw2: Long, quotDw3: Long, residue: Int) :
        this(residue, quotDw0, quotDw1, quotDw2, quotDw3)

    constructor(quotient: U256, residue: Int) :
        this(quotient.dw0, quotient.dw1, quotient.dw2, quotient.dw3, residue)
}
