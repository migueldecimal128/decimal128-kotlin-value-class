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
// return this struct by value; decimal128-kotlin fills a caller-supplied mutable
// instance (fill-in, PrimitiveLayer.md Section 6.4). This repo: a value class,
// value-returned.
value class Quot128Rem64(val quotDw0: Long, val quotDw1: Long, val remDw0: Long) {
    constructor(quotient: U128, remDw0: Long) : this(quotient.dw0, quotient.dw1, remDw0)
}
