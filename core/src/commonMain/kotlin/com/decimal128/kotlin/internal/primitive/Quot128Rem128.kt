// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Division result aggregate: quotient magnitude paired with remainder.
//
// Stored as dword limbs (PrimitiveLayer.md D23): the field list -- names,
// types, declaration order (role-major, ascending) -- is the uniform
// cross-platform surface; constructors and typed accessors are
// platform-local spellings.
//
// Cross-platform shape (CrossPlatformArchitecture.md Section 5): Swift and C
// return this struct by value; Java and Kotlin value-return an immutable
// instance.
value class Quot128Rem128(val quotDw0: Long, val quotDw1: Long, val remDw0: Long, val remDw1: Long) {
    constructor(quotient: U128, remainder: U128) :
        this(quotient.dw0, quotient.dw1, remainder.dw0, remainder.dw1)
}
