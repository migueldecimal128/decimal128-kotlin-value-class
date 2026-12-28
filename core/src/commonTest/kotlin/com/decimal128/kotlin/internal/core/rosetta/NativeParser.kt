// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.internal.primitive.demand

// Rosetta — the native dialect (the 4th Source; Rosetta.md §12). A native line
// IS a printed RosettaCase, in canonical order:
//
//     <canonicalOp> <ROUNDING> <op1> [op2 [op3]] -> <result> [flags]
//
// Blank lines and `//` comment lines are ignored.
object NativeParser {

    // Parse one native line into a RosettaCase, or null for a blank/`//` comment
    // line. A non-blank but malformed line is a loud authoring error.
    fun parseLine(line: String): RosettaCase? {
        val trimmed = RosettaText.trim(line)
        if (trimmed.isEmpty() || RosettaText.hasPrefix(trimmed, "//")) {
            return null
        }

        val tokens = RosettaText.splitWhitespace(trimmed)
        val arrow = RosettaText.indexOf(tokens, "->")
        demand("native: missing '->' in line: '$line'", arrow >= 0)
        // op rounding op1 [op2 op3] -> result [flags]
        demand("native: need <op> <rounding> <op1...> before '->': '$line'", arrow >= 3)
        val canonicalOp = CanonicalOp.byName(tokens[0])
        demand("native: unknown canonical op '${tokens[0]}' in line: '$line'", canonicalOp != null)
        val rounding = tokens[1]
        val operands = ArrayList<String>()
        var k = 2
        while (k < arrow) {
            operands.add(tokens[k])
            k += 1
        }
        demand("native: missing result after '->': '$line'", arrow + 1 < tokens.size)
        val resultStr = tokens[arrow + 1]
        val flags = if (arrow + 2 < tokens.size) tokens[arrow + 2] else ""

        return RosettaCase(
            Source.NATIVE,
            trimmed,
            canonicalOp!!,
            operands,
            resultStr,
            RosettaRender.flagLetters(flags),
            rounding,
            null
        )
    }

    // Parse a whole native resource file's text into canonical cases, dropping
    // blank/comment lines. Each case's text is prefixed `file:line: ` for
    // diagnostics; a malformed line or an unknown op fails with its `file:line`,
    // so no line is ever dropped silently.
    fun rosettaCases(file: String, fileText: String): List<RosettaCase> {
        val out = ArrayList<RosettaCase>()
        val lines = RosettaText.splitLines(fileText)
        for (i in lines.indices) {
            val where = "$file:${i + 1}"
            val tc = try {
                parseLine(lines[i])
            } catch (e: Throwable) {
                throw AssertionError("$where: ${e.message}", e)
            }
            if (tc != null) {
                out.add(tc.copy(text = "$where: ${tc.text}"))
            }
        }
        return out
    }

    // The file's active lines (not blank, not a `//` comment), counted without
    // the parser: each runner checks its case count against this.
    fun activeLines(fileText: String): Int {
        var n = 0
        for (line in fileText.split("\n")) {
            val t = line.trim()
            if (t.isNotEmpty() && !t.startsWith("//")) {
                n += 1
            }
        }
        return n
    }
}
