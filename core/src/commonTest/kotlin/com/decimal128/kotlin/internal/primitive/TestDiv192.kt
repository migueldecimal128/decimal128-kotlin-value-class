// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertTrue

// divRem_q128r64_192x64 (PrimitiveLayer.md D54) against a BigInt oracle, and the
// one-word-divisor branch of u256DivRem_128 / u256DivResidue_128 against the
// old full-quotient path (u256DivRem128 + 128-bit residue) that sqrt/D38 keep.
class TestDiv192 {

    private var rng = 0x0D54_D54D_54D5_4D54L

    private fun nextRand(): Long {
        rng = rng xor (rng shl 13)
        rng = rng xor (rng ushr 7)
        rng = rng xor (rng shl 17)
        return rng
    }

    private fun big(x0: Long, x1: Long, x2: Long): BigInt =
        (ubig(x2) shl 128) + (ubig(x1) shl 64) + ubig(x0)

    // Round-trip oracle: q*y + r == x and 0 <= r < y uniquely determine (q, r).
    private fun checkPrimitive(x0: Long, x1: Long, x2: Long, y: Long) {
        val qr = divRem_q128r64_192x64(x0, x1, x2, y)
        val q = big(qr.quotDw0, qr.quotDw1, 0L)
        val r = ubig(qr.remDw0)
        val d = ubig(y)
        assertTrue(
            (q * d + r) == big(x0, x1, x2) && r.compareTo(d) < 0,
            "divRem_q128r64_192x64(${x2.toULong().toString(16)}:${x1.toULong().toString(16)}:" +
                "${x0.toULong().toString(16)} / ${y.toULong().toString(16)}) round-trip fails",
        )
    }

    // New one-word branch vs the old full-quotient path: identical q, r, residue.
    private fun checkDifferential(x0: Long, x1: Long, x2: Long, y: Long) {
        val x = U256(x0, x1, x2, 0L)
        val d = U128(y, 0L)
        val old = u256DivRem128(x, d)
        val oldRes = residueFromRemainderDivisor_128(old.remDw0, old.remDw1, d.dw0, d.dw1)
        val got = u256DivRem_128(x, d)
        assertTrue(
            got.quotDw0 == old.quotDw0 && got.quotDw1 == old.quotDw1 && old.quotDw2 == 0L &&
                old.quotDw3 == 0L && got.remDw0 == old.remDw0 && got.remDw1 == old.remDw1,
            "u256DivRem_128 differs from old path (y=${y.toULong().toString(16)})",
        )
        val gr = u256DivResidue_128(x, d)
        assertTrue(
            gr.quotDw0 == old.quotDw0 && gr.quotDw1 == old.quotDw1 && gr.residue == oldRes,
            "u256DivResidue_128 differs from old path (y=${y.toULong().toString(16)})",
        )
    }

    // Random (x2, y) with x2 <u y, the primitive's precondition.
    private fun randCase(): LongArray {
        val bits = 1 + (nextRand().toULong() % 64uL).toInt()
        var uy = nextRand() ushr (64 - bits)
        if (uy.toULong() < 2uL) {
            uy = 2L
        }
        val x0 = nextRand()
        val x1 = nextRand()
        val x2 = (nextRand().toULong() % uy.toULong()).toLong()
        return longArrayOf(x0, x1, x2, uy)
    }

    // Decimal digit count of the 128-bit value (c1:c0); 0 for zero.
    private fun digitLen(c0in: Long, c1in: Long): Int {
        var c0 = c0in
        var c1 = c1in
        var n = 0
        while (c0 != 0L || c1 != 0L) {
            val qr = divRem_q128r64_128x64(c0, c1, 10L)
            c0 = qr.quotDw0
            c1 = qr.quotDw1
            n++
        }
        return n
    }

    @Test
    fun div192() {
        val m = -1L
        val ys = longArrayOf(
            1L, 2L, 3L, 10L, 0xFFFFL, 0x10000L, 0xFFFF_FFFFL, 0x1_0000_0000L,
            1L shl 62, 1L shl 63, m, 999_999_999_999_999_999L, 1_000_000_000_000_000_000L,
        )
        val lows = arrayOf(longArrayOf(0L, 0L), longArrayOf(m, m), longArrayOf(1L, 0L), longArrayOf(m, 0L), longArrayOf(0L, m))
        for (y in ys) {
            for (x2 in longArrayOf(0L, 1L, (y.toULong() / 2uL).toLong(), y - 1)) {
                if (x2.toULong() >= y.toULong()) continue
                for (lo in lows) {
                    checkPrimitive(lo[0], lo[1], x2, y)
                    checkDifferential(lo[0], lo[1], x2, y)
                }
            }
        }
        repeat(500_000) {
            val c = randCase()
            checkPrimitive(c[0], c[1], c[2], c[3])
            checkDifferential(c[0], c[1], c[2], c[3])
        }
        // The d128 divide's own inputs: a coefficient of dx digits scaled by 10^k
        // over every one-word divisor width dy (1..19 digits), k making the
        // quotient 34-35 digits (the WD scaled path).
        repeat(200_000) {
            val dy = 1 + (nextRand().toULong() % 19uL).toInt()
            val dx = 1 + (nextRand().toULong() % 34uL).toInt()
            val lo = pow10_128_dw0(dy - 1)
            val y = lo + (nextRand().toULong() % (pow10_128_dw0(dy) - lo).toULong()).toLong()
            var c0 = nextRand()
            var c1 = nextRand() ushr 15
            while (digitLen(c0, c1) > dx) {
                c0 = (c0 ushr 3) or (c1 shl 61)
                c1 = c1 ushr 3
            }
            if (c0 == 0L && c1 == 0L) return@repeat
            val k = 34 - (digitLen(c0, c1) - dy)
            val x = mulPow10_256_128(c0, c1, k)
            assertTrue(x.dw3 == 0L, "scaled dividend exceeds 192 bits (dx=$dx dy=$dy k=$k)")
            checkDifferential(x.dw0, x.dw1, x.dw2, y)
        }
    }
}
