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
// return this struct by value; Java and Kotlin fill a caller-supplied mutable
// instance (fill-in, PrimitiveLayer.md Section 6.4).
class Quot128Rem64(var quotDw0: Long, var quotDw1: Long, var remDw0: Long) {
    constructor() : this(0L, 0L, 0L)
    constructor(quotient: U128, remDw0: Long) : this(quotient.dw0, quotient.dw1, remDw0)
}
