// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Exception754.EXC754_DIVISION_BY_ZERO
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import com.decimal128.kotlin.internal.core.Exception754.EXC754_OVERFLOW
import com.decimal128.kotlin.internal.core.Exception754.EXC754_UNDERFLOW
import com.decimal128.kotlin.internal.core.Flags

// One parsed dectest line: id, operation, up to three operand strings, expected
// result string, and the conditions (flag names) the operation is expected to
// raise. Operand/result strings are kept verbatim; conversion to Decimal128 is
// deferred to the runner.
class DectestCase private constructor(
    val text: String,
    val id: String,
    val operation: String,
    val operand1Str: String,
    val operand2Str: String?,
    val operand3Str: String?,
    val resultStr: String,
    val conditions: List<String>,
    val env: DectestEnv
) {

    // Build a fresh Flags matching the conditions on this case.
    internal fun makeExpectedFlags(): Flags {
        return conditionsToFlags(conditions)
    }

    companion object {

        // ----- Condition decode -----

        val CONDITION_SET: Set<String> = setOf(
            "clamped", "conversion_syntax", "division_by_zero", "division_impossible",
            "division_undefined", "inexact", "insufficient_storage", "invalid_context",
            "invalid_operation", "lost_digits", "overflow", "rounded", "subnormal", "underflow"
        )

        // Map a recognized condition to an Exception754 code, or -1 if it has no
        // flag counterpart in this library (clamped, rounded, subnormal, …).
        private fun exception(condition: String): Int {
            return when (condition) {
                "invalid_operation", "division_undefined", "division_impossible", "conversion_syntax" ->
                    EXC754_INVALID_OPERATION
                "division_by_zero" -> EXC754_DIVISION_BY_ZERO
                "overflow" -> EXC754_OVERFLOW
                "underflow" -> EXC754_UNDERFLOW
                "inexact" -> EXC754_INEXACT
                else -> -1
            }
        }

        internal fun conditionsToFlags(conditions: List<String>): Flags {
            val f = Flags()
            for (c in conditions) {
                val e = exception(c.lowercase())
                if (e >= 0) {
                    f.set(e)
                }
            }
            return f
        }

        // ----- Parsing -----

        // Parse a single dectest test line (already stripped of `--` comments). The
        // caller must have determined the line is a test case (contains `->`).
        fun parse(line: String, env: DectestEnv): DectestCase {
            val arrow = line.indexOf("->")
            if (arrow < 0) {
                throw RuntimeException("not a test case (no '->'): $line")
            }
            val lhs = line.substring(0, arrow)
            val rhs = line.substring(arrow + 2)

            // LHS: "<id> <op> <operandText...>"
            val lhsTokens = splitWhitespaceLimit(lhs, 3)
            if (lhsTokens.size < 3) {
                throw RuntimeException("bad test case (need id op operands): $line")
            }
            val id = lhsTokens[0]
            val operation = lhsTokens[1]
            val operandText = lhsTokens[2]

            val operands = extractOperands(operandText, 3)
            if (operands.isEmpty()) {
                throw RuntimeException("missing operand1 in: $line")
            }

            val rhsTrimmed = RosettaText.trim(rhs)
            val rhsTokens = extractOperands(rhsTrimmed, 1)
            if (rhsTokens.isEmpty()) {
                throw RuntimeException("missing result in: $line")
            }
            val resultStr = rhsTokens[0]

            // Conditions are unquoted identifiers anywhere on the RHS, lower-cased
            // and intersected with the known set.
            val conditions = ArrayList<String>()
            for (tok in RosettaText.splitWhitespace(rhsTrimmed)) {
                val low = tok.lowercase()
                if (CONDITION_SET.contains(low)) {
                    conditions.add(low)
                }
            }

            return DectestCase(
                line, id, operation,
                operands[0],
                if (operands.size > 1) operands[1] else null,
                if (operands.size > 2) operands[2] else null,
                resultStr, conditions, env
            )
        }

        // ----- Tokenizers -----

        // Split `s` on whitespace into at most `limit` tokens; the final token
        // retains any trailing text (including embedded whitespace) verbatim.
        private fun splitWhitespaceLimit(s: String, limit: Int): List<String> {
            val result = ArrayList<String>()
            var i = 0
            val end = s.length

            while (i < end && result.size < limit - 1) {
                while (i < end && isWs(s[i])) {
                    i += 1
                }
                if (i >= end) {
                    break
                }
                val start = i
                while (i < end && !isWs(s[i])) {
                    i += 1
                }
                result.add(s.substring(start, i))
            }

            while (i < end && isWs(s[i])) {
                i += 1
            }
            if (i < end) {
                result.add(RosettaText.trim(s.substring(i, end)))
            }
            return result
        }

        // Extract up to `max` operands from a whitespace-separated string. Tokens
        // may be single-/double-quoted (with doubled quote as a literal) or bare.
        private fun extractOperands(text: String, max: Int): List<String> {
            val result = ArrayList<String>()
            var i = 0
            val n = text.length
            while (i < n && result.size < max) {
                while (i < n && isWs(text[i])) {
                    i += 1
                }
                if (i >= n) {
                    break
                }
                val (value, next) = parseQuotedToken(text, i)
                result.add(value)
                i = next
            }
            return result
        }

        // Parse one token starting at index `start`; returns the unquoted value and
        // the index immediately past it.
        private fun parseQuotedToken(s: String, start: Int): Pair<String, Int> {
            val n = s.length
            if (start >= n) {
                return Pair("", start)
            }
            val first = s[start]

            if (first != '\'' && first != '"') {
                var i = start
                while (i < n && !isWs(s[i])) {
                    i += 1
                }
                return Pair(s.substring(start, i), i)
            }

            val quote = first
            val sb = StringBuilder()
            var i = start + 1
            while (i < n) {
                val c = s[i]
                if (c == quote) {
                    if (i + 1 < n && s[i + 1] == quote) {
                        sb.append(quote)
                        i += 2
                        continue
                    }
                    return Pair(sb.toString(), i + 1)
                }
                sb.append(c)
                i += 1
            }
            throw RuntimeException("unterminated quoted token: " + s.substring(start))
        }

        private fun isWs(c: Char): Boolean {
            return c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\u000C' || c == '\u000B'
        }
    }
}
