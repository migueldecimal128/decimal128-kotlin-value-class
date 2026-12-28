// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U256
import kotlin.test.Test
import kotlin.test.assertEquals

// Exercises the Core div_256_pow10 dispatch (barrett single-step, barrett-loop,
// and the 128-bit fall-through) across all four residue cases and dividends up
// to 77 digits.
//
// The 128-bit quotient is rendered for comparison by wrapping it in a U256 and
// using U256's decimal toString.

private class DivPow10TC(val dividend: String, val pow10: Int, val quotient: String, val residue: Int) {
    override fun toString(): String =
        "dividend=$dividend pow10=$pow10 quotient=$quotient residue=$residue"
}

private fun nines(n: Int): String = "9".repeat(n)

private fun zeros(n: Int): String = "0".repeat(n)

class TestU256DivPow10 {

    @Test
    fun testU256DivPow10() {
        val tcs = listOf(
            // pow10 == 0: divisor is 1, remainder always 0 -> always exact.
            DivPow10TC("0", 0, "0", RESIDUE_EXACT),
            DivPow10TC("1234", 0, "1234", RESIDUE_EXACT),

            // pow10 == 1: divisor 10, half = 5.
            DivPow10TC("1230", 1, "123", RESIDUE_EXACT),
            DivPow10TC("1231", 1, "123", RESIDUE_LT_HALF),
            DivPow10TC("1234", 1, "123", RESIDUE_LT_HALF),
            DivPow10TC("1235", 1, "123", RESIDUE_HALF),
            DivPow10TC("1236", 1, "123", RESIDUE_GT_HALF),
            DivPow10TC("1239", 1, "123", RESIDUE_GT_HALF),

            // pow10 == 3: divisor 1000, half = 500.
            DivPow10TC("1234000", 3, "1234", RESIDUE_EXACT),
            DivPow10TC("1234001", 3, "1234", RESIDUE_LT_HALF),
            DivPow10TC("1234499", 3, "1234", RESIDUE_LT_HALF),
            DivPow10TC("1234500", 3, "1234", RESIDUE_HALF),
            DivPow10TC("1234501", 3, "1234", RESIDUE_GT_HALF),
            DivPow10TC("1234999", 3, "1234", RESIDUE_GT_HALF),

            // pow10 == 19: 38-digit dividends -> 19-digit quotients. Half = 5*10^18.
            DivPow10TC("12345678901234567890000000000000000000", 19, "1234567890123456789", RESIDUE_EXACT),
            DivPow10TC("12345678901234567890000000000000000001", 19, "1234567890123456789", RESIDUE_LT_HALF),
            DivPow10TC("12345678901234567895000000000000000000", 19, "1234567890123456789", RESIDUE_HALF),
            DivPow10TC("12345678901234567899999999999999999999", 19, "1234567890123456789", RESIDUE_GT_HALF),

            // pow10 == 1: 40-digit dividends -> 39-digit quotients (just under U128 max).
            DivPow10TC(
                "1234567890123456789012345678901234567890", 1,
                "123456789012345678901234567890123456789", RESIDUE_EXACT
            ),
            DivPow10TC(
                "1234567890123456789012345678901234567895", 1,
                "123456789012345678901234567890123456789", RESIDUE_HALF
            ),
            DivPow10TC(
                "1234567890123456789012345678901234567899", 1,
                "123456789012345678901234567890123456789", RESIDUE_GT_HALF
            ),

            // Large U256 dividends up to 77 digits.
            DivPow10TC(nines(57), 19, nines(38), RESIDUE_GT_HALF),
            DivPow10TC(nines(38) + "5" + zeros(18), 19, nines(38), RESIDUE_HALF),
            DivPow10TC(nines(38) + zeros(19), 19, nines(38), RESIDUE_EXACT),

            // pow10 > 19 (barrett-loop paths).
            DivPow10TC(nines(58), 20, nines(38), RESIDUE_GT_HALF),
            DivPow10TC(nines(77), 39, nines(38), RESIDUE_GT_HALF),
            DivPow10TC(nines(77), 43, nines(34), RESIDUE_GT_HALF),
            DivPow10TC(nines(34) + "5" + zeros(42), 43, nines(34), RESIDUE_HALF),
            DivPow10TC(nines(34) + zeros(43), 43, nines(34), RESIDUE_EXACT)
        )
        for (tc in tcs) {
            val dividend = U256.from(tc.dividend)
            val qr = div_256_pow10_q128res(dividend, tc.pow10)
            val quotient = U256(qr.quotDw0, qr.quotDw1, 0, 0).toString()
            assertEquals(tc.quotient, quotient, "quotient mismatch: $tc")
            assertEquals(tc.residue, qr.residue, "residue mismatch: $tc")
        }
    }
}
