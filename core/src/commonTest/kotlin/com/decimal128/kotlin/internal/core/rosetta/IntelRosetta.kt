// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// Rosetta — Intel → RosettaCase adapter (Rosetta.md §5). Reuses IntelParser/
// IntelCase line tokenization and flag/rounding decode, then maps each case to a
// canonical RosettaCase. A case survives iff its function name is an include-map
// key.
object IntelRosetta {

    // Parse the named Intel resource and emit canonical cases for the included
    // (decimal128) operators only.
    fun rosettaCases(fileName: String): List<RosettaCase> = rosettaCases(fileName, emptySet())

    // As above, minus the tokens in `excluding` (a runner's runner.exclude entries).
    fun rosettaCases(fileName: String, excluding: Set<String>): List<RosettaCase> {
        val cases = IntelParser.parseTestsInFile(fileName)
        val out = ArrayList<RosettaCase>()
        for (c in cases) {
            if (c.funcStr in excluding) continue
            val tc = toRosettaCase(c)
            if (tc != null) {
                out.add(tc)
            }
        }
        return out
    }

    // Map one IntelCase to a RosettaCase, or null if its operator is not an
    // include key of resources/rosetta/intel.map. Operand and result strings stay verbatim; the flag byte renders
    // to the canonical letter string and the rounding int to its name.
    fun toRosettaCase(c: IntelCase): RosettaCase? {
        val canonical = RosettaShared.intel.include[c.funcStr] ?: return null
        val operands = ArrayList<String>()
        operands.add(c.op1Str)
        if (c.op2Str != null) {
            operands.add(c.op2Str)
        }
        if (c.op3Str != null) {
            operands.add(c.op3Str)
        }
        return RosettaCase(
            Source.INTEL,
            c.text,
            canonical,
            operands,
            c.resStr,
            c.decFlags().exceptionLetters(),
            RosettaRender.roundName(c.decRounding()),
            null
        )
    }
}
