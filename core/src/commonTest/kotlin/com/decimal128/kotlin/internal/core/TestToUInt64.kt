// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// d128_toUInt64TowardZero_ctxnull: truncate toward zero to UInt64; returns 0 and
// raises invalidOperation out of [0, UInt64.max]. Quiet on a discarded fraction
// (the non-exact toward-zero form, mirroring d128_toInt64TowardZero_ctxnull).
// See D128ToIntegral.kt. The UInt64 is carried as its bit pattern in a long.
class TestToUInt64 {

    private fun d(s: String): Decimal128 = d128_parse(s)!!

    private fun u(s: String): Long = d128_toUInt64TowardZero_ctxnull(d(s), null)

    // A UInt64 bit pattern from its unsigned decimal spelling.
    private fun bits(decimal: String): Long = decimal.toULong().toLong()

    @Test
    fun toUInt64_valid() {
        assertEquals(0L, u("0"))
        assertEquals(0L, u("-0"))                                                   // -0 -> 0
        assertEquals(1L, u("1"))
        assertEquals(3L, u("3.7"))                                                  // truncates toward zero
        assertEquals(0L, u("-0.3"))                                                 // (-1, 0] -> 0
        assertEquals(255L, u("255"))
        assertEquals(1000L, u("1E3"))                                               // coeff × 10^qExp
        assertEquals(bits("9223372036854775807"), u("9223372036854775807"))         // Int64.max
        assertEquals(bits("9223372036854775808"), u("9223372036854775808"))         // > Int64.max, valid unsigned
        assertEquals(bits("10000000000000000000"), u("10000000000000000000"))       // 1e19 < 2^64
        assertEquals(bits("18446744073709551615"), u("18446744073709551615"))       // UInt64.max
        assertEquals(bits("18446744073709551615"), u("18446744073709551615.9"))     // truncates to max
    }

    @Test
    fun toUInt64_invalid_returnsZeroAndSignals() {
        for (s in arrayOf("-1", "-3.7", "18446744073709551616", "1E20", "1E100", "NaN", "Infinity", "-Infinity")) {
            val ctx = Context()
            val r = d128_toUInt64TowardZero_ctxnull(d(s), ctx)
            assertEquals(0L, r, "$s: expected 0 sentinel")
            assertTrue(ctx.isSet(EXC754_INVALID_OPERATION), "$s: expected invalidOperation")
        }
    }

    @Test
    fun toUInt64_inRangeDoesNotSignalInvalid() {
        val ctx = Context()
        d128_toUInt64TowardZero_ctxnull(d("18446744073709551615"), ctx)
        d128_toUInt64TowardZero_ctxnull(d("3.7"), ctx)   // fraction discarded quietly
        assertFalse(ctx.isSet(EXC754_INVALID_OPERATION))
    }
}
