// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// fromInt64QExp: n * 10^qExp from a signed coefficient and a quantum exponent.
// In range it packs exactly; out of range it is scaleB. The reference for both
// is scaleB of the parsed integer, compared bit for bit with the same flags, in
// every rounding direction.
class TestFromInt64QExp {

    @Test
    fun packsInRange() {
        val cases = listOf(
            Triple(1234L, -2, "12.34"),
            Triple(-1234L, -2, "-12.34"),
            Triple(0L, -2, "0.00"),
            Triple(Long.MIN_VALUE, 0, "-9223372036854775808"),
            Triple(Long.MAX_VALUE, 6111, "9.223372036854775807E+6129"),
            Triple(-1L, -6176, "-1E-6176"),
        )
        for ((n, qExp, want) in cases) {
            val x = Decimal128.fromInt64QExp(n, qExp)
            assertEquals(want, x.toString(), "fromInt64QExp($n, $qExp)")
            assertEquals(qExp, x.quantumExponent(), "fromInt64QExp($n, $qExp) quantum exponent")
        }
        assertFalse(Decimal128.fromInt64QExp(0, -2).isNegative, "fromInt64QExp(0, -2) is -0")
    }

    @Test
    fun outOfRange() {
        val c = DecimalContext()
        var x = c.fromInt64QExp(5, 6112)
        assertEquals("5.0E+6112", x.toString())
        assertTrue(c.raisedFlags.isEmpty, "5e6112 flags ${c.raisedFlags}")

        x = c.fromInt64QExp(1, 6200)
        assertTrue(x.isInfinite() && !x.isNegative, "1e6200 = $x")
        assertTrue((DecimalFlags.OVERFLOW + DecimalFlags.INEXACT) in c.raisedFlags, "1e6200 flags ${c.raisedFlags}")

        c.clearFlags()
        x = c.fromInt64QExp(15, -6177)
        assertEquals("2E-6176", x.toString())
        assertTrue((DecimalFlags.UNDERFLOW + DecimalFlags.INEXACT) in c.raisedFlags, "15e-6177 flags ${c.raisedFlags}")

        x = Decimal128.fromInt64QExp(-1, Int.MAX_VALUE)
        assertTrue(x.isInfinite() && x.isNegative, "-1e(MAX_VALUE) = $x")
        x = Decimal128.fromInt64QExp(1, Int.MIN_VALUE)
        assertTrue(x.isZero, "1e(MIN_VALUE) = $x")
    }

    @Test
    fun matchesScaleB() {
        val ns = longArrayOf(
            0, 1, -1, 9, -10, 1234, -1234, 999999999999999999, Long.MAX_VALUE, -Long.MAX_VALUE, Long.MIN_VALUE,
            5000000000000000000, 15, 25, -35,
        )
        // Go's grid, with its exponents limited to Int's range.
        val qs = intArrayOf(
            Int.MIN_VALUE, -100000, -6200, -6195, -6177, -6176, -6175, -2, 0, 2, 6100, 6110,
            6111, 6112, 6125, 6129, 6130, 6145, 6146, 6200, 100000, Int.MAX_VALUE,
        )
        val dirs = arrayOf(
            Rounding.TIES_TO_EVEN, Rounding.TIES_TO_AWAY, Rounding.TOWARD_ZERO, Rounding.TOWARD_POSITIVE,
            Rounding.TOWARD_NEGATIVE, Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP,
        )
        var checked = 0
        for (n in ns) {
            val parsed = n.toString().toDecimal128()
            for (q in qs) {
                for (r in dirs) {
                    val got = DecimalContext(r)
                    val want = DecimalContext(r)
                    val x = got.fromInt64QExp(n, q)
                    val y = want.scaleB(parsed, q)
                    assertTrue(
                        x.ubdLo64 == y.ubdLo64 && x.ubdHi64 == y.ubdHi64 && got.raisedFlags == want.raisedFlags,
                        "n=$n qExp=$q $r: $x flags ${got.raisedFlags}, scaleB $y flags ${want.raisedFlags}",
                    )
                    checked++
                }
                val x = Decimal128.fromInt64QExp(n, q)
                val y = parsed.scaleB(q)
                assertTrue(x.ubdLo64 == y.ubdLo64 && x.ubdHi64 == y.ubdHi64, "n=$n qExp=$q: $x, scaleB $y")
                checked++
            }
        }
        assertEquals(ns.size * qs.size * (dirs.size + 1), checked)
    }
}
