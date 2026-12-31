// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.d128_negate
import kotlin.test.Test
import kotlin.test.fail

// The digit paths of d128_format and d128_formatInto past the 8-digit one (which
// TestFormat8DigitPath covers) against the general writer (stringifyDecimalFull).
class TestFormatDigitPaths {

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
