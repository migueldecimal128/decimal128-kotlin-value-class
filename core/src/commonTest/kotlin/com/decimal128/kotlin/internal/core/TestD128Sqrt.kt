// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_EQ
import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.d128_format
import kotlin.test.Test
import kotlin.test.assertTrue

// d128_sqrt — IEEE 754-2019 §5.4.1 squareRoot.
//
// The value/flags coverage — exact perfect squares, the special non-finite /
// negative dispatch, and the correctly-rounded reference table (Python decimal,
// 34-digit ties-to-even) — now lives as native Rosetta cases in
// resources/rosetta/native/sqrt.txt.
//
// What remains here is genuinely structural, not an (op, operands, result)
// tuple: the directed-rounding bracket property over a large pseudo-random
// sweep. (root−1ulp)² rounded toward zero and (root+1ulp)² rounded toward +∞
// must straddle the radicand. Directed rounding only widens the bracket, so a
// correctly-rounded root never false-fails; a root off by >1 ulp is still
// caught.
class TestD128Sqrt {

    private val bracketCases = arrayOf(
        "1", "2", "3", "4", "5", "7", "11", "1.5", "0.5", "0.25",
        "1E-100", "1E+100", "1E-6000", "1E+6000", "7E-5000", "3E+5000",
        "1234567890123456789012345678901234",
        "9999999999999999999999999999999999",
        "1000000000000000000000000000000000",
        "9.999999999999999999999999999999999E+6144", "1E-6143",
    )

    @Test
    fun testBracketFixed() {
        for (s in bracketCases) bracket(s)
    }

    @Test
    fun testBracketPseudoRandom() {
        // Deterministic LCG — reproducible.
        var state = 0x2545F4914F6CDD1DuL
        fun next(): ULong {
            state = state * 6364136223846793005uL + 1442695040888963407uL
            return state
        }
        repeat(20000) {
            val digitLen = (next() % 34uL).toInt() + 1
            val sb = StringBuilder()
            sb.append('1' + (next() % 9uL).toInt())        // 1-9
            for (d in 1 until digitLen) {
                sb.append('0' + (next() % 10uL).toInt())   // 0-9
            }
            val exp = (next() % (6111uL + 6176uL)).toLong() - 6176
            bracket("${sb}E$exp")
        }
    }

    /// A correctly-rounded sqrt s of r satisfies (s−1ulp)² ≤ r ≤ (s+1ulp)².
    /// The squares are rounded outward (minus toward zero, plus toward +∞)
    /// so the bracket only ever widens — no false failures, while a root off
    /// by more than 1 ulp still escapes the bracket.
    private fun bracket(s: String) {
        val radicand: Decimal128 = d128_parse(s)!!
        val root = d128_sqrt_tte(radicand)

        val minus = d128_nextDown_ctxnull(root, null)
        val minusSquared = d128_multiply_rnd(minus, minus, ROUND_TOWARD_ZERO)
        val plus = d128_nextUp_ctxnull(root, null)
        val plusSquared = d128_multiply_rnd(plus, plus, ROUND_TOWARD_POSITIVE)

        // "≤" is LT or EQ, i.e. compare code ≤ CMP754_EQ (excludes GT, UNORDERED).
        assertTrue(d128_cmp754Quiet(minusSquared, radicand) <= CMP754_EQ,
            "sqrt too high for $s: root=${d128_format(root, FORMAT_AUTO)}")
        assertTrue(d128_cmp754Quiet(radicand, plusSquared) <= CMP754_EQ,
            "sqrt too low for $s: root=${d128_format(root, FORMAT_AUTO)}")
    }
}
