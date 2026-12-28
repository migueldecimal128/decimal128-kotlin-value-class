// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals

class TestU256Shift {

    private val max = -1L
    private val s = listOf(
        U256(0L, 0L, 0L, 0L),
        U256(1L, 0L, 0L, 0L),
        U256(max, max, max, max),
        U256(0x0123_4567_89AB_CDEFL, 0x89AB_CDEF_0123_4567uL.toLong(),
            0xDEAD_BEEF_CAFE_BABEuL.toLong(), 0x42L),
        U256(max, 0L, max, 0L),
    )

    @Test
    fun shr_acrossAllBoundaries() {
        val counts = intArrayOf(0, 1, 7, 63, 64, 65, 127, 128, 129, 191, 200, 255)
        for (x in s) {
            val bx = big256(x)
            for (n in counts) {
                assertEquals((bx shr n).toString(),
                    big256(shr_256_256(x.dw0, x.dw1, x.dw2, x.dw3, n)).toString(), "shr $n")
            }
        }
    }

    @Test
    fun shl1_and_shr1() {
        for (x in s) {
            val bx = big256(x)
            assertEquals(((bx shl 1) and M256MASK).toString(),
                big256(shl1_256_256(x.dw0, x.dw1, x.dw2, x.dw3)).toString())
            assertEquals((bx shr 1).toString(),
                big256(shr1_256_256(x.dw0, x.dw1, x.dw2, x.dw3)).toString())
        }
    }
}
