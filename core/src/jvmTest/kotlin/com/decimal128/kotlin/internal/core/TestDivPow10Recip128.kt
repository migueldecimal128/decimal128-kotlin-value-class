// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.recip5_64_m
import com.decimal128.kotlin.internal.primitive.recip5_64_s
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import java.math.BigInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

// The RECIP10_128 table and divPow10Recip_128 (D128LogBScaleB.kt), and the
// RECIP5_64 one-word reciprocals (PrimitiveTables.kt), against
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

    // RECIP5_64_M / RECIP5_64_S (PrimitiveTables.kt): for every k 1..19,
    // umulHi(c ushr k, m) ushr s is c / 10^k on random words, on values at -1, 0
    // and +1 of a multiple of 10^k, and on 2^64 - 1.
    @Test
    fun recip5Table() {
        val rng = Random(5)
        val max64 = mask64
        for (k in 1..19) {
            val p = BigInteger.TEN.pow(k)
            val m = recip5_64_m(k)
            val s = recip5_64_s(k)
            fun check(c: BigInteger) {
                if (c.signum() < 0 || c.bitLength() > 64) {
                    return
                }
                val w = c.toLong()
                val got = umulHi_64_64x64(w ushr k, m) ushr s
                assertEquals(c.divide(p), u128Big(got, 0L), "k=$k c=$c")
            }
            repeat(50_000) {
                val c = u128Big(rng.nextLong(), 0L).shiftRight(rng.nextInt(64))
                check(c)
                val mm = c.divide(p).multiply(p)
                for (dlt in -1L..1L) {
                    check(mm.add(BigInteger.valueOf(dlt)))
                }
            }
            check(max64)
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
