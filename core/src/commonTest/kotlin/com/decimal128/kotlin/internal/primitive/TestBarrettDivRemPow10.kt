// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TestBarrettDivRemPow10 {

    private class TC(val name: String, val x: String, val pow10: Int, val expectedQ: String, val expectedR: Long)

    private val cases = arrayOf(
        // ---- pow10 = 1 ----
        TC("pow10=1, x=0", "0", 1, "0", 0L),
        TC("pow10=1, x=10 (exact)", "10", 1, "1", 0L),
        TC("pow10=1, x=27", "27", 1, "2", 7L),
        TC("pow10=1, x=9 (less than divisor)", "9", 1, "0", 9L),
        TC("pow10=1, x=UInt64.max", "18446744073709551615", 1, "1844674407370955161", 5L),

        // ---- pow10 = 2..4 (small powers, 64-bit kernel) ----
        TC("pow10=2, x=12345", "12345", 2, "123", 45L),
        TC("pow10=3, x=1234567890", "1234567890", 3, "1234567", 890L),
        TC("pow10=4, x=99999 (exact-1)", "99999", 4, "9", 9999L),

        // ---- pow10 = 4 boundary (last "small pow5" kernel) ----
        TC("pow10=4, x=2^128-1 (exercises 54_172 kernel)", "340282366920938463463374607431768211455", 4, "34028236692093846346337460743176821", 1455L),
        TC("pow10=4, x=2^192-1 (exercises 54_226 kernel)", "6277101735386680763835789423207666416102355444464034512895", 4, "627710173538668076383578942320766641610235544446403451", 2895L),
        TC("pow10=4, x=10^77-1 (max 77-digit value, exercises 54_256 kernel)", "99999999999999999999999999999999999999999999999999999999999999999999999999999", 4, "9999999999999999999999999999999999999999999999999999999999999999999999999", 9999L),

        // ---- pow10 = 5..13 (larger powers, 32-bit chunk kernels) ----
        TC("pow10=5, x=10^10 (exact)", "10000000000", 5, "100000", 0L),
        TC("pow10=6, x=10^12+1", "1000000000001", 6, "1000000", 1L),
        TC("pow10=7, x=10^15-1", "999999999999999", 7, "99999999", 9999999L),
        TC("pow10=10, x=10^20", "100000000000000000000", 10, "10000000000", 0L),
        TC("pow10=13, x=10^26 (exact)", "100000000000000000000000000", 13, "10000000000000", 0L),

        // ---- Larger dividends ----
        TC("pow10=10, x=2^128", "340282366920938463463374607431768211456", 10, "34028236692093846346337460743", 1768211456L),
        TC("pow10=10, x=2^192-1 (exercises 32_192 kernel)", "6277101735386680763835789423207666416102355444464034512895", 10, "627710173538668076383578942320766641610235544446", 4034512895L),
        TC("pow10=10, x=10^77-1 (max 77-digit value, exercises 54_256 kernel)", "9999999999_9999999999_9999999999_9999999999_9999999999_9999999999_9999999999_9999999", 10, "9999999999999999999999999999999999999999999999999999999999999999999", 9999999999L),
        TC("pow10=13, x=10^77-1 (max 77-digit value, exercises 54_256 kernel)", "9999999999_9999999999_9999999999_9999999999_9999999999_9999999999_9999999999_9999999", 13, "9999999999999999999999999999999999999999999999999999999999999999", 9999999999999L),

        // ---- bitLen boundaries ----
        TC("pow10=5, x=2^64 (just over 64-bit boundary)", "18446744073709551616", 5, "184467440737095", 51616L),
        TC("pow10=5, x=2^128 (just over 128-bit boundary)", "340282366920938463463374607431768211456", 5, "3402823669209384634633746074317682", 11456L),
        TC("pow10=5, x=2^192 (just over 192-bit boundary)", "6277101735386680763835789423207666416102355444464034512896", 5, "62771017353866807638357894232076664161023554444640345", 12896L),
    )

    @Test
    fun barrettDivPow10() {
        for (tc in cases) {
            val x = U256.from(tc.x)
            val expectedQ = U256.from(tc.expectedQ)

            val qr = divPow10_q256r64_256_barrett(x.dw0, x.dw1, x.dw2, x.dw3, tc.pow10)
            val q = U256(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3)
            val r = qr.remDw0

            assertEquals(expectedQ, q, "quotient mismatch for ${tc.name}")
            assertEquals(tc.expectedR, r, "remainder mismatch for ${tc.name}")

            // Round-trip: q * 10^pow10 + r == x
            val pow10Value = pow10_128_dw0(tc.pow10)
            val product = mul_256_256x64(q.dw0, q.dw1, q.dw2, q.dw3, pow10Value)
            val reconstructed = add_256_256x64(product.dw0, product.dw1, product.dw2, product.dw3, r)
            assertEquals(x, reconstructed, "round-trip failed for ${tc.name}")
        }
    }

    @Test
    fun barrettDivPow10_randomized() {
        val rng = Random.Default
        repeat(1_000) {
            val x = U256(rng.nextLong(), rng.nextLong(), rng.nextLong(), rng.nextLong())
            val pow10 = 1 + rng.nextInt(13)

            val qr = divPow10_q256r64_256_barrett(x.dw0, x.dw1, x.dw2, x.dw3, pow10)
            val q = U256(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3)
            val r = qr.remDw0

            val pow10Value = pow10_128_dw0(pow10)
            assertTrue(r.toULong() < pow10Value.toULong(), "remainder out of range")

            val product = mul_256_256x64(q.dw0, q.dw1, q.dw2, q.dw3, pow10Value)
            val reconstructed = add_256_256x64(product.dw0, product.dw1, product.dw2, product.dw3, r)
            assertEquals(x, reconstructed, "random round-trip failed: x=$x, pow10=$pow10")
        }
    }

    // MARK: - 64-bit Barrett step and the 128-bit divide

    private val max = -1L

    private val dw64 = longArrayOf(
        0L, 1L, 9L, 10L, 99L, max, Long.MIN_VALUE,
        0x0123_4567_89AB_CDEFL, 1_000_000_000_000_000_000L
    )

    private val x128 = arrayOf(
        longArrayOf(0L, 0L), longArrayOf(1L, 0L), longArrayOf(9L, 0L), longArrayOf(10L, 0L),
        longArrayOf(max, 0L), longArrayOf(max, max),
        longArrayOf(0x0123_4567_89AB_CDEFL, 0x0000_0000_DEAD_BEEFL),
        longArrayOf(max, 0x0000_FFFF_FFFF_FFFFL)
    )

    @Test
    fun barrettStep_matchesUnsignedDivRem() {
        for (i in 1..13) {
            val denom = pow5_64(i)
            val mu = BARRETT_POW5_MU[i]
            for (dw in dw64) {
                val r = divRem_q64r64_64x64x64_mu_barrettStep(dw, denom, mu)
                assertEquals(udiv_64_64x64(dw, denom), r.quotDw0, "q 5^$i")
                assertEquals(urem_64_64x64(dw, denom), r.remDw0, "r 5^$i")
            }
        }
    }

    @Test
    fun barrettPow10_exactQuotientAndRemainder() {
        for (x in x128) {
            val bx = big128(x[0], x[1])
            for (p in 1..13) {
                val pow = ten(p)
                val r = divPow10_q128r64_128_barrett(x[0], x[1], p)
                assertEquals((bx / pow).toString(), big128(r.quotDw0, r.quotDw1).toString(), "q 10^$p")
                assertEquals((bx % pow).toString(), ubig(r.remDw0).toString(), "r 10^$p")
            }
        }
    }
}
