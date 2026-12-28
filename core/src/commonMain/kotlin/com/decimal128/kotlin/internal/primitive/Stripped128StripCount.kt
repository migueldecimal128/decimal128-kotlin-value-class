// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Result aggregate for trailing-zero-digit stripping (D18): the stripped
// 128-bit magnitude paired with the number of zero digits removed.
//
// Stored as dword limbs (PrimitiveLayer.md D23): the field list -- names,
// types, declaration order (role-major, ascending; non-limb scalars
// last) -- is the uniform cross-platform surface; constructors and typed
// accessors are platform-local spellings.
//
// Cross-platform shape (CrossPlatformArchitecture.md Section 5): Swift and C
// return this struct by value; Java and Kotlin value-return under
// verified escape analysis, with measured fallback to fill-in.
value class Stripped128StripCount(val strippedDw0: Long, val strippedDw1: Long, val stripCount: Int) {
    constructor(stripped128: U128, stripCount: Int) :
        this(stripped128.dw0, stripped128.dw1, stripCount)
}
