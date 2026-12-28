// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// U256 add/sub/subAbs conformance vs the BigInt oracle (commonTest: JVM +
// Native). Trapping ops are checked for both in-range result and abort.
class TestU256AddSub {

    private val max = -1L

    private val s = listOf(
        U256(0L, 0L, 0L, 0L),
        U256(1L, 0L, 0L, 0L),
        U256(max, 0L, 0L, 0L),
        U256(max, max, 0L, 0L),
        U256(max, max, max, 0L),
        U256(max, max, max, max),
        U256(0x0123_4567_89AB_CDEFL, 0x89AB_CDEF_0123_4567uL.toLong(), 0xDEAD_BEEF_CAFE_BABEuL.toLong(), 1L),
        U256(Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE),
    )

    @Test
    fun add_256x256_andOverflowTrap() {
        for (x in s) {
            for (y in s) {
                val expected = big256(x) + big256(y)
                if (expected < M256) {
                    assertEquals(expected.toString(),
                        big256(add_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3,
                            y.dw0, y.dw1, y.dw2, y.dw3)).toString())
                } else {
                    assertFailsWith<IllegalStateException> {
                        add_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1, y.dw2, y.dw3)
                    }
                }
            }
        }
    }

    @Test
    fun add_256x128_andOverflowTrap() {
        for (x in s) {
            for (y in s) {
                val expected = big256(x) + big128(y.dw0, y.dw1)
                if (expected < M256) {
                    assertEquals(expected.toString(),
                        big256(add_256_256x128(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1)).toString())
                } else {
                    assertFailsWith<IllegalStateException> {
                        add_256_256x128(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1)
                    }
                }
            }
        }
    }

    @Test
    fun add_256x64_andOverflowTrap() {
        val ys = longArrayOf(0L, 1L, max, Long.MIN_VALUE)
        for (x in s) {
            for (y in ys) {
                val expected = big256(x) + ubig(y)
                if (expected < M256) {
                    assertEquals(expected.toString(),
                        big256(add_256_256x64(x.dw0, x.dw1, x.dw2, x.dw3, y)).toString())
                } else {
                    assertFailsWith<IllegalStateException> {
                        add_256_256x64(x.dw0, x.dw1, x.dw2, x.dw3, y)
                    }
                }
            }
        }
    }

    @Test
    fun add_128x128_neverOverflows() {
        for (x in s) {
            for (y in s) {
                val expected = big128(x.dw0, x.dw1) + big128(y.dw0, y.dw1)
                assertEquals(expected.toString(),
                    big256(add_256_128x128(x.dw0, x.dw1, y.dw0, y.dw1)).toString())
            }
        }
    }

    @Test
    fun sub_256x256_andUnderflowTrap() {
        for (x in s) {
            for (y in s) {
                val bx = big256(x)
                val by = big256(y)
                if (bx >= by) {
                    assertEquals(bx.minus(by).toString(),
                        big256(sub_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3,
                            y.dw0, y.dw1, y.dw2, y.dw3)).toString())
                } else {
                    assertFailsWith<IllegalStateException> {
                        sub_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1, y.dw2, y.dw3)
                    }
                }
            }
        }
    }

    @Test
    fun subAbs_256x256_absAndSwap() {
        for (x in s) {
            for (y in s) {
                val d = subAbs_d256swap_256x256(x.dw0, x.dw1, x.dw2, x.dw3,
                    y.dw0, y.dw1, y.dw2, y.dw3)
                assertEquals((big256(x) - big256(y)).abs().toString(),
                    big256(d.diffDw0, d.diffDw1, d.diffDw2, d.diffDw3).toString())
                assertEquals(big256(y) > big256(x), d.swap)
            }
        }
    }

    @Test
    fun subAbs_256x128_absAndSwap() {
        for (x in s) {
            for (y in s) {
                val by = big128(y.dw0, y.dw1)
                val d = subAbs_d256swap_256x128(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1)
                assertEquals((big256(x) - by).abs().toString(),
                    big256(d.diffDw0, d.diffDw1, d.diffDw2, d.diffDw3).toString())
                assertEquals(by > big256(x), d.swap)
            }
        }
    }
}
