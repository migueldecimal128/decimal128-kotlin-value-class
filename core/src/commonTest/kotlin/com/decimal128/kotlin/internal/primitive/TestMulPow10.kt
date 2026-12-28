// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// mulPow10 conformance vs the BigInt oracle (commonTest: JVM + Native).
class TestMulPow10 {

    private val max = -1L

    private fun ten(p: Int): BigInt = BigInt.from(10L).pow(p)

    private val x128 = arrayOf(
        longArrayOf(0L, 0L), longArrayOf(1L, 0L), longArrayOf(max, 0L), longArrayOf(max, max),
        longArrayOf(0x0123_4567_89AB_CDEFL, 0x0000_0000_DEAD_BEEFL), longArrayOf(0L, 1L)
    )

    private fun fitOrTrap(expected: BigInt, op: () -> U256) {
        if (expected < M256) {
            assertEquals(expected.toString(), big256(op()).toString())
        } else {
            assertFailsWith<IllegalStateException> { op() }
        }
    }

    @Test
    fun mulPow10_128_128_wrapsMod2pow128() {
        for (x in x128) {
            for (p in 0..38) {
                val expected = low128(big128(x[0], x[1]) * ten(p))
                val r = mulPow10_128_128(x[0], x[1], p)
                assertEquals(expected.toString(), big128(r.dw0, r.dw1).toString(), "10^$p")
            }
        }
    }

    @Test
    fun mulPow10_256_128_fitOrTrap() {
        for (x in x128) {
            for (p in 0..77) {
                fitOrTrap(big128(x[0], x[1]) * ten(p)) { mulPow10_256_128(x[0], x[1], p) }
            }
        }
    }

    @Test
    fun mulPow10_256_256_hiZero_allPaths() {
        for (x in x128) {
            for (p in 0..77) {
                fitOrTrap(big128(x[0], x[1]) * ten(p)) {
                    mulPow10_256_256(x[0], x[1], 0L, 0L, p)
                }
            }
        }
    }

    @Test
    fun mulPow10_256_256_wideX_smallPow_exact() {
        val wide = listOf(
            U256(max, max, 1L, 0L),
            U256(0x1234L, 0x5678L, 0x9ABCL, 0L),
            U256(max, max, max, 0L),
            U256(1L, 0L, 0L, 1L),
        )
        for (x in wide) {
            for (p in 0..38) {
                fitOrTrap(big256(x) * ten(p)) {
                    mulPow10_256_256(x.dw0, x.dw1, x.dw2, x.dw3, p)
                }
            }
        }
    }

    @Test
    fun mulPow10_256_256_wideX_bigPow_traps() {
        // x > 2^128 and pow in 39..77: the product exceeds 2^256 (x >= 2^131,
        // 10^39 > 2^129), so mulPow10_256_256 must trap.
        val wide = listOf(
            U256(0x1234L, 0x5678L, 0x0000_00ABL, 0L),
            U256(max, 0x00FFL, 0x000FL, 0L),
            U256(7L, 0L, 0L, 1L),
        )
        for (x in wide) {
            for (p in 39..77) {
                assertTrue((big256(x) * ten(p)).compareTo(BigInt.ONE shl 256) >= 0)
                assertFailsWith<IllegalStateException> { mulPow10_256_256(x.dw0, x.dw1, x.dw2, x.dw3, p) }
            }
        }
    }
}
