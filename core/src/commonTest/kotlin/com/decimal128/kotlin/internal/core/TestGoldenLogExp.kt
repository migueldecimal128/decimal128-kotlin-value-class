// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.interchange.d128_from_bid128
import com.decimal128.kotlin.internal.math.d128_log_ctx
import com.decimal128.kotlin.internal.math.d128_log10_ctx
import com.decimal128.kotlin.internal.math.d128_exp10_ctx
import com.decimal128.kotlin.internal.math.d128_exp_ctx
import com.decimal128.kotlin.internal.core.bid128ParseIntelHex
import com.decimal128.kotlin.internal.core.Exception754.EXC754_DIVISION_BY_ZERO
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import com.decimal128.kotlin.internal.core.Exception754.EXC754_OVERFLOW
import com.decimal128.kotlin.internal.core.Exception754.EXC754_UNDERFLOW
import com.decimal128.kotlin.internal.core.Exception754.exc754Mask
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

// Bit-for-bit regression against the Kotlin-legacy ln/log10/exp/exp10 output
// (golden/kotlin_logexp.txt, Intel readtest.in format with Kotlin RESULT/FLAGS).
// Each case runs with the line's rounding mode; value (bitwiseEQ) and flags must
// match exactly. This is the faithful-port oracle for the transcendentals.

private val ROUNDING_MAP = intArrayOf(
    ROUND_TIES_TO_EVEN, ROUND_TOWARD_NEGATIVE, ROUND_TOWARD_POSITIVE,
    ROUND_TOWARD_ZERO, ROUND_TIES_TO_AWAY
)

private class GoldenCase(val text: String, val rounding: Int, val op1: Decimal128, val expected: Decimal128, val expFlags: Long)

// Golden lines whose Kotlin result is wrong, with the correct BID result (Swift
// TestGoldenLogExp.kotlinErrors; D48KotlinWorkOrder.md K-15). exp of a tiny
// positive x under round-toward-positive: e^x > 1, so the result is the next
// decimal128 above 1 (1.000…001, coefficient 10^33 + 1), not 1. Kotlin's 38-digit
// exp rounded 1 + x to exactly 1; the multiple-precision exp rounds it correctly.
private val KOTLIN_ERRORS: Map<String, String> = mapOf(
    "bid128_exp 2 [00000000000000000000000000000001] [2ffe314dc6448d9338c15b0a00000000] 20" to
        "[2ffe314dc6448d9338c15b0a00000001]",
    "bid128_exp 2 [00000000000000000000000000000003] [2ffe314dc6448d9338c15b0a00000000] 20" to
        "[2ffe314dc6448d9338c15b0a00000001]",
    "bid128_exp 2 [0000106f4216d9dbbd95c90355555555] [2ffe314dc6448d9338c15b0a00000000] 20" to
        "[2ffe314dc6448d9338c15b0a00000001]",
    "bid128_exp 2 [00420000000000000000000000000001] [2ffe314dc6448d9338c15b0a00000000] 20" to
        "[2ffe314dc6448d9338c15b0a00000001]",
    "bid128_exp 2 [00420000000000000000000000000003] [2ffe314dc6448d9338c15b0a00000000] 20" to
        "[2ffe314dc6448d9338c15b0a00000001]",
)

private fun flagsFromByte(fr: Int): Long {
    var bits = 0L
    if ((fr and 0x01) != 0) {
        bits = bits or exc754Mask(EXC754_INVALID_OPERATION)
    }
    if ((fr and 0x04) != 0) {
        bits = bits or exc754Mask(EXC754_DIVISION_BY_ZERO)
    }
    if ((fr and 0x08) != 0) {
        bits = bits or exc754Mask(EXC754_OVERFLOW)
    }
    if ((fr and 0x10) != 0) {
        bits = bits or exc754Mask(EXC754_UNDERFLOW)
    }
    if ((fr and 0x20) != 0) {
        bits = bits or exc754Mask(EXC754_INEXACT)
    }
    return bits
}

private fun loadGolden(op: String): List<GoldenCase> {
    val text = loadTestResourceAsString("/golden/kotlin_logexp.txt") ?: fail("golden resource missing")
    val cases = ArrayList<GoldenCase>()
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("--")) {
            continue
        }
        val t = line.split(Regex("\\s+"))
        // <op> <rounding> [<op1>] [<res>] <flags>
        if (t.size < 5 || t[0] != op) {
            continue
        }
        val rounding = ROUNDING_MAP[t[1].toInt()]
        val op1Bid = bid128ParseIntelHex(t[2])!!
        val resBid = bid128ParseIntelHex(t[3])!!
        val expFlags = flagsFromByte(t[4].toInt(16))
        cases.add(GoldenCase(t.joinToString(" "), rounding, d128_from_bid128(op1Bid), d128_from_bid128(resBid), expFlags))
    }
    return cases
}

private fun runGolden(op: String, fn: (Decimal128, Context) -> Decimal128) {
    val cases = loadGolden(op)
    assertTrue(cases.isNotEmpty(), "no golden cases for $op")
    var fails = 0
    var corrected = 0
    val sb = StringBuilder()
    for (c in cases) {
        val ctx = ieee754().withRounding(c.rounding)
        val actual = fn(c.op1, ctx)
        var expected = c.expected
        val fix = KOTLIN_ERRORS[c.text]
        if (fix != null) {
            expected = d128_from_bid128(bid128ParseIntelHex(fix)!!)
            corrected += 1
        }
        val valuesMatch = d128_bitwiseEQ(actual, expected)
        val flagsMatch = ctx.flags.raw() == c.expFlags
        if (!valuesMatch || !flagsMatch) {
            fails += 1
            if (fails <= 5) {
                sb.append("\n  ").append(op).append(" mismatch: ").append(c.text)
            }
        }
    }
    println("=== golden $op: ${cases.size} cases, $corrected Kotlin errors corrected, $fails mismatched ===")
    assertEquals(0, fails, "golden $op: $fails/${cases.size} mismatched$sb")
    val listed = KOTLIN_ERRORS.keys.count { it.startsWith("$op ") }
    assertEquals(listed, corrected, "golden $op: corrections applied")
}

class TestGoldenLogExp {

    @Test
    fun log() {
        runGolden("bid128_log", ::d128_log_ctx)
    }

    @Test
    fun log10() {
        runGolden("bid128_log10", ::d128_log10_ctx)
    }

    @Test
    fun exp() {
        runGolden("bid128_exp", ::d128_exp_ctx)
    }

    @Test
    fun exp10() {
        runGolden("bid128_exp10", ::d128_exp10_ctx)
    }
}
