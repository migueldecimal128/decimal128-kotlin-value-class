// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
// The Möller–Granlund DIV3BY2 step (divRem_q64r128_192x128x64_v_mg) against the
// BigInt oracle, with half the inputs drawn just below the divisor, where the
// quotient estimate reaches 2^64 - 1. The step once computed its remainder as
// (n1:n0) - (q+1)*d, and q + 1 wrapped to 0 there (wrong D128 quotients
// whenever a quotient limb was all ones).

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

class TestReciprocalDivMG {

    private var state = 0L

    // SplitMix64.
    private fun next(): Long {
        state += 0x9E37_79B9_7F4A_7C15uL.toLong()
        var z = state
        z = (z xor (z ushr 30)) * 0xBF58_476D_1CE4_E5B9uL.toLong()
        z = (z xor (z ushr 27)) * 0x94D0_49BB_1331_11EBuL.toLong()
        return z xor (z ushr 31)
    }

    private fun u(x: Long): BigInt = BigInt.from(x.toULong())
    private fun big(hi: Long, lo: Long): BigInt = (u(hi) shl 64) + u(lo)

    /// One DIV3BY2 step on (n2:n1:n0) / (d1:d0), (n2:n1) < (d1:d0), d1's top bit set.
    private fun check(n2: Long, n1: Long, n0: Long, d1: Long, d0: Long) {
        val v = vReciprocal_64_128_mg(d1, d0)
        val s = divRem_q64r128_192x128x64_v_mg(n2, n1, n0, d1, d0, v)
        val num = (big(n2, n1) shl 64) + u(n0)
        val d = big(d1, d0)
        val at = " n=${n2.toULong()}:${n1.toULong()}:${n0.toULong()} d=${d1.toULong()}:${d0.toULong()}"
        assertEquals(num / d, u(s.quotDw0), "q:$at")
        assertEquals(num % d, big(s.remDw1, s.remDw0), "r:$at")
    }

    @Test
    fun div3by2NearTheTopAndRandom() {
        state = 64
        for (t in 0 until 200_000) {
            val d1 = next() or (1L shl 63)
            val d0 = next()
            var n2: Long
            var n1: Long
            if (t % 2 == 0) {
                // (n2:n1) = d - 1 - small: the estimate lands on 2^64 - 1.
                val small = next() ushr (next().toULong() % 64uL).toInt()
                val b = if (d0.toULong() < small.toULong()) 1L else 0L
                n1 = d0 - small
                n2 = d1 - b
                val b2 = if (n1 == 0L) 1L else 0L
                n1 -= 1
                n2 -= b2
            } else {
                n2 = (next().toULong() % d1.toULong()).toLong()
                n1 = next()
            }
            check(n2, n1, next(), d1, d0)
        }
        // The extreme: (n2:n1) = d - 1 and n0 = 2^64 - 1, quotient 2^64 - 1.
        check(-1L, -2L, -1L, -1L, -1L)
        check((1L shl 63) - 1, -1L, -1L, 1L shl 63, 0L)   // (n2:n1) = d - 1
    }
}
