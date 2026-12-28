// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// u256DivRem128: 256-bit dividend by a 128-bit divisor. Each case checks the
// remainder is below the divisor and the round-trip q * y + r == x. The table
// spans y within 64 bits, x and y both within 128 bits, the Knuth D path
// (y > 2^64, x > 2^128) with messy bit patterns, exact cases, and the
// bitLenDelta = 1 boundary.
class TestU256Div {

    private class TC(val name: String, val x: U256, val y: U128)

    private val cases = arrayOf(
        TC("y in 64 bits, small", U256(0xdeadbeefcafebabeuL.toLong(), 0x12345678uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0xf4243uL.toLong(), 0x0uL.toLong())),
        TC("y=1 (identity)", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0x1uL.toLong(), 0x0uL.toLong())),
        TC("y=UInt64.max, x=max256", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0xffffffffffffffffuL.toLong(), 0x0uL.toLong())),
        TC("x<y, both 128-bit", U256(0x23456789abcdef01uL.toLong(), 0x1uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x0uL.toLong(), 0x2uL.toLong())),
        TC("x=y, both 128-bit", U256(0x123456789abcdef0uL.toLong(), 0xdeadbeefcafebabeuL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x123456789abcdef0uL.toLong(), 0xdeadbeefcafebabeuL.toLong())),
        TC("x>y, both 128-bit, exact", U256(0x0uL.toLong(), 0x5uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x0uL.toLong(), 0x1uL.toLong())),
        TC("x>y, both 128-bit, with remainder", U256(0x7uL.toLong(), 0x100uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x0uL.toLong(), 0x1uL.toLong())),
        TC("x=2^128-1, y=2^65", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x0uL.toLong(), 0x2uL.toLong())),
        TC("x=2^128-1, y=2^128-1", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong())),
        TC("knuth y=2^65, x=2^200", U256(0x0uL.toLong(), 0x0uL.toLong(), 0x100uL.toLong(), 0x0uL.toLong()), U128(0x0uL.toLong(), 0x2uL.toLong())),
        TC("knuth y=2^65+1, x=max256", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0x1uL.toLong(), 0x2uL.toLong())),
        TC("knuth y=2^96-1, x=max256", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0xffffffffffffffffuL.toLong(), 0xffffffffuL.toLong())),
        TC("knuth y=2^96, x=max256 (boundary n=3 vs n=4)", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0x0uL.toLong(), 0x100000000uL.toLong())),
        TC("knuth y=2^96+1, x=max256 (just over n=4 boundary)", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0x1uL.toLong(), 0x100000000uL.toLong())),
        TC("knuth y=2^127 (top bit only), x=max256", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0x0uL.toLong(), 0x8000000000000000uL.toLong())),
        TC("knuth y=UInt128.max, x=max256", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong())),
        TC("knuth y=UInt128.max-1, x=max256", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0xfffffffffffffffeuL.toLong(), 0xffffffffffffffffuL.toLong())),
        TC("knuth messy n=3", U256(0xfedcba987654321uL.toLong(), 0xfedcba9876543210uL.toLong(), 0x123456789abcdef0uL.toLong(), 0xdeadbeefcafebabeuL.toLong()), U128(0x9e3779b97f4a7c15uL.toLong(), 0x100000001uL.toLong())),
        TC("knuth messy n=4", U256(0x6666777788889999uL.toLong(), 0x2222333344445555uL.toLong(), 0xeeeeffff00001111uL.toLong(), 0xaaaabbbbccccdddduL.toLong()), U128(0x9e3779b97f4a7c15uL.toLong(), 0xdeadbeefcafebabeuL.toLong())),
        TC("knuth y=2^96+3, x=y*7", U256(0x15uL.toLong(), 0x0uL.toLong(), 0x7uL.toLong(), 0x0uL.toLong()), U128(0x3uL.toLong(), 0x100000000uL.toLong())),
        TC("knuth y=10^20, x=y*10", U256(0x35c9adc5dea00000uL.toLong(), 0x36uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x6bc75e2d63100000uL.toLong(), 0x5uL.toLong())),
        TC("knuth y=10^25, x=y*7 (exact)", U256(0x9a8c08fa06000000uL.toLong(), 0x39e713uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong()), U128(0x161401484a000000uL.toLong(), 0x84595uL.toLong())),
        TC("knuth bitLenDelta=1, n=3", U256(0xffffffffffffffffuL.toLong(), 0xffffffffffffffffuL.toLong(), 0x1uL.toLong(), 0x0uL.toLong()), U128(0x8000000000000000uL.toLong(), 0x100000000uL.toLong())),
        TC("knuth bitLenDelta=1, n=4", U256(0x0uL.toLong(), 0x0uL.toLong(), 0x0uL.toLong(), 0xffffffffffffffffuL.toLong()), U128(0x0uL.toLong(), 0x8000000000000000uL.toLong())),
    )

    private fun below(r: U128, y: U128): Boolean =
        (r.dw1.toULong() < y.dw1.toULong()) || ((r.dw1 == y.dw1) && (r.dw0.toULong() < y.dw0.toULong()))

    private fun check(x: U256, y: U128, label: String) {
        val qr = u256DivRem128(x, y)
        val r = U128(qr.remDw0, qr.remDw1)
        // Remainder strictly less than divisor.
        assertTrue(below(r, y), "remainder >= divisor for $label")
        // Round-trip invariant: q * y + r == x.
        val product = mul_256_256x128(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, y.dw0, y.dw1)
        val reconstructed = add_256_256x128(product.dw0, product.dw1, product.dw2, product.dw3, r.dw0, r.dw1)
        assertEquals(x, reconstructed, "round-trip failed for $label")
    }

    @Test
    fun testCase() {
        for (tc in cases) check(tc.x, tc.y, tc.name)
    }

    @Test
    fun divRem128_randomized() {
        val rng = Random.Default
        repeat(2_000) {
            val x = U256(rng.nextLong(), rng.nextLong(), rng.nextLong(), rng.nextLong())
            // Random y in (1, U128.max]; force at least 2.
            var y = U128(rng.nextLong(), rng.nextLong())
            if (y.dw1 == 0L && y.dw0.toULong() < 2uL) y = U128(2L, 0L)
            check(x, y, "random x=$x y=$y")
        }
    }
}
