// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

/// Validates divPow10_q128res_128_recipmul (the single-multiply reciprocal
/// kernel for U128 / 10^pow10, pow10 in 1..38) against an independent BigInt
/// divide/mod reference. The reference is the definition of the result, so any
/// disagreement is a kernel (or M/S table) defect. The random sweep is the real
/// exercise of the table: large dividends are the worst case for reciprocal
/// exactness.
class TestDivPow10RecipMul128 {

    private val u128Max = M128 - BigInt.ONE

    /// The defining result: floor quotient plus the residue of the discarded
    /// remainder relative to half an ulp.
    private fun referenceResidue(r: BigInt, tenK: BigInt): Int {
        if (r.compareTo(BigInt.ZERO) == 0) return RESIDUE_EXACT
        val c = r.compareTo(tenK shr 1)   // exact: tenK is even for k >= 1
        return if (c < 0) RESIDUE_LT_HALF else if (c == 0) RESIDUE_HALF else RESIDUE_GT_HALF
    }

    private fun check(x: BigInt, k: Int, label: String) {
        val tenK = ten(k)
        val l = limbsOf(x)
        val got = divPow10_q128res_128_recipmul(l[0], l[1], k)
        assertEquals(x / tenK, big128(got.quotDw0, got.quotDw1), "quotient mismatch [$label] x=$x k=$k")
        assertEquals(referenceResidue(x % tenK, tenK), got.residue, "residue mismatch [$label] x=$x k=$k")
    }

    // MARK: - Explicit edge vectors

    @Test
    fun explicitEdges() {
        // Each residue class at k=1, plus k=0-adjacent magnitudes.
        check(BigInt.ZERO, 1, "zero")
        check(BigInt.from(100L), 2, "exact_100/100")
        check(BigInt.from(102L), 2, "ltHalf_102/100")
        check(BigInt.from(150L), 2, "half_150/100")
        check(BigInt.from(107L), 2, "gtHalf_107/100")
        check(ubig(-1L), 1, "u64max")
        check(u128Max, 1, "u128max/10")
        check(u128Max, 38, "u128max/1e38")
        // Quotient that just spills past 64 bits.
        check(BigInt.ONE shl 70, 3, "2^70/1000")
    }

    // MARK: - Per-k boundary vectors

    /// Around each residue boundary m·10^k + {0, 1, half-1, half, half+1, tenK-1},
    /// for several multipliers m including the largest that keeps x <= U128.max
    /// (wrapping, as in the Swift original: m = 3 exceeds maxM at k = 38).
    @Test
    fun boundariesAllK() {
        for (k in 1..38) {
            val tenK = ten(k)
            val half = tenK shr 1
            val maxM = (u128Max - (tenK - BigInt.ONE)) / tenK
            val ms = listOf(BigInt.ZERO, BigInt.ONE, BigInt.from(2L), BigInt.from(3L), maxM shr 1, maxM - BigInt.ONE, maxM)
            for (m in ms) {
                val base = (m * tenK) % M128
                check(base, k, "exact m=$m")
                check((base + BigInt.ONE) % M128, k, "lt-low m=$m")
                check((base + (half - BigInt.ONE)) % M128, k, "lt-near m=$m")
                check((base + half) % M128, k, "half m=$m")
                check((base + (half + BigInt.ONE)) % M128, k, "gt-near m=$m")
                check((base + (tenK - BigInt.ONE)) % M128, k, "gt-high m=$m")
            }
        }
    }

    // MARK: - Deterministic random sweep

    private var state = 0L

    private fun next(): Long {
        state += 0x9E37_79B9_7F4A_7C15uL.toLong()
        var z = state
        z = (z xor (z ushr 30)) * 0xBF58_476D_1CE4_E5B9uL.toLong()
        z = (z xor (z ushr 27)) * 0x94D0_49BB_1331_11EBuL.toLong()
        return z xor (z ushr 31)
    }

    @Test
    fun randomSweepAllK() {
        state = 0x1234_5678_9ABC_DEF0L
        val perK = 3000
        for (k in 1..38) {
            for (i in 0 until perK) {
                // Vary magnitude: mask to a random bit length so small
                // dividends are covered alongside full-width ones.
                val bits = (next().toULong() % 128uL).toInt() + 1   // 1..128
                val lo = next()
                val hi = next()
                val raw = big128(lo, hi)
                val x = if (bits >= 128) raw else raw and ((BigInt.ONE shl bits) - BigInt.ONE)
                check(x, k, "rand#$i")
            }
        }
    }
}
