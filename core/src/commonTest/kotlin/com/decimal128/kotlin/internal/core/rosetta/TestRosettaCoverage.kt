// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

//
// Rosetta — what this port checks about the shared run set
// (RosettaHarnessAlignmentWorkOrder.md R-2).
//
// The partition itself (every corpus token in exactly one of include / exclude,
// no stale keys, every skip matching a case, file lists matching the corpus
// directories) is checked once, in resources/rosetta/check_rosetta.py, run by the
// resources CI. This port checks the part only it can:
//
//   - the shared data loads, and every include value names a CanonicalOp (the
//     runner fails any included op that has no dispatch arm, R-7);
//   - the scope rules this port's parsers apply themselves agree with the data.
//
class TestRosettaCoverage {

    @Test
    fun sharedDataLoads() {
        val errors = RosettaShared.errors
        assertTrue(errors.isEmpty(), "shared Rosetta data:\n  " + errors.joinToString("\n  "))
        for (src in RosettaShared.MAPPED_SOURCES) {
            assertTrue(RosettaShared.files(src).isNotEmpty(), "files.index lists no $src files")
            assertTrue(RosettaShared.map(src).include.isNotEmpty(), "$src.map includes nothing")
        }
    }

    // DectestParser applies dectest.map's `rounding` and `null-operand` scope rules
    // itself; they must be exactly the data's. (`precision` is read from the data
    // by DectestRosetta, fptest `format` by FptestParser, Intel `prefix` via the
    // include map.)
    @Test
    fun dectestScopeMatchesParser() {
        val scope = RosettaShared.dectest.scope

        val gdas = listOf("ceiling", "down", "floor", "half_down", "half_even", "half_up", "up", "05up")
        val parserRuns = gdas.filter { DectestParser.roundingFromDectestName(it) != null }.toSet()
        val listed = (scope["rounding"] ?: "").split(",").toSet()
        assertEquals(parserRuns, listed, "dectest.map rounding vs the parser's")

        assertEquals("#", scope["null-operand"], "dectest.map null-operand is not '#', which the parser drops")
        assertTrue(DectestParser.parseLines(listOf("rounding: half_even", "t1 add # 1 -> NaN"), "").isEmpty(),
            "the parser no longer drops a bare '#' operand")

        assertEquals("34", scope["precision"], "dectest.map precision is not 34")
    }
}
