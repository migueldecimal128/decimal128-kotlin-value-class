// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// U256 mul conformance vs the BigInt oracle (commonTest: JVM + Native).
class TestU256Mul {

    private val max = -1L

    private val limbs = longArrayOf(
        0L, 1L, max, Long.MIN_VALUE, 0x0123_4567_89AB_CDEFL, 0xDEAD_BEEF_CAFE_BABEuL.toLong()
    )

    @Test
    fun mul_128x128_isExactFullWidth() {
        for (x0 in limbs) for (x1 in limbs) for (y0 in limbs) for (y1 in limbs) {
            val expected = big128(x0, x1) * big128(y0, y1)
            assertEquals(expected.toString(), big256(mul_256_128x128(x0, x1, y0, y1)).toString())
        }
    }

    @Test
    fun mul_256x64_andOverflowTrap() {
        val ys = longArrayOf(0L, 1L, max, 1_000_000L)
        val x0 = 0x0123_4567_89AB_CDEFL
        val x1 = 0xCAFE_BABE_0000_0001uL.toLong()
        val x2 = 0x0000_0000_DEAD_BEEFL
        for (x3 in limbs) {
            for (y in ys) {
                val expected = big256(x0, x1, x2, x3) * ubig(y)
                if (expected < M256) {
                    assertEquals(expected.toString(),
                        big256(mul_256_256x64(x0, x1, x2, x3, y)).toString())
                } else {
                    assertFailsWith<IllegalStateException> { mul_256_256x64(x0, x1, x2, x3, y) }
                }
            }
        }
    }

    @Test
    fun mul_256x128_andOverflowTrap() {
        val xs = listOf(
            U256(1L, 0L, 0L, 0L),
            U256(max, max, 0L, 0L),
            U256(max, max, max, 0L),
            U256(1L, 2L, 3L, 4L),
            U256(max, max, max, max),
        )
        val ys = arrayOf(longArrayOf(1L, 0L), longArrayOf(max, 0L), longArrayOf(max, max),
            longArrayOf(0xDEADL, 0xBEEFL))
        for (x in xs) {
            for (y in ys) {
                val expected = big256(x) * big128(y[0], y[1])
                if (expected < M256) {
                    assertEquals(expected.toString(),
                        big256(mul_256_256x128(x.dw0, x.dw1, x.dw2, x.dw3, y[0], y[1])).toString())
                } else {
                    assertFailsWith<IllegalStateException> {
                        mul_256_256x128(x.dw0, x.dw1, x.dw2, x.dw3, y[0], y[1])
                    }
                }
            }
        }
    }

    @Test
    fun mul_256x256_withinEnvelope_isExact() {
        // operands <= 2^120 (top limb <= 2^56), so intermediate columns stay
        // within the 128-bit accumulator -- the supported envelope.
        val small = longArrayOf(0L, 1L, 0x00FF_FFFF_FFFF_FFFFL, 0x0012_3456_789A_BCDEL)
        val full = longArrayOf(0L, 1L, max, 0xCAFE_BABE_1234_5678uL.toLong())
        for (x2 in small) for (x0 in full) for (y2 in small) for (y0 in full) {
            val x = U256(x0, 0L, x2, 0L)
            val y = U256(y0, 0L, y2, 0L)
            val expected = big256(x) * big256(y)
            if (expected < M256) {
                assertEquals(expected.toString(),
                    big256(mul_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3,
                        y.dw0, y.dw1, y.dw2, y.dw3)).toString())
            }
        }
    }

    @Test
    fun mul_256x256_clearOverflowTraps() {
        val big = U256(0L, 0L, 0L, 1L shl (200 - 192)) // 2^200
        assertFailsWith<IllegalStateException> {
            mul_256_256x256(big.dw0, big.dw1, big.dw2, big.dw3,
                big.dw0, big.dw1, big.dw2, big.dw3)
        }
    }
}
