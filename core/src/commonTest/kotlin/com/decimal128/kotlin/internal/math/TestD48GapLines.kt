// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_AWAY
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_NEGATIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_POSITIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.d128_bitwiseEQ
import com.decimal128.kotlin.internal.core.d128_parse
import com.decimal128.kotlin.internal.core.loadTestResourceAsString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import com.decimal128.kotlin.internal.core.ROUND_AWAY_FROM_ZERO
import com.decimal128.kotlin.internal.core.ROUND_05_UP

// D48 gap lines (D48KotlinWorkOrder.md K-11; Java TestD48GapLines.java, Swift
// TestD48GapLines.swift). The sweep files in resources/rosetta/native comment out
// each line the D48 configuration doesn't get right, recording the Zig prototype's
// D48 answer:
//   // gap: <line with the correct result> | d48: <D48 result>
//   // pow-cohort: …   // compound-1+x: …   (punchlist bugs, same note shape)
// Kotlin has no D48: every transcendental function is computed in multiple
// precision as Go's math/decimal computes them (MultiPrecisionElementary.kt),
// correctly rounded. So on every such line Kotlin must give the line's own result,
// the correct one (bitwise: value and cohort), and never the D48 answer; the
// per-file tag counts must be the other ports'.
class TestD48GapLines {

    private val modes: Map<String, Int> = mapOf(
        "TIES_TO_EVEN" to ROUND_TIES_TO_EVEN, "TIES_TO_AWAY" to ROUND_TIES_TO_AWAY,
        "TOWARD_ZERO" to ROUND_TOWARD_ZERO, "TOWARD_POSITIVE" to ROUND_TOWARD_POSITIVE,
        "TOWARD_NEGATIVE" to ROUND_TOWARD_NEGATIVE,
        "AWAY_FROM_ZERO" to ROUND_AWAY_FROM_ZERO, "05_UP" to ROUND_05_UP
    )

    // Run one native-dialect line's operation through the Core `_rnd` entry.
    private fun evaluate(op: String, mode: Int, args: List<String>): Decimal128 {
        val x = d128_parse(args[0])!!
        return when (op) {
            "d128_exp_ctx" -> d128_exp_rnd(x, mode)
            "d128_exp10_ctx" -> d128_exp10_rnd(x, mode)
            "d128_log_ctx" -> d128_log_rnd(x, mode)
            "d128_log10_ctx" -> d128_log10_rnd(x, mode)
            "d128_logp1_ctx" -> d128_logp1_rnd(x, mode)
            "d128_log2p1_ctx" -> d128_log2p1_rnd(x, mode)
            "d128_log10p1_ctx" -> d128_log10p1_rnd(x, mode)
            "d128_expm1_ctx" -> d128_expm1_rnd(x, mode)
            "d128_exp10m1_ctx" -> d128_exp10m1_rnd(x, mode)
            "d128_pow_ctx" -> d128_pow_rnd(x, d128_parse(args[1])!!, mode)
            "d128_pown_ctx" -> d128_pown_rnd(x, args[1].toInt(), mode)
            "d128_rootn_ctx" -> d128_rootn_rnd(x, args[1].toInt(), mode)
            "d128_compound_ctx" -> d128_compound_rnd(x, args[1].toInt(), mode)
            else -> throw AssertionError("unknown op $op")
        }
    }

    // Returns the problems found; prints the counts and the first 20 incorrect lines.
    private fun check(file: String, gap: Int, powCohort: Int, compound: Int): List<String> {
        val text = loadTestResourceAsString("/native/$file")
        assertNotNull(text, "native/$file not found")
        val counts = HashMap<String, Int>()
        val diffs = ArrayList<String>()
        for (raw in text.split("\n")) {
            val line = raw.trimEnd('\r')
            val bar = line.indexOf(" | d48: ")
            val colon = line.indexOf(':')
            if (!line.startsWith("// ") || (bar < 0) || (colon < 0)) {
                continue
            }
            val tag = line.substring(3, colon)
            if (tag !in listOf("gap", "pow-cohort", "compound-1+x")) {
                continue
            }
            val body = line.substring(colon + 1, bar).trim().split(Regex("\\s+"))
            val arrow = body.indexOf("->")
            if ((arrow < 0) || (arrow + 1 >= body.size)) {
                throw AssertionError("bad note line: $line")
            }
            val want = body[arrow + 1]
            val got = evaluate(body[0], modes.getValue(body[1]), body.subList(2, arrow))
            counts[tag] = (counts[tag] ?: 0) + 1
            if (!d128_bitwiseEQ(got, d128_parse(want)!!)) {
                diffs.add("$tag: ${body.joinToString(" ")} | kotlin: $got")
            }
        }
        println("=== $file recorded D48 gaps: ${counts.toList().sortedBy { it.first }}, ${diffs.size} not correct ===")
        for (i in 0 until minOf(20, diffs.size)) {
            println("    ${diffs[i]}")
        }
        val bad = ArrayList<String>()
        if (diffs.isNotEmpty()) bad.add("$file: ${diffs.size} lines where Kotlin does not give the correct result")
        if ((counts["gap"] ?: 0) != gap) bad.add("$file: gap lines ${counts["gap"] ?: 0}, want $gap")
        if ((counts["pow-cohort"] ?: 0) != powCohort) {
            bad.add("$file: pow-cohort lines ${counts["pow-cohort"] ?: 0}, want $powCohort")
        }
        if ((counts["compound-1+x"] ?: 0) != compound) {
            bad.add("$file: compound-1+x lines ${counts["compound-1+x"] ?: 0}, want $compound")
        }
        return bad
    }

    @Test
    fun everyRecordedD48GapIsCorrect() {
        val bad = ArrayList<String>()
        // The 1,330 compound-1+x lines moved to transcendental_compound.txt (CompoundD48OnePlusXWorkOrder.md CX-6);
        // the 238 + 36 pow-cohort lines are active since PowInexactCohortWorkOrder.md.
        bad += check("transcendental_sweep.txt", 49, 0, 0)
        bad += check("transcendental_stress.txt", 350, 0, 0)
        bad += check("transcendental_pown_rootn.txt", 5, 0, 0)
        bad += check("transcendental_rootn_sweep.txt", 54, 0, 0)
        bad += check("transcendental_expm1.txt", 3, 0, 0)
        bad += check("transcendental_pow.txt", 16, 0, 0)
        assertEquals(emptyList(), bad)
    }
}
