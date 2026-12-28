// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// U128 -- a pure 128-bit arithmetic magnitude (PrimitiveLayer.md Section 4.2). No
// role-specific meaning: coefficient, quotient and intermediate are roles layered on by
// usage, not subtypes. Core sees only the signed dword surface dw0/dw1, dw0 least
// significant (D23); the arithmetic vocabulary over this type lives in U128Arith.
//
// In Kotlin: there is no native 128-bit type, so the dwords are physically real and
// 128-bit arithmetic is synthesized from them (see U128Arith). An immutable value
// class, value-returned; there are no fill-in forms.

package com.decimal128.kotlin.internal.primitive

value class U128(val dw0: Long = 0L, val dw1: Long = 0L) {

    override fun toString(): String {
        return "U128(0x" + dw1.toULong().toString(16) + "_" + dw0.toULong().toString(16) + ")"
    }

    override fun equals(other: Any?): Boolean {
        return other is U128 && dw0 == other.dw0 && dw1 == other.dw1
    }

    override fun hashCode(): Int {
        val h = dw0 xor (dw1 * 31L)
        return (h xor (h ushr 32)).toInt()
    }
}
