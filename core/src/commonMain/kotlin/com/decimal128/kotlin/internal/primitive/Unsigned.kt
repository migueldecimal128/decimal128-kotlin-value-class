// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// JVM-family unsigned idioms (PrimitiveLayer.md Section 6.2), common to all
// KMP targets. Mirrors the Java port's Unsigned.java. Not uniform API
// (internal); the JVM spelling of what Swift/C reach through native casts.

// Unsigned less-than via the sign-bias trick: flipping the sign bit maps the
// unsigned order onto the signed order.
internal fun unsignedLT(x: Long, y: Long): Boolean {
    return (x xor Long.MIN_VALUE) < (y xor Long.MIN_VALUE)
}

// Unsigned-add carry/borrow bit: the 64-bit 0/1 lift of the unsigned compare
// a < b (sign-bias trick inlined). Used when synthesizing multi-limb carry/
// borrow chains by hand. unsignedLT remains for standalone boolean predicates.
internal fun carryBitOf(a: Long, b: Long): Long {
    return if ((a xor Long.MIN_VALUE) < (b xor Long.MIN_VALUE)) 1L else 0L
}
