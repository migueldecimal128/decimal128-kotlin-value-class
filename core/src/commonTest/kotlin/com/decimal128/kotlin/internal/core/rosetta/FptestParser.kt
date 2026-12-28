// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_AWAY
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_NEGATIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_POSITIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.primitive.impossible

// Rosetta — fptest parser (Rosetta.md §5). One parsed fptest line, kept verbatim:
//
//     <format><op> <round> [<traps>] <op1> [<op2>] -> <result> [<exceptions>]
//
// The `traps` column (xuozi letters) marks which exceptions are trap-enabled for
// this vector — input metadata for the trap un-wrap step, NOT the signaled
// exceptions.
object FptestParser {

    // FPTEST or CAIRO: the two share this line syntax. The source picks the map
    // (fptest.map / cairo.map) and the rounding-token dialect.
    class FptestLine(
        val source: Source,
        val fptestStr: String,
        val format: String,
        val op: String,
        val round: String,
        val traps: String,
        val operands: List<String>,
        val result: String,
        val exceptions: String
    ) {

        fun roundingDirection(): Int {
            return when (round) {
                "=0" -> ROUND_TIES_TO_EVEN
                "=^" -> ROUND_TIES_TO_AWAY
                ">" -> ROUND_TOWARD_POSITIVE
                "<" -> ROUND_TOWARD_NEGATIVE
                "0" -> ROUND_TOWARD_ZERO
                // Cairo spells ties-to-away `h>`; fptest has no such token.
                "h>" -> if (source == Source.CAIRO) ROUND_TIES_TO_AWAY else impossible("what is '$round' ?")
                else -> impossible("what is '$round' ?")
            }
        }

        // Map this line to a canonical RosettaCase, or null if out of scope: a
        // non-d128 format (the coarse width pre-filter) or an operator not in the
        // include map.
        fun toRosettaCase(): RosettaCase? {
            val map = RosettaShared.map(source.label())
            if (format != map.scope["format"]) {
                return null
            }
            val canonical = map.include[op] ?: return null
            return RosettaCase(
                source,
                fptestStr,
                canonical,
                operands,
                result,
                RosettaRender.flagLetters(exceptions),
                RosettaRender.roundName(roundingDirection()),
                if (traps.isEmpty()) null else traps
            )
        }
    }

    // Parse a single fptest line, or null if it is not a d128/d64 case (comment,
    // blank, or other format).
    fun parseLine(fptestStr: String, source: Source = Source.FPTEST): FptestLine? {
        val tokens = RosettaText.splitWhitespace(fptestStr)
        if (tokens.isEmpty()) {
            return null
        }
        val tokens0 = tokens[0]
        val isDecimal128 = RosettaText.hasPrefix(tokens0, "d128")
        val isDecimal64 = RosettaText.hasPrefix(tokens0, "d64")
        if (!isDecimal128 && !isDecimal64) {
            return null
        }
        val prefixLen = if (isDecimal64) 3 else 4
        val format = RosettaText.take(tokens0, prefixLen)
        val op = RosettaText.drop(tokens0, prefixLen)
        val round = tokens[1]

        var i = 2
        val traps: String
        if (isTrappedException(tokens[2])) {
            traps = tokens[2]
            i += 1
        } else {
            traps = ""
        }

        val operands = ArrayList<String>()
        while (tokens[i] != "->") {
            operands.add(tokens[i])
            i += 1
        }
        i += 1
        val result = tokens[i]
        i += 1

        val exceptions = if (i < tokens.size) tokens[i] else ""

        return FptestLine(source, fptestStr, format, op, round, traps, operands, result, exceptions)
    }

    private fun isTrappedException(str: String): Boolean {
        if (str.isEmpty()) {
            return false
        }
        return RosettaText.allCharsIn(str, "xuozi")
    }

    // Parse a whole fptest file's text into canonical cases, dropping out-of-scope
    // lines.
    fun rosettaCases(fileText: String): List<RosettaCase> = rosettaCases(fileText, emptySet())

    // As above, minus the operator tokens in `excluding` (a runner's
    // runner.exclude entries).
    fun rosettaCases(fileText: String, excluding: Set<String>): List<RosettaCase> =
        rosettaCases(RosettaText.splitLines(fileText), excluding, Source.FPTEST)

    // The cases of `lines` for `source` (FPTEST or CAIRO), minus the operator
    // tokens in `excluding`.
    fun rosettaCases(lines: List<String>, excluding: Set<String>, source: Source): List<RosettaCase> {
        val out = ArrayList<RosettaCase>()
        for (line in lines) {
            val fl = parseLine(line, source)
            if (fl != null && fl.op !in excluding) {
                val tc = fl.toRosettaCase()
                if (tc != null) {
                    out.add(tc)
                }
            }
        }
        return out
    }
}
