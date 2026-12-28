// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.internal.core.Exception754.EXC754_DIVISION_BY_ZERO
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import com.decimal128.kotlin.internal.core.Exception754.EXC754_OVERFLOW
import com.decimal128.kotlin.internal.core.Exception754.EXC754_UNDERFLOW
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_AWAY
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_NEGATIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_POSITIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.Flags
import com.decimal128.kotlin.internal.primitive.impossible
import com.decimal128.kotlin.internal.core.ROUND_AWAY_FROM_ZERO
import com.decimal128.kotlin.internal.core.ROUND_05_UP

// Rosetta — shared rendering helpers used by all parsers when they build a
// RosettaCase. Kept in one place so the canonical vocabulary (rounding names,
// flag letters) is identical across sources.
object RosettaRender {

    // A ROUND_ code → its canonical SCREAMING_SNAKE name, the vocabulary stored
    // in RosettaCase.rounding.
    fun roundName(r: Int): String {
        if (r == ROUND_TIES_TO_EVEN) {
            return "TIES_TO_EVEN"
        }
        if (r == ROUND_TIES_TO_AWAY) {
            return "TIES_TO_AWAY"
        }
        if (r == ROUND_TOWARD_ZERO) {
            return "TOWARD_ZERO"
        }
        if (r == ROUND_TOWARD_POSITIVE) {
            return "TOWARD_POSITIVE"
        }
        if (r == ROUND_TOWARD_NEGATIVE) {
            return "TOWARD_NEGATIVE"
        }
        if (r == ROUND_AWAY_FROM_ZERO) {
            return "AWAY_FROM_ZERO"
        }
        if (r == ROUND_05_UP) {
            return "05_UP"
        }
        impossible("unmapped Round: $r")
    }

    // Inverse of roundName: the canonical SCREAMING_SNAKE name → a ROUND_ code.
    fun round(name: String): Int {
        return when (name) {
            "TIES_TO_EVEN" -> ROUND_TIES_TO_EVEN
            "TIES_TO_AWAY" -> ROUND_TIES_TO_AWAY
            "TOWARD_ZERO" -> ROUND_TOWARD_ZERO
            "TOWARD_POSITIVE" -> ROUND_TOWARD_POSITIVE
            "TOWARD_NEGATIVE" -> ROUND_TOWARD_NEGATIVE
            "AWAY_FROM_ZERO" -> ROUND_AWAY_FROM_ZERO
            "05_UP" -> ROUND_05_UP
            else -> impossible("unknown rounding name: '$name'")
        }
    }

    // Render a set of exception *letters* (any order) to the canonical xuozi flag
    // string, by setting the bits on a Flags and rendering through the one
    // function (§4) — never by hand-concatenating. Unknown letters are a hard
    // error (parser drift).
    fun flagLetters(letters: String): String {
        val f = Flags()
        var i = 0
        val n = letters.length
        while (i < n) {
            val ch = letters[i]
            when (ch) {
                'x' -> f.set(EXC754_INEXACT)
                'u' -> f.set(EXC754_UNDERFLOW)
                'o' -> f.set(EXC754_OVERFLOW)
                'z' -> f.set(EXC754_DIVISION_BY_ZERO)
                'i' -> f.set(EXC754_INVALID_OPERATION)
                else -> impossible("unknown exception letter '$ch' in '$letters'")
            }
            i += 1
        }
        return f.exceptionLetters()
    }
}
