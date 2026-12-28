// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import com.decimal128.kotlin.internal.core.div_256_pow10_q128res
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Validates divPow10_q128res_192_recipmul (the 3x3 narrowed kernel: x/10^k when
// A = x>>(k-1) < 2^191, pow10 1..77 -> 128-bit quotient;
// DivPow10RecipMul192WorkOrder.md) against the BigInt oracle AND -- PRIMARY --
// against the 4x4 divPow10_q128res_256_recipmul (must be bit-identical). Domain:
// x < 2^256, q < 2^128, AND the 3x3 gate A < 2^191 (x < 2^(190+k)).
class TestDivPow10RecipMul192 {

    private val two191 = BigInt.ONE shl 191

    private fun expectedResidue(r: BigInt, pow: BigInt): Int {
        if (r.compareTo(BigInt.ZERO) == 0) return RESIDUE_EXACT
        val c = (r shl 1).compareTo(pow)
        return if (c < 0) RESIDUE_LT_HALF else if (c == 0) RESIDUE_HALF else RESIDUE_GT_HALF
    }

    private fun aFits191(x: BigInt, k: Int): Boolean = (x shr (k - 1)).compareTo(two191) < 0

    private fun check(x: BigInt, k: Int) {
        val limbs = limbsOf(x)
        val pow = ten(k)
        val g = divPow10_q128res_192_recipmul(limbs[0], limbs[1], limbs[2], limbs[3], k)
        assertEquals((x / pow).toString(), big128(g.quotDw0, g.quotDw1).toString(), "quot 10^$k x=$x")
        assertEquals(expectedResidue(x % pow, pow), g.residue, "residue 10^$k x=$x")
        // PRIMARY: bit-identical to the 4x4 256-kernel.
        val g256 = divPow10_q128res_256_recipmul(limbs[0], limbs[1], limbs[2], limbs[3], k)
        assertTrue(
            g.quotDw0 == g256.quotDw0 && g.quotDw1 == g256.quotDw1 && g.residue == g256.residue,
            "3x3 != 4x4 10^$k x=$x"
        )
    }

    // xCap = min(2^256-1, 10^k*2^128-1, 2^(190+k)-1).
    private fun xCap(powK: BigInt, k: Int): BigInt {
        val one = BigInt.ONE
        var cap = M256MASK
        val byQuot = powK * M128 - one
        if (byQuot.compareTo(cap) < 0) cap = byQuot
        val byA = (BigInt.ONE shl (190 + k)) - one
        if (byA.compareTo(cap) < 0) cap = byA
        return cap
    }

    @Test
    fun recipmul192_boundaryVectorsAllK() {
        val one = BigInt.ONE
        for (k in 1..77) {
            val powK = ten(k)
            val half = powK shr 1
            val cap = xCap(powK, k)
            val maxQ = cap / powK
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
                    if (x.compareTo(cap) > 0 || !aFits191(x, k)) continue
                    check(x, k)
                }
            }
        }
    }

    @Test
    fun recipmul192_randomSweepAllK() {
        var smState = 0x0192_0192_0192_0192uL.toLong()
        fun smNext(): Long {
            smState += 0x9E37_79B9_7F4A_7C15uL.toLong()
            var z = smState
            z = (z xor (z ushr 30)) * 0xBF58_476D_1CE4_E5B9uL.toLong()
            z = (z xor (z ushr 27)) * 0x94D0_49BB_1331_11EBuL.toLong()
            return z xor (z ushr 31)
        }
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
            val cap = xCap(powK, k)
            val maxQexcl = cap / powK + one
            val capIncl = cap + one
            repeat(1500) {
                // (a) q*10^k + r: hits every residue, respects all bounds.
                val q = randBelow(maxQexcl)
                val r = randBelow(powK)
                val xa = q * powK + r
                if (xa.compareTo(cap) <= 0 && aFits191(xa, k)) check(xa, k)
                // (b) a uniform x in [0, xCap] (A near 2^191 for large k).
                val xb = randBelow(capIncl)
                if (aFits191(xb, k)) check(xb, k)
            }
        }
    }

    private var dState = 0L

    private fun dNext(): Long {
        dState += 0x9E37_79B9_7F4A_7C15uL.toLong()
        var z = dState
        z = (z xor (z ushr 30)) * 0xBF58_476D_1CE4_E5B9uL.toLong()
        z = (z xor (z ushr 27)) * 0x94D0_49BB_1331_11EBuL.toLong()
        return z xor (z ushr 31)
    }

    private fun dRandBelow(bound: BigInt): BigInt {
        var v = BigInt.ZERO
        for (w in 0 until 4) {
            v = (v shl 64) + ubig(dNext())
        }
        return v % bound
    }

    @Test
    fun dispatch_gateEquivalence() {
        dState = 0x0DE7_0DE7_0DE7_0DE7L
        val two256 = BigInt.ONE shl 256
        var checked = 0
        for (k in 1..77) {
            repeat(500) {
                val x = dRandBelow(two256)
                val l = limbsOf(x)
                val bl = bitLen_int_256(l[0], l[1], l[2], l[3])
                assertEquals(aFits191(x, k), bl <= 190 + k, "gate mismatch k=$k x=$x")
                checked += 1
            }
        }
        assertTrue(checked > 0)
    }

    @Test
    fun dispatch_correctBothBranches() {
        dState = 0x0C0F_FEE0_C0FF_EE00L
        val one = BigInt.ONE
        val two128 = BigInt.ONE shl 128
        val two256m1 = (BigInt.ONE shl 256) - one
        var took192 = 0
        var took256 = 0
        for (k in 1..77) {
            val powK = ten(k)
            var maxQ = two128 - one
            val maxQByX = two256m1 / powK
            if (maxQByX.compareTo(maxQ) < 0) maxQ = maxQByX
            val maxQexcl = maxQ + one
            repeat(400) {
                val q = dRandBelow(maxQexcl)
                val r = dRandBelow(powK)
                val x = q * powK + r
                if (x.compareTo(two128) < 0 || x.compareTo(two256m1) > 0) return@repeat   // x.hi != 0, < 2^256
                val l = limbsOf(x)
                val g = div_256_pow10_q128res(U256(l[0], l[1], l[2], l[3]), k)
                assertEquals(q, big128(g.quotDw0, g.quotDw1), "dispatch quot 10^$k x=$x")
                assertEquals(expectedResidue(r, powK), g.residue, "dispatch residue 10^$k x=$x")
                if (aFits191(x, k)) took192 += 1 else took256 += 1
            }
        }
        assertTrue(took192 > 0 && took256 > 0)   // both branches genuinely exercised
    }
}
