// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals

// U128 vocabulary conformance cross-checked against the BigInt oracle. In
// commonTest, so the exhaustive grid runs on JVM and Native alike.
class TestU128Arith {

    private val limbs = longArrayOf(
        0L, 1L, 2L, -1L, Long.MIN_VALUE, 0x7FFF_FFFF_FFFF_FFFFL,
        0x0123_4567_89AB_CDEFL, 0xDEAD_BEEF_CAFE_BABEuL.toLong()
    )

    private fun samples(): List<U128> {
        val out = ArrayList<U128>()
        for (hi in limbs) {
            for (lo in limbs) {
                out.add(U128(lo, hi))
            }
        }
        return out
    }

    @Test
    fun add_sub_mul_wrapMod2pow128() {
        for (x in samples()) {
            for (y in samples()) {
                val bx = big128(x)
                val by = big128(y)
                assertEquals(low128(bx + by).toString(),
                    big128(add_128_128x128(x.dw0, x.dw1, y.dw0, y.dw1)).toString())
                assertEquals(low128(bx - by).toString(),
                    big128(sub_128_128x128(x.dw0, x.dw1, y.dw0, y.dw1)).toString())
                assertEquals(low128(bx * by).toString(),
                    big128(mul_128_128x128(x.dw0, x.dw1, y.dw0, y.dw1)).toString())
            }
        }
    }

    @Test
    fun bitwise_perLimb() {
        for (x in samples()) {
            for (y in samples()) {
                val bx = big128(x)
                val by = big128(y)
                assertEquals((bx and by).toString(),
                    big128(and_128_128x128(x.dw0, x.dw1, y.dw0, y.dw1)).toString())
                assertEquals((bx or by).toString(),
                    big128(or_128_128x128(x.dw0, x.dw1, y.dw0, y.dw1)).toString())
            }
            assertEquals((M128_MASK xor big128(x)).toString(),
                big128(not_128_128(x.dw0, x.dw1)).toString())
        }
    }

    @Test
    fun shifts_acrossAllBoundaries() {
        val counts = intArrayOf(0, 1, 7, 31, 63, 64, 65, 100, 127)
        for (x in samples()) {
            val bx = big128(x)
            for (n in counts) {
                assertEquals(low128(bx shl n).toString(),
                    big128(shl_128_128(x.dw0, x.dw1, n)).toString(), "shl $n")
                assertEquals((bx shr n).toString(),
                    big128(shr_128_128(x.dw0, x.dw1, n)).toString(), "shr $n")
            }
        }
    }

    @Test
    fun cmp_isUnsignedMinusOneZeroPlusOne() {
        for (x in samples()) {
            for (y in samples()) {
                assertEquals(sgn(big128(x).compareTo(big128(y))),
                    cmp_int_128x128(x.dw0, x.dw1, y.dw0, y.dw1))
            }
        }
    }

    @Test
    fun mul64x64_isExactFullWidth() {
        for (a in limbs) {
            for (b in limbs) {
                assertEquals((ubig(a) * ubig(b)).toString(), big128(mul_128_64x64(a, b)).toString())
            }
        }
    }

    @Test
    fun subAbs_absoluteDifferenceAndSwapFlag() {
        for (x in samples()) {
            for (y in samples()) {
                val d = subAbs_d128swap_128x128(x.dw0, x.dw1, y.dw0, y.dw1)
                assertEquals((big128(x) - big128(y)).abs().toString(),
                    big128(d.diffDw0, d.diffDw1).toString())
                assertEquals(big128(y) > big128(x), d.swap)
            }
        }
    }

    @Test
    fun isZero_fromLoHi() {
        assertTrue(isZero_bool_128(0L, 0L))
        assertFalse(isZero_bool_128(1L, 0L))
        assertFalse(isZero_bool_128(0L, 1L))
        val v = fromLoHi_128_64x64(0xAAAAL, 0xBBBBL)
        assertEquals(0xAAAAL, v.dw0)
        assertEquals(0xBBBBL, v.dw1)
    }
}
