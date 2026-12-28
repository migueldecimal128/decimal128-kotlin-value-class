// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.interchange.d128_from_dpd128
import com.decimal128.kotlin.internal.interchange.d128_to_dpd128
import com.decimal128.kotlin.internal.primitive.U128
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/*
 Round-trip tests for dpd128Encode / dpd128Decode.

 Strategy: for each test case, parse the input string into a D128,
 encode to DPD, decode back, and check bitwiseEQ. DPD encodes the cohort
 (qExp) on the wire, so "1", "1.0", "1.00" are distinct round trips —
 all must survive.

 For NaN cases, we additionally verify that sign, signaling flag, and
 payload survive the round trip.
*/
class TestDpd128RoundTrip {

    private class TC(val name: String, val input: String)

    private val testCases = arrayOf(
        // ----- zeros (both signs, cohort variations) -----
        TC("posZero_q0", "0"),
        TC("negZero_q0", "-0"),
        TC("posZero_q_neg1", "0.0"),
        TC("posZero_q_neg2", "0.00"),
        TC("posZero_q_min", "0E-6176"),
        TC("posZero_q_max", "0E+6111"),
        TC("negZero_q_min", "-0E-6176"),
        TC("negZero_q_max", "-0E+6111"),

        // ----- small finite values — exercise Case A (leading digit 0..7) -----
        TC("one", "1"),
        TC("negOne", "-1"),
        TC("two", "2"),
        TC("seven", "7"),
        TC("oneDotZero", "1.0"),  // distinct cohort
        TC("oneDotZeroZero", "1.00"),  // distinct cohort
        TC("tenE5", "1E+5"),
        TC("negTenE5", "-1E+5"),

        // ----- Case B leading digits (8, 9) -----
        TC("eight", "8"),
        TC("nine", "9"),
        TC("negEight", "-8"),
        TC("negNine", "-9"),
        TC("nineE100", "9E+100"),
        TC("eightE_neg100", "8E-100"),

        // ----- single declet boundary (3 digits) -----
        TC("threeDigits_999", "999"),
        TC("threeDigits_100", "100"),

        // ----- digitLen 18 boundary (entire coeff in dw0, no high chunk) -----
        TC("eighteen_nines", "999999999999999999"),
        TC("eighteen_ones", "111111111111111111"),
        TC("nineteen_ones", "1111111111111111111"),  // forces hi-chunk path

        // ----- digitLen 33 (mostSigBcd4 still 0; binHi < 10^15) -----
        TC("thirtyThree_nines", "999999999999999999999999999999999"),

        // ----- digitLen 34 with leading digit ≤ 7 (Case A) -----
        TC("max34_leadingSeven", "7999999999999999999999999999999999"),
        TC("max34_leadingOne", "1234567890123456789012345678901234"),

        // ----- digitLen 34 with leading digit 8 or 9 (Case B) -----
        TC("max34_leadingEight", "8000000000000000000000000000000000"),
        TC("max34_leadingNine", "9999999999999999999999999999999999"),  // canonical maximum
        TC("neg_max34_leadingNine", "-9999999999999999999999999999999999"),

        // ----- qExp extremes -----
        TC("one_q_max", "1E+6111"),
        TC("one_q_min", "1E-6176"),
        TC("nineNines34_q_max", "9999999999999999999999999999999999E+6111"),  // +D128.max
        TC("neg_nineNines34_q_max", "-9999999999999999999999999999999999E+6111"),  // -D128.max
        TC("one_smallest_subnormal", "1E-6176"),  // smallest in magnitude

        // ----- specials -----
        TC("posInfinity", "Infinity"),
        TC("negInfinity", "-Infinity"),
        TC("posQNaN", "NaN"),
        TC("negQNaN", "-NaN"),
        TC("posSNaN", "sNaN"),
        TC("negSNaN", "-sNaN"),

        // ----- NaN with payloads (digits placed directly after NaN/sNaN) -----
        TC("qnan_payload_1", "NaN1"),
        TC("qnan_payload_12345", "NaN12345"),
        TC("snan_payload_12345", "sNaN12345"),
        TC("negQnan_payload_12345", "-NaN12345"),
        TC("negSnan_payload_12345", "-sNaN12345"),
        TC("qnan_payload_18digit", "NaN123456789012345678"),
        TC("qnan_payload_19digit", "NaN1234567890123456789"),  // forces hi-chunk path
        TC("qnan_payload_max33digit", "NaN999999999999999999999999999999999"),  // 10^33 - 1
        TC("snan_payload_max33digit", "sNaN999999999999999999999999999999999"),
        TC("qnan_payload_leadingNine", "NaN900000000000000000000000000000000"),  // exercises top declet near limit
        TC("qnan_payload_leadingEight", "NaN800000000000000000000000000000000"),
        TC("negQnan_payload_max33digit", "-NaN999999999999999999999999999999999"),

        // ----- declet bit-pattern coverage (each digit 0..9 in each position) -----
        TC("digits_0123456789012345678", "123456789012345678"),  // 18 digits, varied
        TC("digits_alternating_90", "909090909090909090909090909090909"),  // 33 digits
        TC("all_eights_34", "8888888888888888888888888888888888"),
        TC("all_threes_34", "3333333333333333333333333333333333"),
    )

    @Test
    fun roundTrip_allCases() {
        for (tc in testCases) {
            val original = d128_parse(tc.input)
            assertNotNull(original, "Failed to parse input \"${tc.input}\" for ${tc.name}")

            val dpd = d128_to_dpd128(original)
            val decoded = d128_from_dpd128(dpd)

            assertTrue(d128_bitwiseEQ(decoded, original), "Round-trip mismatch for ${tc.name}")
            assertEquals(d128_isNaN(original), d128_isNaN(decoded), "isNaN mismatch in ${tc.name}")
            assertEquals(d128_isSignaling(original), d128_isSignaling(decoded), "isSignaling mismatch in ${tc.name}")
            assertEquals(d128_isInfinite(original), d128_isInfinite(decoded), "isInfinite mismatch in ${tc.name}")
            assertEquals(d128_isZero(original), d128_isZero(decoded), "isZero mismatch in ${tc.name}")
            assertEquals(d128_signFlag(original), d128_signFlag(decoded), "signFlag mismatch in ${tc.name}")
            if (d128_isFiniteNonzero(original)) {
                assertEquals(d128_qExp(original), d128_qExp(decoded), "qExp mismatch in ${tc.name}")
            }
            if (d128_isNaN(original)) {
                assertEquals(d128_nanPayload(original), d128_nanPayload(decoded), "NaN payload mismatch in ${tc.name}")
            }
        }
    }

    /*
     Bit-exact known vectors using IBM dectest hex strings. Each KV carries the
     expected wire form (`#` + 32 hex digits) and a string spelling of the value.
     We:
       1. Parse the hex into a U128.
       2. Decode it to a D128.
       3. Verify the decoded value matches what we get by parsing the string spelling.
       4. Re-encode and verify we get back the same bit pattern.

     The hex strings below are derived from the DPD encoding rules — easy cases
     useful for catching byte-order / declet-packing mistakes.
    */
    private class KV(val name: String, val hex: String, val valueStr: String)

    // Derivation cheat-sheet for +0 with qExp=0:
    //   sign=0, biased qExp = 6176 = 0x1820
    //   biased exponent MSBs (bits 13..12) = 0b01
    //   biased exponent LSBs (12 bits) = 0x820
    //   leading digit d0 = 0 (Case A)
    //   gPrefix = (01 << 3) | 000 = 0b01000 = 8
    //   gField  = (8 << 12) | 0x820 = 0x8820
    //   signCombo = 0x8820
    //   dpdHi = 0x8820 << 46 = 0x2208_0000_0000_0000
    //   dpdLo = 0
    private val knownVectors = arrayOf(
        KV("posZero_q0", "#22080000000000000000000000000000", "0"),
        KV("negZero_q0", "#A2080000000000000000000000000000", "-0"),

        // +Infinity: G[0:4] = 11110 -> top byte = 0x78
        KV("posInfinity", "#78000000000000000000000000000000", "Infinity"),
        KV("negInfinity", "#F8000000000000000000000000000000", "-Infinity"),

        // +qNaN (zero payload): G[0:5] = 111110 -> top byte = 0x7C
        KV("posQNaN", "#7C000000000000000000000000000000", "NaN"),
        KV("negQNaN", "#FC000000000000000000000000000000", "-NaN"),
        // +sNaN (zero payload): G[0:5] = 111111 -> top byte = 0x7E
        KV("posSNaN", "#7E000000000000000000000000000000", "sNaN"),
        KV("negSNaN", "#FE000000000000000000000000000000", "-sNaN"),
    )

    @Test
    fun knownVectors() {
        for (tc in knownVectors) {
            val dpdExpected = dpd128ParseDecTestHex(tc.hex)
            assertNotNull(dpdExpected, "Failed to parse hex \"${tc.hex}\" for ${tc.name}")

            // Decode the wire form, then parse the string spelling, and check they match.
            val decodedFromHex = d128_from_dpd128(dpdExpected)
            val parsedFromString = d128_parse(tc.valueStr)
            assertNotNull(parsedFromString, "Failed to parse value \"${tc.valueStr}\" for ${tc.name}")
            assertTrue(d128_bitwiseEQ(decodedFromHex, parsedFromString), "decode vs. string-parse mismatch for ${tc.name}")

            // Re-encode and check that we recover the same bits.
            assertEquals(dpdExpected, d128_to_dpd128(parsedFromString), "re-encode mismatch for ${tc.name}")
        }
    }

    /*
     Parser tests for dpd128ParseDecTestHex itself — verify malformed input is
     rejected and well-formed input is parsed correctly.
    */
    private class HexTC(val name: String, val input: String, val expected: U128?)   // expected null: the parser rejects

    private val hexCases = arrayOf(
        // accepted forms
        HexTC("zero", "#00000000000000000000000000000000", U128(0L, 0L)),
        HexTC("one", "#00000000000000000000000000000001", U128(1L, 0L)),
        HexTC("lowercase_hex", "#bc92000000000000000000000000abcd", U128(0x0000_0000_0000_ABCDuL.toLong(), 0xBC92_0000_0000_0000uL.toLong())),
        HexTC("uppercase_hex", "#BC92000000000000000000000000ABCD", U128(0x0000_0000_0000_ABCDuL.toLong(), 0xBC92_0000_0000_0000uL.toLong())),
        HexTC("mixed_case_hex", "#291a7e63609Fe32501E21199F946252B", U128(0x01E2_1199_F946_252BuL.toLong(), 0x291A_7E63_609F_E325uL.toLong())),
        HexTC("all_ones", "#FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF", U128(0xFFFF_FFFF_FFFF_FFFFuL.toLong(), 0xFFFF_FFFF_FFFF_FFFFuL.toLong())),

        // rejected forms
        HexTC("rejected_empty", "", null),
        HexTC("rejected_missing_hash", "00000000000000000000000000000000", null),
        HexTC("rejected_wrong_prefix", "$00000000000000000000000000000000", null),
        HexTC("rejected_too_short", "#0000000000000000000000000000000", null),
        HexTC("rejected_too_long", "#000000000000000000000000000000000", null),
        HexTC("rejected_brackets", "#[0000000000000000000000000000000]", null),
        HexTC("rejected_comma", "#0000000000000000,0000000000000000", null),
        HexTC("rejected_non_hex_char_first_half", "#0000000000000G000000000000000000", null),
        HexTC("rejected_non_hex_char_second_half", "#0000000000000000000000000000000G", null),
    )

    @Test
    fun parseDecTestHex_allCases() {
        for (tc in hexCases) {
            assertEquals(tc.expected, dpd128ParseDecTestHex(tc.input), "parse result mismatch for ${tc.name}")
        }
    }
}
