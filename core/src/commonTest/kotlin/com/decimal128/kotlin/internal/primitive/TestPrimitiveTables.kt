// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

// The shared power tables (PrimitiveLayer.md §4.5, D16/D53), checked through
// the dword read surface every port exposes (the storage layout is per port).
class TestPrimitiveTables {

    @Test
    fun pow10_u128_entriesMatch() {
        // Region A: 10^0..10^38.
        for (p in 0..38) {
            assertEquals(ten(p), big128(pow10_128_dw0(p), pow10_128_dw1(p)), "10^$p")
        }
    }

    @Test
    fun pow10_256_entriesMatch() {
        // Region B: 10^39..10^77, indexed by i = p - 39.
        for (p in 39..77) {
            val i = p - 39
            assertEquals(ten(p), big256(pow10_256_dw0(i), pow10_256_dw1(i), pow10_256_dw2(i), pow10_256_dw3(i)), "10^$p")
        }
    }

    @Test
    fun pow10_320_entriesMatch() {
        // Region C (D48): 10^78..10^96, indexed by i = p - 78.
        for (p in 78..96) {
            val i = p - 78
            val v = big256(pow10_320_dw0(i), pow10_320_dw1(i), pow10_320_dw2(i), pow10_320_dw3(i)) +
                (ubig(pow10_320_dw4(i)) shl 256)
            assertEquals(ten(p), v, "10^$p")
        }
    }

    @Test
    fun pow5_64_entriesMatch() {
        // 5^0..5^13.
        for (p in 0..13) {
            assertEquals(BigInt.from(5L).pow(p), ubig(pow5_64(p)), "5^$p")
        }
    }
}
