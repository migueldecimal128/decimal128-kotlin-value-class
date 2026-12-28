// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.d128_format
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The parenthesised NaN payload — NanParenPayloadWorkOrder.md §5.
//
// "NaN(123)" is an alternative spelling of "NaN123", positional and balanced:
// the '(' must follow the word immediately, at least one digit must appear,
// and the ')' must be the last character of the input. The two spellings are
// required to produce bit-identical values, so every acceptance case here
// asserts against its bare twin rather than against a second table of expected
// encodings — the forms cannot drift apart.
//
// The reject set fails as FAILURE_PARSING_NAN, which the boundary API surfaces
// only as null; ParseStatus does not cross d128_parse.
class TestNanParenPayload {

    // Parenthesised spelling paired with the bare spelling it must equal.
    private val equivalentPairs = listOf(
        "NaN(123)" to "NaN123",
        "sNaN(5)" to "sNaN5",
        "-qNaN(7)" to "-qNaN7",
        "nan(0)" to "nan0",
        "NaN(0001)" to "NaN0001",
        "-sNaN(45)" to "-sNaN45",
    )

    private val rejects = listOf(
        "NaN()",       // no digit inside the parentheses
        "NaN(",        // unbalanced, no digit
        "NaN(1",       // unbalanced
        "NaN(1]",      // mismatched closer
        "NaN(1)2(3)",  // the legacy base read this as payload 123; not this form
        "NaN(1)x",     // ')' is not the last character
        "NaN)1(",      // reversed
        "NaN (1)",     // '(' does not follow the word immediately
        "NaN[1]",      // square brackets are not this form
        "NaN{1}",      // curly braces are not this form
        "NaN(abc)",    // the payload alphabet is decimal digits, not strtod's
        "NaN(0x1c8)",  // likewise
        "NaN(1_2)",    // the underscore separator does not reach NaN payloads
    )

    // The spellings the restructured digit loop must not regress.
    private val bareStillAccepted = listOf(
        "NaN", "nan", "-NaN", "qNaN", "sNaN", "-sNaN",
        "NaN123", "qNaN7", "sNaN5", "-sNaN45", "NaN0",
    )

    @Test
    fun parenFormEqualsBareForm() {
        for ((paren, bare) in equivalentPairs) {
            val p = d128_parse(paren)
            val b = d128_parse(bare)
            assertNotNull(p, "d128_parse(\"$paren\") expected to succeed")
            assertNotNull(b, "d128_parse(\"$bare\") expected to succeed")
            assertTrue(d128_bitwiseEQ(p, b), "\"$paren\" and \"$bare\" must encode identically")
        }
    }

    @Test
    fun rejectsMalformedParenPayload() {
        for (input in rejects) {
            assertNull(d128_parse(input), "d128_parse(\"$input\") expected to fail, but succeeded")
        }
    }

    @Test
    fun bareSpellingsStillParse() {
        for (input in bareStillAccepted) {
            assertNotNull(d128_parse(input), "d128_parse(\"$input\") expected to succeed")
        }
    }

    // Rendering never emits parentheses — a value parsed from the parenthesised
    // form prints back in the bare form.
    @Test
    fun rendersBare() {
        assertEquals("NaN123", d128_format(d128_parseOrNaN("NaN(123)"), FORMAT_AUTO))
        assertEquals("-sNaN45", d128_format(d128_parseOrNaN("-sNaN(45)"), FORMAT_AUTO))
        assertEquals("NaN1", d128_format(d128_parseOrNaN("NaN(0001)"), FORMAT_AUTO))
        assertEquals("NaN", d128_format(d128_parseOrNaN("NaN(0)"), FORMAT_AUTO))
    }

    // The 33-digit limit counts digits AS WRITTEN, inside the parentheses
    // exactly as it counts bare ones: 34 digits is non-canonical and reads as
    // payload zero (IEEE 754-2019 §3.5.2).
    @Test
    fun digitLimitCountsAsWritten() {
        val nines33 = "9".repeat(33)
        val nines34 = "9".repeat(34)

        val paren33 = d128_parse("NaN($nines33)")
        val bare33 = d128_parse("NaN$nines33")
        assertNotNull(paren33)
        assertNotNull(bare33)
        assertTrue(d128_bitwiseEQ(paren33, bare33), "33-digit paren payload equals its bare twin")
        val payload33 = d128_nanPayload(paren33)
        assertTrue(payload33.dw0 != 0L || payload33.dw1 != 0L, "33-digit payload is kept")

        val paren34 = d128_parse("NaN($nines34)")
        assertNotNull(paren34)
        val payload34 = d128_nanPayload(paren34)
        assertTrue(
            payload34.dw0 == 0L && payload34.dw1 == 0L,
            "34-digit payload is non-canonical and reads as zero")
    }
}
