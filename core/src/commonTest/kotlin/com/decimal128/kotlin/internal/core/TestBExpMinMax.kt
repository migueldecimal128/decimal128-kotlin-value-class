// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
//
// Exhaustively verifies that calcBExpMin / calcBExpMax match the true
// floor/ceil values computed via Double arithmetic, for every combination
// of bitLen in 0..255 and qExp in -7000..7000, and that the resulting
// interval width is always 0 or 1.

package com.decimal128.kotlin.internal.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TestBExpMinMax {

    private val log2of10: Double = 3.32192809488736234787

    private fun trueBExpMin(bitLen: Int, qExp: Int): Int {
        if (bitLen == 0) return 0
        val x = (bitLen - 1).toDouble() + qExp.toDouble() * log2of10
        return floor(x).toInt()
    }

    private fun trueBExpMax(bitLen: Int, qExp: Int): Int {
        if (bitLen == 0) return 0
        val x = bitLen.toDouble() + qExp.toDouble() * log2of10
        return ceil(x).toInt() - 1
    }

    // 256 x 14,001 cases.
    @Test
    fun exhaustive() {
        for (bitLen in 0..255) {
            for (qExp in -7000..7000) {
                val min1 = calcBExpMin(bitLen, qExp)
                val max1 = calcBExpMax(bitLen, qExp)
                if (min1 != trueBExpMin(bitLen, qExp)) {
                    assertEquals(trueBExpMin(bitLen, qExp), min1, "bExpMin mismatch at bitLen=$bitLen qExp=$qExp")
                }
                if (max1 != trueBExpMax(bitLen, qExp)) {
                    assertEquals(trueBExpMax(bitLen, qExp), max1, "bExpMax mismatch at bitLen=$bitLen qExp=$qExp")
                }
                val delta = max1 - min1
                if (delta < 0 || delta > 1) {
                    assertTrue(false, "delta out of range at bitLen=$bitLen qExp=$qExp: $delta")
                }
            }
        }
    }
}
