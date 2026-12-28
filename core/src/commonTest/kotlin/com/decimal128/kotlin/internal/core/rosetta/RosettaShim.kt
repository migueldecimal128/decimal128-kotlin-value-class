// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Rosetta — test entry points the native-converted and inline-case tests
// delegate to, so execution flows through the one Rosetta core. Each builds the
// canonical cases and asserts they all pass the runner.
object RosettaShim {

    // Run the given cases through the Rosetta core and assert zero failures,
    // printing the (capped) diagnostics on failure.
    fun assertParity(cases: List<RosettaCase>, label: String) {
        val out = RosettaRunner.run(cases)
        if (out.failures.isNotEmpty()) {
            println("=== $label: ${out.failed} Rosetta failures ===")
            for (f in out.failures) {
                println(f)
            }
        }
        assertEquals(0, out.failed, "$label: ${out.failed} failures under Rosetta")
    }

    private fun casesFromNative(lines: List<String>): List<RosettaCase> {
        val out = ArrayList<RosettaCase>()
        for (line in lines) {
            val tc = NativeParser.parseLine(line)
            if (tc != null) {
                out.add(tc)
            }
        }
        return out
    }

    // ----- native -----

    // Run native cases through the Rosetta core and assert zero failures. Native
    // is stricter than assertParity on skips: it has no skip filters, so a skipped
    // case is a failure.
    private fun assertNative(cases: List<RosettaCase>, label: String) {
        assertNative(RosettaRunner.run(cases), label)
    }

    private fun assertNative(out: RosettaRunner.Outcome, label: String) {
        if (out.failures.isNotEmpty()) {
            println("=== $label: ${out.failed} Rosetta failures ===")
            for (f in out.failures) {
                println(f)
            }
        }
        assertEquals(0, out.skipped, "$label: ${out.skipped} cases skipped (native has no skip filters)")
        assertEquals(0, out.failed, "$label: ${out.failed} failures under Rosetta")
    }

    // Single-case debugging: parse one native line, dispatch, reconcile, assert.
    fun assertOne(line: String) {
        val tc = NativeParser.parseLine(line)
        if (tc == null) {
            assertTrue(false, "native assertOne: blank/comment line — nothing to run: '$line'")
            return
        }
        assertNative(listOf(tc), "native assertOne")
    }

    // Run hand-written native lines (the inline-case path).
    fun nativeLines(lines: List<String>) {
        assertNative(casesFromNative(lines), "native inline")
    }

    // Run a native resource file (e.g. add.txt under resources/native/): every
    // active line is a case, every case runs and passes (no skips), and the
    // per-file counts are printed.
    fun native_(fileName: String) {
        val text = TestResource.loadString(fileName, TestResource.NATIVE)
        val cases = NativeParser.rosettaCases(fileName, text)
        val active = NativeParser.activeLines(text)
        val out = RosettaRunner.run(cases)
        println("=== native core $fileName: ${cases.size} cases ($active active lines), ${out.passed} passed, " +
            "${out.failed} failed, ${out.skipped} skipped ===")
        if (out.failedByOp.isNotEmpty()) println("    failed by op: ${out.failedByOp.toList().sortedBy { it.first }.toMap()}")
        assertEquals(active, cases.size, "native $fileName: cases != active lines")
        assertEquals(active, out.passed + out.failed + out.skipped, "native $fileName: cases lost in the run")
        assertNative(out, "native $fileName")
    }
}
