// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import java.math.BigInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

// The RECIP10_128 table and divPow10Recip_128 (D128LogBScaleB.kt) against
// java.math.BigInteger: the table entry for every k, and q and r for every k
// 0..38 on random values of every width, on values at -1, 0 and +1 of a
// multiple of 10^k, and on 2^128 - 1.
class TestDivPow10Recip128 {

    private val mask64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)
    private val max128 = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE)

    private fun u128Big(lo: Long, hi: Long): BigInteger =
        BigInteger(java.lang.Long.toUnsignedString(hi)).shiftLeft(64).or(BigInteger(java.lang.Long.toUnsignedString(lo)))

    @Test
    fun recip10Table() {
        for (k in 0..38) {
            val want = max128.divide(BigInteger.TEN.pow(k))
            assertEquals(want, u128Big(RECIP10_128[2 * k], RECIP10_128[2 * k + 1]), "k=$k")
        }
    }

    @Test
    fun divPow10Recip128() {
        val rng = Random(12)
        for (k in 0..38) {
            val p = BigInteger.TEN.pow(k)
            fun check(c: BigInteger) {
                if (c.signum() < 0 || c.bitLength() > 128) {
                    return
                }
                val lo = c.and(mask64).toLong()
                val hi = c.shiftRight(64).toLong()
                var q0 = 0L
                var q1 = 0L
                var r0 = 0L
                var r1 = 0L
                divPow10Recip_128(lo, hi, k) { a0, a1, b0, b1 -> q0 = a0; q1 = a1; r0 = b0; r1 = b1 }
                val qr = c.divideAndRemainder(p)
                if (u128Big(q0, q1) != qr[0] || u128Big(r0, r1) != qr[1]) {
                    fail("k=$k c=$c: q=${u128Big(q0, q1)} r=${u128Big(r0, r1)}, want q=${qr[0]} r=${qr[1]}")
                }
            }
            repeat(20_000) {
                val c = u128Big(rng.nextLong(), rng.nextLong()).shiftRight(rng.nextInt(128))
                check(c)
                // on either side of a multiple of 10^k
                val m = c.divide(p).multiply(p)
                for (dlt in -1L..1L) {
                    check(m.add(BigInteger.valueOf(dlt)))
                }
            }
            check(max128)
        }
    }
}
