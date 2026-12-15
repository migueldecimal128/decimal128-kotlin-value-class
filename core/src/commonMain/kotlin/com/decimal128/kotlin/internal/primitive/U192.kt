// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// U192 — a 48-digit coefficient as a value (< 10^48 < 2^160, three limbs)
// (D48KotlinWorkOrder.md K-1; Swift U320.swift). Nothing in the library uses it
// now; TestU320 still tests it. Three signed Long dwords, dw0
// least significant (D23); immutable class, value-returned (P5), as U256.
value class U192(val dw0: Long, val dw1: Long, val dw2: Long) {

    // The one-limb U192 (Swift U192(dw0:)).
    constructor(dw0: Long) : this(dw0, 0L, 0L)

    fun isZero(): Boolean {
        return (dw0 or dw1 or dw2) == 0L
    }

    override fun equals(other: Any?): Boolean {
        return other is U192 && dw0 == other.dw0 && dw1 == other.dw1 && dw2 == other.dw2
    }

    override fun hashCode(): Int {
        val h = dw0 xor (dw1 * 31L) xor (dw2 * 131L)
        return (h xor (h ushr 32)).toInt()
    }

    companion object {
        val ZERO = U192(0L, 0L, 0L)
    }
}
