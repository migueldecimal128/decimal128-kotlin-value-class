// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
//
// Correctness sweep for the Möller–Granlund reciprocal divides that replaced
// Knuth Algorithm D. The oracle is the independent round-trip identity
// `q*y + r == x` with `0 <= r < y`, which uniquely determines (q, r) — so these
// checks need no reference divider. Covers all three production entry points:
//   - div_256_128_q128r128_mg   (≤128-bit-quotient divide hot path, Alg. 5 ×2)
//   - div_256_128_q256r128_mg   (full-quotient sqrt/D38 path, Alg. 5 loop)
//   - divRem_q256r64_256x64     (33–64-bit divisor arm, Alg. 4 ×4)

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TestU256DivMG {

    private val rng = Random.Default

    private fun ubig(x: Long): BigInt = BigInt.from(x.toULong())
    private fun random128(): BigInt = (ubig(rng.nextLong()) shl 64) + ubig(rng.nextLong())
    private fun u256(v: BigInt): U256 =
        U256(v.toLong(), (v shr 64).toLong(), (v shr 128).toLong(), (v shr 192).toLong())
    private fun u128(v: BigInt): U128 = U128(v.toLong(), (v shr 64).toLong())

    /// Deterministic class-N divide input: scaledNumerator = cx * 10^34 (U256),
    /// divisor = cy (U128), cx, cy ∈ [10^33, 10^34) → ~34-digit quotient (< 2^128)
    /// and cy > 2^96 (the common D128 divide shape).
    private fun makeCase(): Pair<U256, U128> {
        val p1034 = BigInt.from(10).pow(34)
        val lo33 = BigInt.from(10).pow(33)
        val span = p1034 - lo33
        val cx = lo33 + random128() % span
        val cy = lo33 + random128() % span
        return Pair(u256(cx * p1034), u128(cy))
    }

    /// Round-trip oracle: q*y + r == x and r < y (y is 128-bit).
    private fun checkRoundTrip(x: U256, y: U128, q: U256, r: U128, label: String) {
        assertTrue(
            (r.dw1.toULong() < y.dw1.toULong()) ||
                ((r.dw1 == y.dw1) && (r.dw0.toULong() < y.dw0.toULong())),
            "remainder >= divisor ($label)",
        )
        val prod = mul_256_256x128(q.dw0, q.dw1, q.dw2, q.dw3, y.dw0, y.dw1)
        val recon = add_256_256x128(prod.dw0, prod.dw1, prod.dw2, prod.dw3, r.dw0, r.dw1)
        assertEquals(x, recon, "round-trip q*y+r != x ($label)")
    }

    // MARK: - 2-step divide hot path (q ≤ 128 bits)

    @Test
    fun divHotPath_classN_randomized() {
        repeat(50_000) {
            val (x, y) = makeCase()
            val mg = div_256_128_q128r128_mg(x, y)
            val q = U256(mg.quotDw0, mg.quotDw1, 0L, 0L)
            val r = U128(mg.remDw0, mg.remDw1)
            checkRoundTrip(x, y, q, r, "classN")
        }
    }

    @Test
    fun divHotPath_broadSweep() {
        var checked = 0
        repeat(200_000) {
            // Divisor: random, forced > 2^64, varied top-limb bit-length.
            val yShift = rng.nextInt(64)
            val yHi = ((rng.nextLong() or 1L) ushr yShift) or 1L
            val y = U128(rng.nextLong(), yHi)
            // Dividend: random 256-bit, varied size.
            val xShift = rng.nextInt(128)
            val xHi = random128() shr xShift
            // In-contract for the 2-step wrapper: x > 2^128 and quotient ≤ 128 bits (xHi < y).
            val hi = u128(xHi)
            if ((hi.dw0 or hi.dw1) == 0L) return@repeat
            if (!((hi.dw1.toULong() < y.dw1.toULong()) ||
                    ((hi.dw1 == y.dw1) && (hi.dw0.toULong() < y.dw0.toULong())))) return@repeat
            val x = U256(rng.nextLong(), rng.nextLong(), hi.dw0, hi.dw1)
            val mg = div_256_128_q128r128_mg(x, y)
            val q = U256(mg.quotDw0, mg.quotDw1, 0L, 0L)
            val r = U128(mg.remDw0, mg.remDw1)
            checkRoundTrip(x, y, q, r, "broad2step")
            checked++
        }
        assertTrue(checked > 50_000, "too few in-contract cases ($checked)")
    }

    // MARK: - Full-quotient path (q up to ~192 bits; sqrt / D38)

    @Test
    fun divFullQuotient_broadSweep() {
        var checked = 0
        repeat(200_000) {
            val yShift = rng.nextInt(64)
            val yHi = ((rng.nextLong() or 1L) ushr yShift) or 1L
            val y = U128(rng.nextLong(), yHi)
            val x = U256(rng.nextLong(), rng.nextLong(), rng.nextLong(), rng.nextLong())
            // General path contract: x > 2^128 and y > 2^64. Quotient may exceed 128 bits.
            if ((x.dw2 or x.dw3) == 0L) return@repeat
            val mg = div_256_128_q256r128_mg(x, y)
            val q = U256(mg.quotDw0, mg.quotDw1, mg.quotDw2, mg.quotDw3)
            val r = U128(mg.remDw0, mg.remDw1)
            checkRoundTrip(x, y, q, r, "fullQuot")
            checked++
        }
        assertTrue(checked > 50_000, "too few in-contract cases ($checked)")
    }

    // MARK: - 33–64-bit divisor arm (Alg. 4 ×4, via the canonical dispatcher)

    @Test
    fun div256by64_arm_broadSweep() {
        var checked = 0
        repeat(200_000) {
            // 33–64-bit divisor, not a power of two (so it reaches the M&G arm).
            var d0 = rng.nextLong() or 1L
            d0 = d0 or (1L shl 32)                   // ensure > 2^32
            if ((d0 and (d0 - 1)) == 0L) d0 = d0 or 3L // avoid power of two
            val x = U256(rng.nextLong(), rng.nextLong(), rng.nextLong(), rng.nextLong())
            val qr = divRem_q256r64_256x64(x.dw0, x.dw1, x.dw2, x.dw3, d0)
            val q = U256(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3)
            val r = U128(qr.remDw0, 0L)
            checkRoundTrip(x, U128(d0, 0L), q, r, "arm256by64")
            checked++
        }
        assertTrue(checked > 100_000, "too few cases ($checked)")
    }
}
