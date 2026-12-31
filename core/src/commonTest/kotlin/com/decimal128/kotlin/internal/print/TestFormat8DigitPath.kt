// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.d128_negate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

// The 8-digit path of d128_format and d128_formatInto (a coefficient below 10^8, qExp
// from -6 to 0, auto and engineering styles) against the general writer
// (stringifyDecimalFull), text and length.
class TestFormat8DigitPath {

    // Compares both entries with stringifyDecimalFull for each coefficient, at every qExp
    // from -7 to 1 (the range and one past each end), both signs, auto and engineering;
    // returns the number of values checked. d128_formatInto must leave every byte outside
    // its 64 bytes of room untouched.
    private fun compare(coefficients: LongArray): Int {
        val off = 3
        val buf = ByteArray(off + 64 + 8)
        var checked = 0
        for (style in intArrayOf(FORMAT_AUTO, FORMAT_ENGINEERING)) {
            for (qExp in -7..1) {
                for (c in coefficients) {
                    val pos = Decimal128.fromInt64QExp(c, qExp)
                    for (x in arrayOf(pos, d128_negate(pos))) {
                        val want = stringifyDecimalFull(x, style)
                        val got = d128_format(x, style)
                        if (got != want) {
                            fail("d128_format($c, $qExp, style $style): got \"$got\", want \"$want\"")
                        }
                        buf.fill(0x55)
                        val end = d128_formatInto(buf, off, x, style)
                        val text = buf.decodeToString(off, end)
                        if (end - off != want.length || text != want) {
                            fail("d128_formatInto($c, $qExp, style $style): got \"$text\" (end $end), want \"$want\"")
                        }
                        for (i in 0 until off) {
                            if (buf[i] != 0x55.toByte()) fail("d128_formatInto($c, $qExp) wrote before off at $i")
                        }
                        for (i in off + 64 until buf.size) {
                            if (buf[i] != 0x55.toByte()) fail("d128_formatInto($c, $qExp) wrote past its room at $i")
                        }
                        checked += 1
                    }
                }
            }
        }
        return checked
    }

    @Test
    fun everyCoefficientBelow200000() {
        val checked = compare(LongArray(200_000) { it.toLong() })
        assertEquals(200_000 * 9 * 2 * 2, checked)
    }

    // The edges of each power of ten to 10^9, and pseudo-random coefficients below 10^8.
    @Test
    fun powerOfTenEdgesAndRandomCoefficients() {
        val coefficients = ArrayList<Long>()
        var p = 1L
        for (k in 0..9) {
            for (d in -3L..3L) {
                if (p + d >= 0) coefficients.add(p + d)
            }
            p *= 10
        }
        var r = 0x9E3779B97F4A7C15uL
        for (i in 0 until 100_000) {
            r = r xor (r shl 13)
            r = r xor (r shr 7)
            r = r xor (r shl 17)
            coefficients.add((r % 100_000_000uL).toLong())
        }
        compare(coefficients.toLongArray())
    }
}
