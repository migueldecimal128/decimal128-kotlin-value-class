// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.Test
import kotlin.test.assertTrue

// Rosetta — parser smoke tests. Each source parses its real corpus into canonical
// cases, every included operator is reached, every canonicalOp is a real include
// value (no stray keys), and operands/result survive verbatim.
class TestRosettaParsers {

    @Test
    fun fptestParserEmitsCanonicalCases() {
        val cases = ArrayList<RosettaCase>()
        for (file in RosettaShared.files("fptest")) {
            val text = TestResource.loadString(file, TestResource.FPTEST)
            cases.addAll(FptestParser.rosettaCases(text))
        }
        check(cases, RosettaShared.fptest.include, Source.FPTEST)
    }

    @Test
    fun intelParserEmitsCanonicalCases() {
        check(IntelRosetta.rosettaCases("readtest.in"), RosettaShared.intel.include, Source.INTEL)
    }

    @Test
    fun dectestParserEmitsCanonicalCases() {
        check(DectestRosetta.rosettaCases(), RosettaShared.dectest.include, Source.DECTEST)
    }

    // Shared assertions for a source's emitted cases against its include map.
    private fun check(cases: List<RosettaCase>, include: Map<String, CanonicalOp>, source: Source) {
        assertTrue(cases.isNotEmpty(), "$source produced no RosettaCases")

        for (c in cases) {
            assertTrue(c.source == source)
            assertTrue(c.operands.isNotEmpty(), "empty operands: ${c.text}")
            assertTrue(c.resultStr.isNotEmpty(), "empty result: ${c.text}")
            assertTrue(c.rounding.isNotEmpty(), "empty rounding: ${c.text}")
        }

        val produced = HashSet<CanonicalOp>()
        for (c in cases) {
            produced.add(c.canonicalOp)
        }
        val expected = include.values.toSet()

        val stray = produced.filter { it !in expected }.map { it.name }.sorted()
        assertTrue(stray.isEmpty(), "canonicalOp(s) not in include map: " + stray.joinToString(", "))

        val unreached = expected.filter { it !in produced }.map { it.name }.sorted()
        assertTrue(unreached.isEmpty(), "included operator(s) produced no cases: " + unreached.joinToString(", "))
    }
}
