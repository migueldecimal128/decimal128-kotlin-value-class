// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import kotlin.test.Test
import kotlin.test.assertEquals

// ascii4Digits(n) is the four ASCII digits of n < 10^4 with leading zeros, the first in
// the low byte.
class TestAscii4Digits {

    @Test
    fun everyEntry() {
        var n = 0L
        while (n < 10000L) {
            val e = ascii4Digits(n)
            val text = CharArray(4) { i -> ((e ushr (8 * i)) and 0xFFL).toInt().toChar() }.concatToString()
            assertEquals(n.toString().padStart(4, '0'), text, "ascii4Digits($n)")
            assertEquals(0L, e ushr 32, "ascii4Digits($n) high word")
            n += 1
        }
    }
}
