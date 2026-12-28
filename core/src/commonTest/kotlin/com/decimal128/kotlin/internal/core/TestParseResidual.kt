// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import kotlin.test.Test
import kotlin.test.assertNull

// d128_parse — IEEE 754-2019 §5.4.2 convertFromDecimalCharacter, strict form.
//
// The (input, result) coverage — cohort-preserving finite parses, underscore
// separators, every infinity/NaN spelling and payload, and the reject set —
// now lives as native Rosetta cases in resources/rosetta/native/parse.txt.
//
// What remains here is the handful of reject cases the space-delimited native
// grammar cannot carry: an operand that IS empty or contains whitespace can't be
// written as a single native token. These pin that the strict parser rejects
// them (returns null, never a NaN-on-error).
class TestParseResidual {

    private val whitespaceRejects = arrayOf(
        "",        // empty string
        "1 ",      // trailing space after a valid number
        "nan 1",   // space between the NaN word and its payload
    )

    @Test
    fun rejectsWhitespaceOrEmpty() {
        for (input in whitespaceRejects) {
            assertNull(d128_parse(input), "d128_parse(\"$input\") expected to fail (empty/whitespace), but succeeded")
        }
    }
}
