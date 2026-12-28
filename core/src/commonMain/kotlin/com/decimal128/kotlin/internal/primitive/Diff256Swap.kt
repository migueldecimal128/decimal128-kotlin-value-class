// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Result aggregate for the 256-bit subAbs family (PrimitiveLayer.md D2): the
// absolute difference |x - y| paired with a flag reporting whether the
// operands were swapped (i.e. y > x).
//
// Stored as dword limbs (PrimitiveLayer.md D23): the field list -- names,
// types, declaration order (role-major, ascending; non-limb scalars
// last) -- is the uniform cross-platform surface; constructors and typed
// accessors are platform-local spellings.
//
// Cross-platform shape (CrossPlatformArchitecture.md Section 5): Swift and C
// return this struct by value; Java and Kotlin value-return under
// verified escape analysis, with measured fallback to fill-in.
//
// In Kotlin: a value holder, as in Java.
value class Diff256Swap(
    val diffDw0: Long,
    val diffDw1: Long,
    val diffDw2: Long,
    val diffDw3: Long,
    val swap: Boolean
)
