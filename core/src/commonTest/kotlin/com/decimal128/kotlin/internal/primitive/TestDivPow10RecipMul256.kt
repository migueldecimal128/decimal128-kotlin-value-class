// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

// Validates divPow10_q128res_256_recipmul (256-bit dividend / coefficient > 128
// bits -> 128-bit quotient, pow10 1..77; PrimitiveLayer.md D47) against the
// BigInt oracle (commonTest: JVM + Native + WasmJs): per-k boundary vectors
// hitting the EXACT/HALF/GT residue transitions exactly (top-of-range is the
// worst case for reciprocal exactness) plus a deterministic random sweep over
// all k. The 256-path constraint is q = x/10^k < 2^128 with x < 2^256.
class TestDivPow10RecipMul256 {

    private fun expectedResidue(r: BigInt, pow: BigInt): Int {
        if (r.compareTo(BigInt.ZERO) == 0) return RESIDUE_EXACT
        val c = (r shl 1).compareTo(pow)
        return if (c < 0) RESIDUE_LT_HALF else if (c == 0) RESIDUE_HALF else RESIDUE_GT_HALF
    }

    // x must be < 2^256 with x/10^k < 2^128.
    private fun check(x: BigInt, k: Int) {
        val limbs = limbsOf(x)
        val pow = ten(k)
        val g = divPow10_q128res_256_recipmul(limbs[0], limbs[1], limbs[2], limbs[3], k)
        assertEquals((x / pow).toString(), big128(g.quotDw0, g.quotDw1).toString(), "quot 10^$k x=$x")
        assertEquals(expectedResidue(x % pow, pow), g.residue, "residue 10^$k x=$x")
    }

    // maxQ = min(2^128 - 1, (2^256 - 1) / 10^k): the largest quotient keeping
    // x < 2^256 and < 2^128.
    private fun maxQ(powK: BigInt): BigInt {
        val byX = M256MASK / powK
        return if (byX.compareTo(M128_MASK) < 0) byX else M128_MASK
    }

    @Test
    fun recipmul256_boundaryVectorsAllK() {
        val one = BigInt.ONE
        for (k in 1..77) {
            val powK = ten(k)
            val half = powK shr 1
            val maxQ = maxQ(powK)
            val ms = listOf(
                BigInt.ZERO, one, BigInt.from(2L), BigInt.from(3L),
                maxQ shr 1, maxQ - one, maxQ
            )
            for (m in ms) {
                if (m.compareTo(BigInt.ZERO) < 0 || m.compareTo(maxQ) > 0) continue
                val base = m * powK
                val offsets = listOf(
                    BigInt.ZERO, one, half - one, half, half + one, powK - one
                )
                for (off in offsets) {
                    val x = base + off
                    if (x.compareTo(M256) >= 0) continue // keep x < 2^256
                    check(x, k)
                }
            }
        }
    }

    @Test
    fun recipmul256_randomSweepAllK() {
        var smState = 0x0F1E_2D3C_4B5A_6987uL.toLong()
        fun smNext(): Long {
            smState += 0x9E37_79B9_7F4A_7C15uL.toLong()
            var z = smState
            z = (z xor (z ushr 30)) * 0xBF58_476D_1CE4_E5B9uL.toLong()
            z = (z xor (z ushr 27)) * 0x94D0_49BB_1331_11EBuL.toLong()
            return z xor (z ushr 31)
        }
        // 256 random bits reduced mod `bound`.
        fun randBelow(bound: BigInt): BigInt {
            var v = BigInt.ZERO
            for (w in 0 until 4) {
                v = (v shl 64) + ubig(smNext())
            }
            return v % bound
        }
        val one = BigInt.ONE
        for (k in 1..77) {
            val powK = ten(k)
            val maxQexcl = maxQ(powK) + one
            // xHiK = min(2^256 - 1, 10^k * 2^128 - 1)
            var xHiK = powK * M128 - one
            if (xHiK.compareTo(M256MASK) > 0) xHiK = M256MASK
            val xHiKincl = xHiK + one
            repeat(1500) {
                // (a) q*10^k + r: hits every residue, q < 2^128 by construction.
                val q = randBelow(maxQexcl)
                val r = randBelow(powK)
                val xa = q * powK + r
                if (xa.compareTo(M256) < 0) check(xa, k)
                // (b) a uniform full-range x (exercises hi != 0, the 256-path).
                check(randBelow(xHiKincl), k)
            }
        }
    }
}
