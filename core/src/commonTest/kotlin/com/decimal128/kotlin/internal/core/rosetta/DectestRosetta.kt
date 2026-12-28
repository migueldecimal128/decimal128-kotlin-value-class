// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// Rosetta — dectest → RosettaCase adapter (Rosetta.md §5). Reuses DectestParser/
// DectestCase and maps each case to a canonical RosettaCase. Two Rosetta filters
// are added here: the parse-time PRECISION vector filter (only precision-34
// blocks survive) and the operator partition (a case survives iff its operation
// is an include-map key).
object DectestRosetta {

    // Parse every dectest corpus file (files.index) and emit canonical cases for
    // the included, precision-34 vectors.
    fun rosettaCases(): List<RosettaCase> {
        val out = ArrayList<RosettaCase>()
        for (file in RosettaShared.files("dectest")) out.addAll(rosettaCases(file, emptySet()))
        return out
    }

    // One corpus file's cases, minus the operator tokens in `excluding` (a
    // runner's runner.exclude entries).
    fun rosettaCases(file: String, excluding: Set<String>): List<RosettaCase> {
        val text = TestResource.loadString(file, TestResource.DECTEST)
        val out = ArrayList<RosettaCase>()
        for (c in DectestParser.parse(text)) {
            if (c.operation.lowercase() in excluding) continue
            val tc = toRosettaCase(c)
            if (tc != null) out.add(tc)
        }
        return out
    }

    // Map one DectestCase to a RosettaCase, or null if it is outside the
    // dectest.map `precision` scope or its operation is not included. Tokens
    // match lower-cased. (The parser itself applies the `rounding` and
    // `null-operand` scope rules; TestRosettaCoverage checks that they agree with
    // dectest.map.)
    fun toRosettaCase(c: DectestCase): RosettaCase? {
        val map = RosettaShared.dectest
        val precision = map.scope["precision"]?.toIntOrNull() ?: return null
        if (c.env.precision != precision) {
            return null
        }
        val canonical = map.include[c.operation.lowercase()] ?: return null
        val rounding = c.env.rounding ?: return null
        val operands = ArrayList<String>()
        operands.add(c.operand1Str)
        if (c.operand2Str != null) {
            operands.add(c.operand2Str)
        }
        if (c.operand3Str != null) {
            operands.add(c.operand3Str)
        }
        return RosettaCase(
            Source.DECTEST,
            c.text,
            canonical,
            operands,
            c.resultStr,
            c.makeExpectedFlags().exceptionLetters(),
            RosettaRender.roundName(rounding),
            null
        )
    }
}
