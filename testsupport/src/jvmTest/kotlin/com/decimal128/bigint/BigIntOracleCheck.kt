// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.bigint

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals

// Validates the BigInt oracle against java.math.BigInteger before the
// primitive/core suites rely on it. Operands are non-negative magnitudes
// (the oracle's actual use domain), spanning the 64/128/256-bit boundaries;
// subtraction is allowed to go negative to exercise sign handling.
class BigIntOracleCheck {

    private val samples = listOf(
        "0", "1", "2", "9", "10", "255", "256", "65535",
        "4294967295", "4294967296",
        "18446744073709551615", "18446744073709551616",          // 2^64-1, 2^64
        "340282366920938463463374607431768211455",               // 2^128-1
        "340282366920938463463374607431768211456",               // 2^128
        "123456789012345678901234567890123456789",
        "99999999999999999999999999999999999999999999999999",
    )

    private fun sgn(x: Int): Int = if (x < 0) -1 else if (x > 0) 1 else 0

    @Test
    fun arithmeticMatchesBigInteger() {
        for (sa in samples) {
            for (sb in samples) {
                val a = BigInt.from(sa)
                val b = BigInt.from(sb)
                val ja = BigInteger(sa)
                val jb = BigInteger(sb)
                assertEquals(ja.add(jb).toString(), (a + b).toString(), "$sa + $sb")
                assertEquals(ja.subtract(jb).toString(), (a - b).toString(), "$sa - $sb")
                assertEquals(ja.multiply(jb).toString(), (a * b).toString(), "$sa * $sb")
                assertEquals(sgn(ja.compareTo(jb)), sgn(a.compareTo(b)), "cmp $sa $sb")
                if (jb.signum() != 0) {
                    assertEquals(ja.divide(jb).toString(), (a / b).toString(), "$sa / $sb")
                    assertEquals(ja.rem(jb).toString(), (a % b).toString(), "$sa % $sb")
                }
            }
        }
    }

    @Test
    fun shiftsMatchBigInteger() {
        val counts = intArrayOf(0, 1, 7, 31, 32, 63, 64, 65, 100, 200)
        for (sa in samples) {
            val a = BigInt.from(sa)
            val ja = BigInteger(sa)
            for (n in counts) {
                assertEquals(ja.shiftLeft(n).toString(), (a shl n).toString(), "$sa shl $n")
                assertEquals(ja.shiftRight(n).toString(), (a shr n).toString(), "$sa shr $n")
            }
        }
    }
}
