// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

// Ported from Swift Tests/PrimitiveTests/TestU256ParsePrint.swift, extended to
// round-trip every case (the Swift testOne only ran "1234").
class TestU256ParsePrint {

    private val tcs = listOf(
        "0", "1", "9", "1234", "1_234_567",
        "1234567890123456789",   // 19 digits, single chunk
        "12345678901234567890",  // 20 digits, one mid-flush
        "1234567890123456789012345678901234567890",  // 40 digits
        "9".repeat(76),
        "9".repeat(77),
        "1" + "0".repeat(76),    // 10^76, 77 digits
    )

    // from() strips underscores and leading zeros; toString() emits neither.
    private fun normalize(s: String): String = BigInt.from(s.replace("_", "")).toString()

    @Test
    fun testOne() {
        assertEquals("1234", U256.from("1234").toString())
    }

    @Test
    fun roundTripAllCases() {
        for (s in tcs) {
            assertEquals(normalize(s), U256.from(s).toString(), "round-trip $s")
        }
    }
}
