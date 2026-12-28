// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

class TestU128StripTrailingZeroDigits {

    private class TC(
        val name: String,
        val cStr: String,          // U128 input as a decimal string
        val maxToStrip: Int,
        val expectedStrippedStr: String,
        val expectedStripCount: Int,
    )

    private val tcs = arrayOf(
        // Move a case to the top to debug it easily.
        // --- no trailing zeros: nothing to strip ------------------------------
        TC("one_noZeros", "1", 10, "1", 0),
        TC("odd_noZeros", "12345", 10, "12345", 0),

        // --- maxToStrip = 0 short-circuit -------------------------------------
        TC("budgetZero_evenWithZeros", "1000", 0, "1000", 0),

        // --- single-digit strips (< chunk boundary) ---------------------------
        TC("strip1", "10", 5, "1", 1),
        TC("strip3", "123000", 5, "123", 3),

        // --- budget limits the strip count below available --------------------
        TC("budgetCapsBelowAvailable", "1000000", 2, "10000", 2),

        // --- exactly chunk-sized strip (14 digits) ----------------------------
        TC("strip14_exact", "1" + "0".repeat(14), 14, "1", 14),

        // --- more than one chunk: loops twice ---------------------------------
        TC("strip28_twoFullChunks", "7" + "0".repeat(28), 30, "7", 28),

        // --- rem != 0 path: chunk=14 tried but residue forces tail call -------
        // Trailing zeros = 5, but stripped128's low 64 bits have many factors of 2,
        // so ntzBits >= 14. divRemPow10(14) gives rem != 0 (residue has nonzero digits
        // above the 5 trailing zeros). u64StripTrailingZeroDigits must finish the job.
        TC("remNonzero_tailStrips5", "12345" + "0".repeat(5), 20, "12345", 5),

        // --- budget exhausted exactly inside a chunk --------------------------
        TC("budgetExactlyInsideChunk", "1" + "0".repeat(20), 7, "1" + "0".repeat(13), 7),

        // --- U128-sized values (> UInt64.max) ---------------------------------
        // 10^20 = 100_000_000_000_000_000_000, well above UInt64.max (~1.8e19).
        TC("above_u64_strip20", "1" + "0".repeat(20), 25, "1", 20),

        // 10^38, near the top of U128 range.
        TC("near_u128_max_strip38", "1" + "0".repeat(38), 38, "1", 38),

        // U128 value with leading nonzero digits and many trailing zeros.
        TC("above_u64_mixed", "987654321" + "0".repeat(25), 30, "987654321", 25),
    )

    private fun u128(s: String): U128 {
        val limbs = limbsOf(BigInt.from(s))
        return U128(limbs[0], limbs[1])
    }

    @Test
    fun testCase() {
        for (tc in tcs) {
            val c = u128(tc.cStr)
            val expectedStripped = u128(tc.expectedStrippedStr)
            val ss = strip_s128sc_128(c.dw0, c.dw1, tc.maxToStrip)
            assertEquals(expectedStripped, U128(ss.strippedDw0, ss.strippedDw1), "stripped mismatch: ${tc.name}")
            assertEquals(tc.expectedStripCount, ss.stripCount, "stripCount mismatch: ${tc.name}")
        }
    }

    /// Reference strip: trailing zeros removed up to the cap.
    private fun check(c: BigInt, maxToStrip: Int) {
        var v = c
        var count = 0
        val ten = ten(1)
        while (count < maxToStrip && v.compareTo(BigInt.ZERO) != 0 && (v % ten).compareTo(BigInt.ZERO) == 0) {
            v /= ten
            count += 1
        }
        val limbs = limbsOf(c)
        val r = strip_s128sc_128(limbs[0], limbs[1], maxToStrip)
        assertEquals(v, big128(r.strippedDw0, r.strippedDw1), "stripped $c max=$maxToStrip")
        assertEquals(count, r.stripCount, "count $c max=$maxToStrip")
    }

    @Test
    fun strip_acrossDigitsAndCaps() {
        val leaders = longArrayOf(1L, 7L, 123L, 99_999L, 1_000_000_007L)
        val zeros = intArrayOf(0, 1, 2, 5, 13, 20, 30, 36)
        val caps = intArrayOf(0, 1, 3, 8, 13, 20, 40)
        for (d in leaders) {
            for (k in zeros) {
                val c = BigInt.from(d) * ten(k)
                if (c.compareTo(BigInt.ZERO) == 0 || c.compareTo(M128) >= 0) continue   // nonzero, fits 128 bits
                for (cap in caps) {
                    check(c, cap)
                }
            }
        }
    }

    @Test
    fun strip_maxMagnitudeNoTrailingZero() {
        // 2^128 - 1 ends in ...455 (no trailing zero): nothing stripped.
        check(M128 - BigInt.ONE, 40)
    }
}
