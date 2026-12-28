// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_AWAY
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_NEGATIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_POSITIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.ROUND_AWAY_FROM_ZERO
import com.decimal128.kotlin.internal.core.ROUND_05_UP

// Parses a dectest file (or any sequence of dectest lines) into DectestCase
// values. Directive lines (`key: value`) update a running DectestEnv. Test lines
// (containing `->`) are parsed against the current env and emitted in order.
object DectestParser {

    // Parse a whole file's contents.
    fun parse(input: String): List<DectestCase> {
        return parse(input, "")
    }

    fun parse(input: String, opName: String): List<DectestCase> {
        return parseLines(RosettaText.splitLines(input), opName)
    }

    // Parse an explicit array of lines.
    fun parseLines(lines: List<String>, opName: String): List<DectestCase> {
        var env = DectestEnv()
        val out = ArrayList<DectestCase>()

        for (line in lines) {
            val raw = RosettaText.trim(stripComment(line))
            if (raw.isEmpty()) {
                continue
            }

            // Directive?  ("key: value", and not a test case)
            if (raw.contains(":") && !raw.contains("->")) {
                env = applyDirective(env, raw)
                continue
            }

            // Test case?
            if (env.isValid() && raw.contains("->")) {
                val c = DectestCase.parse(raw, env)

                // Drop encoding-placeholder cases.
                if (c.operand1Str == "#") {
                    continue
                }
                if (c.operand2Str == "#") {
                    continue
                }
                if (c.operand3Str == "#") {
                    continue
                }

                if (opName.isEmpty() || c.operation == opName) {
                    out.add(c)
                }
            }
            // Anything else: ignored.
        }
        return out
    }

    // ----- Directives -----

    private fun applyDirective(env: DectestEnv, line: String): DectestEnv {
        val colon = line.indexOf(':')
        if (colon < 0) {
            return env
        }
        val key = RosettaText.trim(line.substring(0, colon)).lowercase()
        val value = RosettaText.trim(line.substring(colon + 1)).lowercase()

        val next = env.copy()
        when (key) {
            "extended" -> next.extended = value == "1"
            "clamp" -> next.clamp = value == "1"
            "precision" -> next.precision = parseIntOrKeep(value, next.precision)
            "maxexponent" -> next.maxExp = parseIntOrKeep(value, next.maxExp)
            "minexponent" -> next.minExp = parseIntOrKeep(value, next.minExp)
            "rounding" -> next.rounding = roundingFromDectestName(value)
            else -> {} // unknown directive: ignore
        }
        return next
    }

    private fun parseIntOrKeep(value: String, fallback: Int): Int {
        return value.toIntOrNull() ?: fallback
    }

    // Map a dectest rounding-mode name to a ROUND_ code, or null for modes the
    // library doesn't implement (the parser uses null to skip later cases).
    fun roundingFromDectestName(name: String): Int? {
        return when (name.lowercase()) {
            "half_even" -> ROUND_TIES_TO_EVEN
            "half_up" -> ROUND_TIES_TO_AWAY
            "ceiling" -> ROUND_TOWARD_POSITIVE
            "floor" -> ROUND_TOWARD_NEGATIVE
            "down" -> ROUND_TOWARD_ZERO
            "up" -> ROUND_AWAY_FROM_ZERO
            "05up" -> ROUND_05_UP
            "half_down" -> null
            else -> throw RuntimeException("unsupported dectest rounding mode: '$name'")
        }
    }

    // Strip a trailing `--` comment, if any: the leftmost `--` outside a single- or
    // double-quoted operand (dqbas504 toSci '--1', dqbas555 toSci '1E--1';
    // RosettaHarnessAlignmentWorkOrder.md Phase 4). A doubled quote toggles twice.
    private fun stripComment(line: String): String {
        var quote: Char? = null
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (quote == null) {
                if (c == '\'' || c == '"') {
                    quote = c
                } else if (c == '-' && i + 1 < line.length && line[i + 1] == '-') {
                    return line.substring(0, i)
                }
            } else if (c == quote) {
                quote = null
            }
            i += 1
        }
        return line
    }
}
