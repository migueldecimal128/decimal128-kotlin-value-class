// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Ported from Swift Tests/PrimitiveTests/TestDivRem64.swift. Each case checks
// remainder < divisor and the round-trip invariant q * y0 + r == x.
class TestU256DivRem64 {

    private val max = -1L

    // dw0, dw1, dw2, dw3, y0
    private val cases = arrayOf(
        longArrayOf(0L, 0L, 0L, 0L, 1L),
        longArrayOf(max, max, max, max, 1L),
        longArrayOf(1_000_000L, 0L, 0L, 0L, 1_000L),
        longArrayOf(1_000_007L, 0L, 0L, 0L, 1_000L),
        longArrayOf(12345L, 0L, 0L, 0L, 12345L),
        longArrayOf(99L, 0L, 0L, 0L, 100L),
        longArrayOf(max, 0L, 0L, 0L, 3L),
        longArrayOf(-2L, 0L, 0L, 0L, 2L),                          // 2^64-2, even
        longArrayOf(max, 0L, 0L, 0L, 2L),                          // 2^64-1, odd
        longArrayOf(0xDEAD_BEEF_CAFE_BABEuL.toLong(), 0x1234_5678L, 0L, 0L, 256L),
        longArrayOf(max, max, max, max, 1L shl 32),
        longArrayOf(0L, 1L shl 8, 0L, 0L, 1L shl 63),
        longArrayOf(10L, 0L, 0L, 0L, 3L),
        longArrayOf(0L, 1L, 0L, 0L, 7L),
        longArrayOf(0x6BC7_5E2D_6310_0000L, 5L, 0L, 0L, 10L),       // 10^20
        longArrayOf(0L, 0L, 0L, 1L, 0xFFFFL),
        longArrayOf(max, max, max, max, 9_999L),
        longArrayOf(0L, 1L, 0L, 0L, 100_003L),
        longArrayOf(max, max, 0L, 0L, 0x7FFF_FFFFL),
        longArrayOf(0L, 0L, 0L, max, 0xFFFF_FFFFL),
        longArrayOf(max, max, max, max, 0xDEAD_BEEFL),
        longArrayOf(0L, 1L, 0L, 0L, 1L shl 33),
        longArrayOf(0x2345_6789_ABCD_EF01L, 0xABCD_EF01L, 0L, 0L, 0xF_FFFF_FFFBL),
        longArrayOf(max, max, max, max, max),
        longArrayOf(max, max, max, max, -2L),                      // u64.max - 1
        longArrayOf(max, max, max, max, 0x8AC7_2304_89E8_0000uL.toLong()), // 10^19
        longArrayOf(0x4444_4444_4444_4444L, 0x3333_3333_3333_3333L,
            0x2222_2222_2222_2222L, 0x1111_1111_1111_1111L, 0x9E37_79B9_7F4A_7C15uL.toLong()),
    )

    @Test
    fun testCase() {
        for (c in cases) {
            val x0 = c[0]; val x1 = c[1]; val x2 = c[2]; val x3 = c[3]; val y0 = c[4]
            val qr = divRem_q256r64_256x64(x0, x1, x2, x3, y0)
            val r = qr.remDw0
            assertTrue(unsignedLT(r, y0), "remainder >= divisor for y=${y0.toULong()}")
            val prod = mul_256_256x64(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, y0)
            val recon = add_256_256x64(prod.dw0, prod.dw1, prod.dw2, prod.dw3, r)
            assertEquals(U256(x0, x1, x2, x3), recon, "round-trip y=${y0.toULong()}")
        }
    }



    private val dividends = listOf(
        U256(0L, 0L, 0L, 0L),
        U256(12345L, 0L, 0L, 0L),
        U256(max, 0L, 0L, 0L),
        U256(0x0123_4567_89AB_CDEFL, 0xCAFEL, 0L, 0L),
        U256(max, max, 0L, 0L),
        U256(0x1111_2222_3333_4444L, 0x5555_6666_7777_8888L, 0xABCDL, 0L),
        U256(max, max, max, 0L),
        U256(max, max, max, max),
        U256(0x0123_4567_89AB_CDEFL, 0x89AB_CDEF_0123_4567uL.toLong(),
            0xFEDC_BA98_7654_3210uL.toLong(), 0x0011_2233_4455_6677L),
        U256(1L, 0L, 0L, 1L),
    )

    private val divisors = longArrayOf(
        1L, 2L, 3L, 7L, 100L, 1024L,
        65521L, 0xFFFFL,
        0x1_0000L, 1_000_003L, 0xFFFF_FFFBL,
        1L shl 40,
        0x1_0000_0007L,
        0x8000_0000_0000_0001uL.toLong(),
        -1L, // 2^64 - 1
        7_237_005_577_332_262_213L, // 63-bit prime
    )

    @Test
    fun divRem_matchesBigInteger_acrossAllBranches() {
        for (x in dividends) {
            val bx = big256(x)
            for (y in divisors) {
                val by = ubig(y)
                // Use / and % (BigInt.divRem mishandles a zero dividend).
                val r = divRem_q256r64_256x64(x.dw0, x.dw1, x.dw2, x.dw3, y)
                assertEquals((bx / by).toString(),
                    big256(r.quotDw0, r.quotDw1, r.quotDw2, r.quotDw3).toString(), "quot $bx / $by")
                assertEquals((bx % by).toString(), ubig(r.remDw0).toString(), "rem $bx % $by")
            }
        }
    }

    @Test
    fun divisionByZeroTraps() {
        assertFailsWith<IllegalStateException> {
            divRem_q256r64_256x64(1L, 2L, 3L, 4L, 0L)
        }
    }
}
