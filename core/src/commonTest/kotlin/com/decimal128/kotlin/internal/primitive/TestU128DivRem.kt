// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// 128-bit divRem conformance vs the BigInt oracle (commonTest: JVM + Native).
class TestU128DivRem {

    private val max = -1L
    private val limbs = longArrayOf(
        0L, 1L, 2L, max, Long.MIN_VALUE, 0x7FFF_FFFF_FFFF_FFFFL,
        0x0123_4567_89AB_CDEFL, 0xDEAD_BEEF_CAFE_BABEuL.toLong()
    )

    @Test
    fun divRem_128x64_matchesBigInteger() {
        val divisors = longArrayOf(1L, 2L, 3L, 7L, 0xFFFFL, 0xFFFF_FFFBL,
            0x1_0000_0007L, 0x8000_0000_0000_0001uL.toLong(), max, 1L shl 40)
        for (x1 in limbs) {
            for (x0 in limbs) {
                val bx = big128(x0, x1)
                for (y in divisors) {
                    val by = ubig(y)
                    val r = divRem_q128r64_128x64(x0, x1, y)
                    assertEquals((bx / by).toString(), big128(r.quotDw0, r.quotDw1).toString(), "quot")
                    assertEquals((bx % by).toString(), ubig(r.remDw0).toString(), "rem")
                }
            }
        }
    }

    @Test
    fun divRem_128x128_matchesBigInteger() {
        val divisors = arrayOf(
            longArrayOf(1L, 0L), longArrayOf(7L, 0L), longArrayOf(max, 0L),     // < 2^64
            longArrayOf(0L, 1L), longArrayOf(1L, 1L), longArrayOf(max, max),    // >= 2^64
            longArrayOf(0x1L, 0x8000_0000_0000_0000uL.toLong()),               // top bit set, s==0
            longArrayOf(0xCAFE_BABEL, 0x0000_0000_DEAD_BEEFL),
            longArrayOf(3L, 5L),
        )
        for (x1 in limbs) {
            for (x0 in limbs) {
                val bx = big128(x0, x1)
                for (y in divisors) {
                    val by = big128(y[0], y[1])
                    val r = divRem_q128r128_128x128(x0, x1, y[0], y[1])
                    assertEquals((bx / by).toString(), big128(r.quotDw0, r.quotDw1).toString(), "quot")
                    assertEquals((bx % by).toString(), big128(r.remDw0, r.remDw1).toString(), "rem")
                }
            }
        }
    }

    @Test
    fun divisionByZeroTraps() {
        assertFailsWith<IllegalStateException> { divRem_q128r64_128x64(1L, 2L, 0L) }
        assertFailsWith<IllegalStateException> { divRem_q128r128_128x128(1L, 2L, 0L, 0L) }
    }
}
