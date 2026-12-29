// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.d128_negate
import kotlin.test.Test
import kotlin.test.fail

// The 8-digit path (coefficient below 10^8, qExp -6..0) against the general writer
// (stringifyDecimalFull), exhaustively for every coefficient below 200,000 and every
// qExp from -6 to 0, both signs, in the auto and engineering styles: d128_format's text, and
// d128_formatInto's bytes and end index, which must leave every byte outside its
// 64 bytes of room untouched.
class TestFormatDigitPaths {

    @Test
    fun eightDigitPathMatchesGeneralWriter() {
        val off = 3
        val buf = ByteArray(off + 64 + 8)
        val styles = intArrayOf(FORMAT_AUTO, FORMAT_ENGINEERING)
        var c = 0L
        while (c < 200000L) {
            var qExp = -6
            while (qExp <= 0) {
                val pos = Decimal128.fromInt64QExp(c, qExp)
                for (x in arrayOf(pos, d128_negate(pos))) {
                    for (style in styles) {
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
                    }
                }
                qExp += 1
            }
            c += 1
        }
    }

    // The 16-digit integer path (10^8 <= c < 10^16, qExp 0) against the general writer:
    // the edges of every digit count from 8 to 17 and a stride through the range, both
    // signs, both entries, and every byte outside d128_formatInto's room untouched.
    @Test
    fun sixteenDigitIntegersMatchGeneralWriter() {
        val off = 3
        val buf = ByteArray(off + 64 + 8)
        val values = ArrayList<Long>()
        var p = 10000000L
        while (p <= 100000000000000000L) {
            for (d in -3L..3L) values.add(p + d)
            p *= 10
        }
        var c = 100000000L
        while (c < 10000000000000000L) {
            values.add(c)
            c += 99999999991L
        }
        for (v in values) {
            val pos = Decimal128.fromInt64QExp(v, 0)
            for (x in arrayOf(pos, d128_negate(pos))) {
                val want = stringifyDecimalFull(x, FORMAT_AUTO)
                val got = d128_format(x, FORMAT_AUTO)
                if (got != want) fail("d128_format($v): got \"$got\", want \"$want\"")
                buf.fill(0x55)
                val end = d128_formatInto(buf, off, x, FORMAT_AUTO)
                val text = buf.decodeToString(off, end)
                if (text != want) fail("d128_formatInto($v): got \"$text\", want \"$want\"")
                for (i in 0 until off) {
                    if (buf[i] != 0x55.toByte()) fail("d128_formatInto($v) wrote before off at $i")
                }
                for (i in off + 64 until buf.size) {
                    if (buf[i] != 0x55.toByte()) fail("d128_formatInto($v) wrote past its room at $i")
                }
            }
        }
    }
}
