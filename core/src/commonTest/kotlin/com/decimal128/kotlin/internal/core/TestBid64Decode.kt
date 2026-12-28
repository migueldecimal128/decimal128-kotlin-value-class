// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.interchange.d128_from_bid64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 Decode tests for the decimal64 (BID) decoder `d128_from_bid64`.

 decimal64 is a strict subset of decimal128, so decoding a 64-bit BID word is
 exact: the resulting D128 must be bitwise-equal to the same value built from the
 Core factories. There is no decimal64 ENCODER (decode-only scope), so each case
 pairs a hand-derived 64-bit BID pattern with its expected D128 rather than
 round-tripping.

 decimal64 field layout (IEEE 754-2019 §3.5.2, Table 3.6):
   bit 63:      sign
   bits 62..50: 13-bit G combination field (biased exp + top coeff bits, or
                non-finite tag). bias = 398.
   bits 49..0:  50-bit trailing significand T.
*/
class TestBid64Decode {

    private class TC(val name: String, val bid64: Long, val expected: Decimal128)

    private val testCases = arrayOf(
        // ----- Case A finite (leading digit 0..7) -----
        // 0x31C0000000000001 = +1 (biased exp 398 = qExp 0, T = 1)
        TC("one", 0x31C0_0000_0000_0001uL.toLong(), decimalFNZ_64x64(false, 0, 1, 0)),
        // sign bit set -> -1
        TC("negOne", 0xB1C0_0000_0000_0001uL.toLong(), decimalFNZ_64x64(true, 0, 1, 0)),
        // +100 (qExp 0)
        TC("hundred_q0", 0x31C0_0000_0000_0064uL.toLong(), decimalFNZ_64x64(false, 0, 100, 0)),
        // 1.00 (biased exp 396 = qExp -2, coeff 100)
        TC("oneDotZeroZero", 0x3180_0000_0000_0064uL.toLong(), decimalFNZ_64x64(false, -2, 100, 0)),
        // seven, still Case A
        TC("seven", 0x31C0_0000_0000_0007uL.toLong(), decimalFNZ_64x64(false, 0, 7, 0)),

        // ----- Case B finite (leading digit 8, 9) -----
        // combination 6940 -> prefix 8, biased exp 398; coeff = 8*2^50 + 5.
        TC("caseB_prefix8", (6940L shl 50) or 5L, decimalFNZ_64x64(false, 0, (8L shl 50) or 5L, 0)),

        // ----- non-canonical finite: prefix 9 (coeff >= 9*2^50 > 10^16-1) -> zero -----
        TC("caseB_prefix9_noncanonical", (6941L shl 50) or 0L, d128_zero(false, 0)),

        // ----- zero preserves sign and quantum -----
        TC("posZero_q0", 0x31C0_0000_0000_0000uL.toLong(), d128_zero(false, 0)),

        // ----- specials -----
        TC("posInfinity", 0x7800_0000_0000_0000uL.toLong(), d128_infinity(false)),
        TC("negInfinity", 0xF800_0000_0000_0000uL.toLong(), d128_infinity(true)),
        TC("posQNaN", 0x7C00_0000_0000_0000uL.toLong(), d128_nan_64x64(false, false, 0, 0)),
        TC("posSNaN", 0x7E00_0000_0000_0000uL.toLong(), d128_nan_64x64(false, true, 0, 0)),
        TC("negQNaN", 0xFC00_0000_0000_0000uL.toLong(), d128_nan_64x64(true, false, 0, 0)),

        // NaN payloads
        TC("qnan_payload_12345", 0x7C00_0000_0000_3039uL.toLong(), d128_nan_64x64(false, false, 12345, 0)),
        TC("snan_payload_12345", 0x7E00_0000_0000_3039uL.toLong(), d128_nan_64x64(false, true, 12345, 0)),
        // 15-digit max canonical payload (10^15 - 1)
        TC("qnan_payload_max15", 0x7C00_0000_0000_0000uL.toLong() or 999_999_999_999_999L, d128_nan_64x64(false, false, 999_999_999_999_999L, 0)),
        // non-canonical payload (10^15) canonicalizes to zero
        TC("qnan_payload_noncanonical", 0x7C00_0000_0000_0000uL.toLong() or 1_000_000_000_000_000L, d128_nan_64x64(false, false, 0, 0)),
    )

    @Test
    fun decodeAllCases() {
        for (tc in testCases) {
            val decoded = d128_from_bid64(tc.bid64)
            assertTrue(d128_bitwiseEQ(decoded, tc.expected), "bid64 decode mismatch for ${tc.name}")
            assertEquals(d128_isNaN(tc.expected), d128_isNaN(decoded), "isNaN ${tc.name}")
            assertEquals(d128_isSignaling(tc.expected), d128_isSignaling(decoded), "isSignaling ${tc.name}")
            assertEquals(d128_isInfinite(tc.expected), d128_isInfinite(decoded), "isInfinite ${tc.name}")
            assertEquals(d128_isZero(tc.expected), d128_isZero(decoded), "isZero ${tc.name}")
            assertEquals(d128_signFlag(tc.expected), d128_signFlag(decoded), "signFlag ${tc.name}")
            if (d128_isFiniteNonzero(tc.expected)) {
                assertEquals(d128_qExp(tc.expected), d128_qExp(decoded), "qExp ${tc.name}")
            }
            if (d128_isNaN(tc.expected)) {
                assertEquals(d128_nanPayload(tc.expected), d128_nanPayload(decoded), "payload ${tc.name}")
            }
        }
    }
}
