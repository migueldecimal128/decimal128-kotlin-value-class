// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Division result aggregate for divRem_320_160_mg: a 320-bit quotient and a
// remainder below the (<= 160-bit) divisor (D48KotlinWorkOrder.md K-1, Swift
// Quot320.swift). Stored as dword limbs (D23); immutable class, value-returned
// (P5). No Int field, so no header-gap reordering.
// Not a value class in this repo: 8 slots, over the 6-slot register-return limit
// (workorder KotlinValueClassWorkOrder.md §12.4).
class Quot320Rem160(
    val quotDw0: Long, val quotDw1: Long, val quotDw2: Long, val quotDw3: Long, val quotDw4: Long,
    val remDw0: Long, val remDw1: Long, val remDw2: Long
) {
    fun quot(): U320 {
        return U320(quotDw0, quotDw1, quotDw2, quotDw3, quotDw4)
    }

    fun rem(): U192 {
        return U192(remDw0, remDw1, remDw2)
    }
}
