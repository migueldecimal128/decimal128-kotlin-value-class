// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import kotlin.test.Test
import kotlin.test.assertTrue

// round05Up_fromTowardZero: the last-digit fix that turns a toward-zero result
// into the round-05up result.

private data class DigitCase(val coeff: Long, val sign: Boolean, val inexact: Boolean, val expectedUp: Boolean)

private data class WideCase(val dw0: Long, val dw1: Long, val multipleOf5: Boolean)

class TestRound05Up {

    // The toward-zero result gains one unit only when it is inexact and its last
    // digit is 0 or 5, either sign.
    @Test
    fun round05UpLastDigit() {
        val cases = listOf(
            DigitCase(0L, false, true, true),
            DigitCase(5L, true, true, true),
            DigitCase(10L, true, true, true),
            DigitCase(15L, false, true, true),
            DigitCase(1L, false, true, false),
            DigitCase(4L, true, true, false),
            DigitCase(6L, false, true, false),
            DigitCase(9L, true, true, false),
            DigitCase(0L, false, false, false),
            DigitCase(5L, true, false, false),
            DigitCase(10L, true, false, false),
            DigitCase(15L, false, false, false),
            DigitCase(1L, false, false, false),
            DigitCase(4L, true, false, false),
            DigitCase(6L, false, false, false),
            DigitCase(9L, true, false, false)
        )
        for (tc in cases) {
            val t = Decimal128(tc.sign, -3, U128(tc.coeff, 0L))
            val r = round05Up_fromTowardZero(t, tc.inexact)
            val expected = tc.coeff + (if (tc.expectedUp) 1L else 0L)
            assertTrue(d128_bitwiseEQ(r, Decimal128(tc.sign, -3, U128(expected, 0L))), tc.toString())
        }
    }

    // The last-digit test reads the whole coefficient (dw1:dw0), not just its low
    // word: 2^64 = 1 (mod 5), so the high word changes the answer.
    @Test
    fun round05UpWideCoefficient() {
        val cases = listOf(
            WideCase(0x0UL.toLong(), 0x1UL.toLong(), false) /* 2^64 */,
            WideCase(0x4UL.toLong(), 0x1UL.toLong(), true) /* 2^64 + 4 */,
            WideCase(0xFFFF_FFFF_FFFF_FFFFUL.toLong(), 0x0UL.toLong(), true) /* 2^64 - 1 */,
            WideCase(0x5UL.toLong(), 0x3UL.toLong(), false) /* 3*2^64 + 5 */,
            WideCase(0x2UL.toLong(), 0x3UL.toLong(), true) /* 3*2^64 + 2 */,
            WideCase(0x35C9_ADC5_DEA0_0000UL.toLong(), 0x36UL.toLong(), true) /* 10^21 */,
            WideCase(0x35C9_ADC5_DEA0_0001UL.toLong(), 0x36UL.toLong(), false) /* 10^21 + 1 */,
            WideCase(0x378D_8E63_FFFF_FFFBUL.toLong(), 0x1_ED09_BEAD_87C0UL.toLong(), true) /* 10^34 - 5 */,
            WideCase(0x378D_8E63_FFFF_FFFFUL.toLong(), 0x1_ED09_BEAD_87C0UL.toLong(), false) /* 10^34 - 1 */
        )
        for (tc in cases) {
            val c = U128(tc.dw0, tc.dw1)
            val r = round05Up_fromTowardZero(Decimal128(false, 0, c), true)
            val e = if (tc.multipleOf5) add_128_128x128(c.dw0, c.dw1, 1L, 0L) else c
            assertTrue(d128_bitwiseEQ(r, Decimal128(false, 0, e)), tc.toString())
        }
    }

    // Non-finite results pass through, even when inexact.
    @Test
    fun round05UpNonFinite() {
        assertTrue(d128_bitwiseEQ(round05Up_fromTowardZero(D128_POS_INFINITY, true), D128_POS_INFINITY))
        assertTrue(d128_bitwiseEQ(round05Up_fromTowardZero(D128_QNAN0, true), D128_QNAN0))
    }
}
