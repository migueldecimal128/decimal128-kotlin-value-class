// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.interchange.d128_from_bid128
import com.decimal128.kotlin.internal.interchange.d128_to_bid128
import com.decimal128.kotlin.internal.primitive.U128
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/*
 Round-trip tests for bid128Encode / bid128Decode.

 Strategy:
 1. Round-trip from string: parse via d128_parse(D128), encode to BID,
    decode back, verify bitwiseEQ.
 2. Bit-exact known vectors using Intel BID hex format: parse the hex into
    a UInt128, decode to D128, re-encode and compare against the
    original hex bit pattern.

 Intel hex format examples:
   "[bc92000000000000,0000000000000000]"  comma-separated, 35 chars
   "[291a7e63609fe32501e21199f946252b]"   single run, 34 chars
*/
class TestBid128RoundTrip {

    private class TC(val name: String, val input: String)

    private val testCases = arrayOf(
        // ----- zeros -----
        TC("posZero_q0", "0"),
        TC("negZero_q0", "-0"),
        TC("posZero_q_neg1", "0.0"),
        TC("posZero_q_neg2", "0.00"),
        TC("posZero_q_min", "0E-6176"),
        TC("posZero_q_max", "0E+6111"),
        TC("negZero_q_min", "-0E-6176"),
        TC("negZero_q_max", "-0E+6111"),

        // ----- small finite values (Case A: leading bits fit in 3 bits) -----
        TC("one", "1"),
        TC("negOne", "-1"),
        TC("two", "2"),
        TC("seven", "7"),
        TC("oneDotZero", "1.0"),
        TC("oneDotZeroZero", "1.00"),
        TC("tenE5", "1E+5"),
        TC("negTenE5", "-1E+5"),

        // ----- Case A vs Case B boundary -----
        // BID switches to "Case B" encoding when the top 3 bits of the
        // coefficient prefix would be >= 100 (binary). For a 113-bit coeff
        // with bit 113 == 1, that means coeff has its bit 113 set.
        TC("coeff_bit113_set", "10384593717069655257060992658440192"),  // 2^113 region

        // ----- digit-length boundaries -----
        TC("eighteen_nines", "999999999999999999"),
        TC("nineteen_ones", "1111111111111111111"),
        TC("thirtyThree_nines", "999999999999999999999999999999999"),

        // ----- 34-digit max coefficient (10^34 - 1, the largest canonical) -----
        TC("max34_nines", "9999999999999999999999999999999999"),
        TC("neg_max34_nines", "-9999999999999999999999999999999999"),
        TC("max34_q_max", "9999999999999999999999999999999999E+6111"),
        TC("neg_max34_q_max", "-9999999999999999999999999999999999E+6111"),

        // ----- arbitrary multi-precision values -----
        TC("pi_34digits", "3.141592653589793238462643383279503"),
        TC("e_34digits", "2.718281828459045235360287471352662"),
        TC("varied_digits_34", "1234567890123456789012345678901234"),

        // ----- qExp extremes -----
        TC("one_q_max", "1E+6111"),
        TC("one_q_min", "1E-6176"),

        // ----- specials -----
        TC("posInfinity", "Infinity"),
        TC("negInfinity", "-Infinity"),
        TC("posQNaN", "NaN"),
        TC("negQNaN", "-NaN"),
        TC("posSNaN", "sNaN"),
        TC("negSNaN", "-sNaN"),

        // ----- NaN with payloads (digits after NaN/sNaN) -----
        TC("qnan_payload_1", "NaN1"),
        TC("qnan_payload_12345", "NaN12345"),
        TC("snan_payload_12345", "sNaN12345"),
        TC("negQnan_payload_12345", "-NaN12345"),
        TC("negSnan_payload_12345", "-sNaN12345"),
        TC("qnan_payload_18digit", "NaN123456789012345678"),
        TC("qnan_payload_19digit", "NaN1234567890123456789"),  // forces hi-half population
        TC("qnan_payload_max33digit", "NaN999999999999999999999999999999999"),
        TC("snan_payload_max33digit", "sNaN999999999999999999999999999999999"),
        TC("qnan_payload_leading_eight", "NaN800000000000000000000000000000000"),
        TC("qnan_payload_leading_nine", "NaN900000000000000000000000000000000"),
    )

    @Test
    fun roundTrip_allCases() {
        for (tc in testCases) {
            val original = d128_parse(tc.input)
            assertNotNull(original, "Failed to parse input \"${tc.input}\" for ${tc.name}")

            val bid = d128_to_bid128(original)
            val decoded = d128_from_bid128(bid)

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
     Bit-exact known vectors using Intel BID hex strings. Each KV carries the
     expected wire form (hex) and a string spelling of the value. We:
       1. Parse the hex into a U128.
       2. Decode it to a D128.
       3. Verify the decoded value matches what we get by parsing the string spelling.
       4. Re-encode and verify we get back the same bit pattern.

     The hex strings below are derived from the BID encoding rules — easy cases
     useful for catching byte-order / field-position regressions.
    */
    private class KV(val name: String, val hex: String, val valueStr: String)

    // Derivation cheat-sheet for finite Case A values:
    //   biased qExp = qExp - (-6176) = qExp + 6176
    //   For qExp=0 (most "integer" forms): biased = 6176 = 0x1820.
    //   G = (biased << 3) | top3coeff = 0x1820 << 3 = 0xC100 (with top3coeff=0)
    //   hiWord = sign<<63 | G<<46 | (coeff>>64 & 0x3FFF_FFFF_FFFF)
    //          = (for +0) 0xC100 << 46 = 0x3040_0000_0000_0000
    //          = (for -0) 0xB040_0000_0000_0000 (sign bit set) -> 0xB040...
    private val knownVectors = arrayOf(
        // +0 with qExp=0 -> hiWord = 0x3040_0000_0000_0000
        KV("posZero_q0", "[30400000000000000000000000000000]", "0"),
        KV("negZero_q0", "[B0400000000000000000000000000000]", "-0"),

        // +1 with qExp=0 -> hiWord = 0x3040_0000_0000_0000, loWord = 1
        KV("posOne_q0", "[30400000000000000000000000000001]", "1"),
        KV("negOne_q0", "[B0400000000000000000000000000001]", "-1"),

        // +Infinity: G[0:4] = 11110 -> top byte = 0x78
        KV("posInfinity", "[78000000000000000000000000000000]", "Infinity"),
        KV("negInfinity", "[F8000000000000000000000000000000]", "-Infinity"),

        // +qNaN (zero payload): G[0:5] = 111110 -> top byte = 0x7C
        KV("posQNaN", "[7C000000000000000000000000000000]", "NaN"),
        KV("negQNaN", "[FC000000000000000000000000000000]", "-NaN"),
        // +sNaN (zero payload): G[0:5] = 111111 -> top byte = 0x7E
        KV("posSNaN", "[7E000000000000000000000000000000]", "sNaN"),
        KV("negSNaN", "[FE000000000000000000000000000000]", "-sNaN"),

        // Comma-separated form (35 chars). Same value as posOne_q0.
        KV("posOne_q0_commaForm", "[3040000000000000,0000000000000001]", "1"),

        // qNaN with payload = 1 (low bit set in the low word).
        KV("qnan_payload_1", "[7C000000000000000000000000000001]", "NaN1"),

        // sNaN with payload = 12345 (0x3039).
        KV("snan_payload_12345", "[7E000000000000000000000000003039]", "sNaN12345"),
    )

    @Test
    fun knownVectors() {
        for (tc in knownVectors) {
            val bidExpected = bid128ParseIntelHex(tc.hex)
            assertNotNull(bidExpected, "Failed to parse hex \"${tc.hex}\" for ${tc.name}")

            // Decode the wire form, then parse the string spelling, and check they match.
            val decodedFromHex = d128_from_bid128(bidExpected)
            val parsedFromString = d128_parse(tc.valueStr)
            assertNotNull(parsedFromString, "Failed to parse value \"${tc.valueStr}\" for ${tc.name}")
            assertTrue(d128_bitwiseEQ(decodedFromHex, parsedFromString), "decode vs. string-parse mismatch for ${tc.name}")

            // Re-encode and check that we recover the same bits.
            assertEquals(bidExpected, d128_to_bid128(parsedFromString), "re-encode mismatch for ${tc.name}")
        }
    }

    /*
     Parser tests for bid128ParseIntelHex itself — verify malformed input is
     rejected and well-formed input is parsed correctly in both spellings.
    */
    private class HexTC(val name: String, val input: String, val expected: U128?)   // expected null: the parser rejects

    private val hexCases = arrayOf(
        // accepted forms
        HexTC("zero_single", "[00000000000000000000000000000000]", U128(0L, 0L)),
        HexTC("zero_comma", "[0000000000000000,0000000000000000]", U128(0L, 0L)),
        HexTC("one_single", "[00000000000000000000000000000001]", U128(1L, 0L)),
        HexTC("one_comma", "[0000000000000000,0000000000000001]", U128(1L, 0L)),
        HexTC("lowercase_hex", "[bc92000000000000,0000000000000000]", U128(0L, 0xBC92_0000_0000_0000uL.toLong())),
        HexTC("uppercase_hex", "[BC92000000000000,0000000000000000]", U128(0L, 0xBC92_0000_0000_0000uL.toLong())),
        HexTC("mixed_case_hex", "[291a7e63609Fe325,01E21199F946252B]", U128(0x01E2_1199_F946_252BuL.toLong(), 0x291A_7E63_609F_E325uL.toLong())),
        HexTC("all_ones", "[FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF]", U128(0xFFFF_FFFF_FFFF_FFFFuL.toLong(), 0xFFFF_FFFF_FFFF_FFFFuL.toLong())),

        // rejected forms
        HexTC("rejected_empty", "", null),
        HexTC("rejected_missing_open", "30400000000000000000000000000000]", null),
        HexTC("rejected_missing_close", "[30400000000000000000000000000000", null),
        HexTC("rejected_no_brackets", "30400000000000000000000000000000", null),
        HexTC("rejected_too_short", "[3040000000000000000000000000000]", null),
        HexTC("rejected_too_long", "[304000000000000000000000000000000]", null),
        HexTC("rejected_comma_wrong_pos", "[304000000000000,00000000000000000]", null),
        HexTC("rejected_non_hex_char", "[30400000000000G00000000000000000]", null),
        HexTC("rejected_non_hex_comma_form", "[3040000000000000,000000000000000G]", null),
    )

    @Test
    fun parseIntelHex_allCases() {
        for (tc in hexCases) {
            assertEquals(tc.expected, bid128ParseIntelHex(tc.input), "parse result mismatch for ${tc.name}")
        }
    }
}
