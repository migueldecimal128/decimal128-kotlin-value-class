// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

// Random tests use a fixed seed for reproducibility; randomized256 also
// exercises U256.from.
class TestCalcBitLenDigitLen {

    private fun limb(v: BigInt, i: Int): Long = limbsOf(v)[i]

    @Test
    fun testCases() {
        assertEquals(1, digitLen_int_128(1L, 0L))
        val p38 = ten(38)
        val below = p38 - BigInt.ONE
        assertEquals(38, digitLen_int_128(limb(below, 0), limb(below, 1)))
        assertEquals(39, digitLen_int_128(limb(p38, 0), limb(p38, 1)))
        val above = p38 + BigInt.ONE
        assertEquals(39, digitLen_int_128(limb(above, 0), limb(above, 1)))
    }

    @Test
    fun boundarySweep128() {
        assertEquals(0, digitLen_int_128(0L, 0L))
        assertEquals(39, digitLen_int_128(-1L, -1L)) // u128 max

        var p = BigInt.ONE
        for (k in 0..38) {
            val pm1 = p - BigInt.ONE
            val pp1 = p + BigInt.ONE
            assertEquals(k, digitLen_int_128(limb(pm1, 0), limb(pm1, 1)), "10^$k - 1")
            assertEquals(k + 1, digitLen_int_128(limb(p, 0), limb(p, 1)), "10^$k")
            assertEquals(k + 1, digitLen_int_128(limb(pp1, 0), limb(pp1, 1)), "10^$k + 1")
            p *= ten(1)
        }
    }

    @Test
    fun boundarySweep256() {
        assertEquals(0, digitLen_int_256(0L, 0L, 0L, 0L))
        assertEquals(78, digitLen_int_256(-1L, -1L, -1L, -1L)) // u256 max
        assertEquals(39, digitLen_int_256(0L, 0L, 1L, 0L))     // bitLen 129, max(_,39) clamp

        var p = BigInt.ONE
        for (k in 0..77) {
            val pm1 = limbsOf(p - BigInt.ONE)
            val pk = limbsOf(p)
            val pp1 = limbsOf(p + BigInt.ONE)
            assertEquals(k, digitLen_int_256(pm1[0], pm1[1], pm1[2], pm1[3]), "10^$k - 1")
            assertEquals(k + 1, digitLen_int_256(pk[0], pk[1], pk[2], pk[3]), "10^$k")
            assertEquals(k + 1, digitLen_int_256(pp1[0], pp1[1], pp1[2], pp1[3]), "10^$k + 1")
            p *= ten(1)
        }
    }

    @Test
    fun randomized128() {
        val rng = Random(0x1234_5678L)
        repeat(10_000) {
            val bitLen = 1 + rng.nextInt(128)
            val full = (ubig(rng.nextLong()) shl 64) + ubig(rng.nextLong())
            val x = full shr (128 - bitLen)
            val expected = if (x.compareTo(BigInt.ZERO) == 0) 0 else x.toString().length
            assertEquals(expected, digitLen_int_128(limb(x, 0), limb(x, 1)), "x=$x")
        }
    }

    @Test
    fun randomized256() {
        val rng = Random(0x9ABC_DEF0L)
        repeat(2_000) {
            val digitLen = 1 + rng.nextInt(77)
            val s = StringBuilder()
            s.append('1' + rng.nextInt(9))
            for (d in 1 until digitLen) {
                s.append('0' + rng.nextInt(10))
            }
            val v = U256.from(s.toString())
            assertEquals(digitLen, digitLen_int_256(v.dw0, v.dw1, v.dw2, v.dw3), "s=$s")
        }
    }

    private fun expectedDigitLen(v: BigInt): Int = if (v.compareTo(BigInt.ZERO) == 0) 0 else v.toString().length

    @Test
    fun bitLen_and_digitLen_128() {
        val limbs = longArrayOf(0L, 1L, -1L, Long.MIN_VALUE, 0x0123_4567_89AB_CDEFL)
        for (hi in limbs) {
            for (lo in limbs) {
                val v = big128(lo, hi)
                assertEquals(v.magnitudeBitLen(), bitLen_int_128(lo, hi), "bitLen $v")
                assertEquals(expectedDigitLen(v), digitLen_int_128(lo, hi), "digitLen $v")
            }
        }
    }

    @Test
    fun bitLen_and_digitLen_256() {
        val m = -1L
        val vals = arrayOf(
            longArrayOf(0L, 0L, 0L, 0L),
            longArrayOf(1L, 0L, 0L, 0L),
            longArrayOf(m, m, 0L, 0L),
            longArrayOf(m, m, m, 0L),
            longArrayOf(m, m, m, m),
            longArrayOf(0x0123_4567_89AB_CDEFL, 0xCAFEL, 0xBEEFL, 0x42L),
            longArrayOf(0L, 0L, 1L, 0L),
            longArrayOf(0L, 0L, 0L, 1L),
        )
        for (x in vals) {
            val v = big256(x[0], x[1], x[2], x[3])
            assertEquals(v.magnitudeBitLen(), bitLen_int_256(x[0], x[1], x[2], x[3]), "bitLen $v")
            assertEquals(expectedDigitLen(v), digitLen_int_256(x[0], x[1], x[2], x[3]), "digitLen $v")
        }
    }
}
