// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.WrapperRosetta
import com.decimal128.kotlin.internal.core.loadResourcesFileAsString
import kotlin.test.assertEquals
import kotlin.test.assertTrue

//
// Rosetta — the shared report and count check (RosettaHarnessAlignmentWorkOrder.md
// R-3, R-4).
//
// Each runner runs one test per source. Each prints, per file and (except native)
// once for the source:
//
//   ROSETTA <port> <runner> <source> <file> cases=<n> passed=<n> skipped=<n> failed=<n>
//   ROSETTA <port> <runner> <source> TOTAL cases=<n> passed=<n> skipped=<n> failed=<n>
//   ROSETTA-SKIP <port> <runner> <source> <count> <reason-tag>
//
// and checks each file against its expected.tsv row: cases and skipped must be
// exactly the expected values, and no case may fail. A file run without a row,
// or a row of this runner and source never run, is a mismatch too.
//
class RosettaReport(private val runner: String, private val source: String) {

    private val mismatches = ArrayList<String>()
    private val reported = HashSet<String>()
    private val skipReasons = HashMap<String, Int>()
    private var cases = 0
    private var passed = 0
    private var skipped = 0
    private var failed = 0

    private val prefix get() = "ROSETTA ${RosettaShared.PORT} $runner $source"

    private fun counts(c: Int, p: Int, s: Int, f: Int) = "cases=$c passed=$p skipped=$s failed=$f"

    // Print one report line. With ROSETTA_REPORT_DIR set (CI), the line is
    // appended to <dir>/<port>-<runner>-<source>.txt instead of going to stdout:
    // opened, written whole and closed, so that runners in parallel never split
    // a line. The CI step prints the totals and problems from those files.
    private fun emit(line: String) {
        val dir = rosettaReportDir()
        if (dir != null && dir.isNotEmpty()) {
            val path = "$dir/${RosettaShared.PORT}-$runner-$source.txt"
            if (rosettaAppendToFile(path, line + "\n")) return
            rosettaPrintError("rosetta: cannot append to $path")
        }
        println(line)
    }

    // Record and print one file's outcome, and check it against expected.tsv.
    fun file(file: String, p: Int, s: Int, f: Int, reasons: Map<String, Int>) {
        val c = p + s + f
        emit("$prefix $file ${counts(c, p, s, f)}")
        cases += c
        passed += p
        skipped += s
        failed += f
        for ((tag, n) in reasons) skipReasons[tag] = (skipReasons[tag] ?: 0) + n
        reported.add(file)
        val want = RosettaShared.expected(runner, source, file)
        if (want == null) {
            mismatches.add("$file: ran, but expected.tsv has no ${RosettaShared.PORT} $runner $source row")
        } else if (want.cases != c || want.skipped != s) {
            mismatches.add("$file: cases=$c skipped=$s, expected cases=${want.cases} skipped=${want.skipped}")
        }
    }

    // Print the source total and its skip reasons; every expected row of this
    // runner and source must have been reported.
    fun finish() {
        emit("$prefix TOTAL ${counts(cases, passed, skipped, failed)}")
        for (tag in skipReasons.keys.sorted()) {
            emit("ROSETTA-SKIP ${RosettaShared.PORT} $runner $source ${skipReasons[tag]} $tag")
        }
        checkRows(reported)
    }

    // Every expected.tsv row of this runner and source is in `files`, and each of
    // `files` has a row.
    fun checkRows(files: Set<String>) {
        for (f in files) {
            if (RosettaShared.expected(runner, source, f) == null) {
                mismatches.add("$f: selected, but expected.tsv has no ${RosettaShared.PORT} $runner $source row")
            }
        }
        val want = runner + "\t" + source + "\t"
        var rows = 0
        for (key in RosettaShared.expectedKeys) {
            if (key.startsWith(want)) {
                rows += 1
                val f = key.substring(want.length)
                if (f !in files) mismatches.add("expected.tsv row never run: $runner $source $f")
            }
        }
        if (rows == 0) mismatches.add("expected.tsv has no ${RosettaShared.PORT} $runner $source rows")
    }

    // The selection verdict: the selected files are exactly expected.tsv's rows.
    fun assertSelection() {
        for (m in mismatches) emit("ROSETTA-MISMATCH ${RosettaShared.PORT} $runner $source $m")
        assertTrue(mismatches.isEmpty(),
            "$runner $source: the selected files differ from expected.tsv (see ROSETTA-MISMATCH)")
    }

    // The test-side verdict: cases ran, no failures, no count mismatches.
    fun assertClean() {
        for (m in mismatches) emit("ROSETTA-MISMATCH ${RosettaShared.PORT} $runner $source $m")
        assertTrue(cases > 0, "$runner $source: no Rosetta cases ran")
        assertEquals(0, failed, "$runner $source: $failed Rosetta cases failed")
        assertTrue(mismatches.isEmpty(),
            "$runner $source: ${mismatches.size} file(s) differ from expected.tsv (see ROSETTA-MISMATCH)")
    }
}

//
// One runner over the shared run set: the body of each per-source test, for the
// core runner (RosettaRunner) and the wrapper runner (WrapperRosetta). Kotlin's
// common test API has no parameterized tests, so native is one test per runner
// that runs every selected file (each still checked against its own row), with
// no source total (R-4).
//
object RosettaRun {

    const val CORE = "core"
    const val WRAPPER = "wrapper"

    // The cases one runner runs from one corpus file.
    fun cases(source: String, file: String, excluding: Set<String>): List<RosettaCase> = when (source) {
        "dectest" -> DectestRosetta.rosettaCases(file, excluding)
        "fptest" -> FptestParser.rosettaCases(TestResource.loadString(file, TestResource.FPTEST), excluding)
        "intel" -> IntelRosetta.rosettaCases(file, excluding)
        // runner.exclude names native ops by canonical op name.
        "native" -> NativeParser.rosettaCases(file, TestResource.loadString(file, TestResource.NATIVE))
            .filter { it.canonicalOp.name !in excluding }
        else -> throw IllegalArgumentException("unknown Rosetta source '$source'")
    }

    // dectest, fptest, Intel or cairo: every file in files.index, then the source total.
    fun source(runner: String, source: String) {
        val excluded = RosettaShared.excludedTokens(runner, source)
        val report = RosettaReport(runner, source)
        for (file in RosettaShared.files(source)) runFile(runner, source, file, excluded, report)
        report.finish()
        report.assertClean()
    }

    // The native files this runner runs are exactly expected.tsv's native rows.
    fun nativeSelection(runner: String) {
        val sel = NativeCorpus.selection(runner)
        val report = RosettaReport(runner, "native")
        report.checkRows(sel.run.toSet())
        report.assertSelection()
    }

    // Every native file this runner runs (native.index minus native.exclude),
    // each checked against its row; the selection must be exactly the native rows.
    fun native(runner: String) {
        val sel = NativeCorpus.selection(runner)
        val excluded = RosettaShared.excludedTokens(runner, "native")
        val report = RosettaReport(runner, "native")
        for (file in sel.run) runFile(runner, "native", file, excluded, report)
        report.checkRows(sel.run.toSet())
        report.assertClean()
    }

    // Cairo lines are parsed and run in batches of this many, so a large file
    // (the biggest has 402,130 cases) never sits in memory as cases whole.
    private const val CAIRO_BATCH = 8192

    // One cairo file, read from the submodule in place (it is not on the JVM
    // test classpath) and run a batch at a time; its counts are the file's.
    private fun runCairoFile(runner: String, file: String, excluded: Set<String>, report: RosettaReport) {
        val text = loadResourcesFileAsString("rosetta/cairo/$file")
            ?: throw RuntimeException("cairo file '$file' not found in the resources submodule")
        val lines = RosettaText.splitLines(text)
        var passed = 0
        var skipped = 0
        var failed = 0
        val reasons = HashMap<String, Int>()
        val failures = ArrayList<String>()
        var start = 0
        while (start < lines.size) {
            val end = minOf(start + CAIRO_BATCH, lines.size)
            val cases = FptestParser.rosettaCases(lines.subList(start, end), excluded, Source.CAIRO)
            if (runner == CORE) {
                val out = RosettaRunner.run(cases)
                passed += out.passed; skipped += out.skipped; failed += out.failed
                for ((k, v) in out.skipReasons) reasons[k] = (reasons[k] ?: 0) + v
                failures.addAll(out.failures)
            } else {
                val out = WrapperRosetta.run(cases)
                passed += out.passed; skipped += out.skipped; failed += out.failed
                for ((k, v) in out.skipReasons) reasons[k] = (reasons[k] ?: 0) + v
                failures.addAll(out.failures)
            }
            start = end
        }
        printFailures(runner, "cairo", file, failed, failures.take(40))
        report.file(file, passed, skipped, failed, reasons)
    }

    private fun runFile(runner: String, source: String, file: String, excluded: Set<String>, report: RosettaReport) {
        if (source == "cairo") {
            runCairoFile(runner, file, excluded, report)
            return
        }
        val cases = cases(source, file, excluded)
        if (runner == CORE) {
            val out = RosettaRunner.run(cases)
            printFailures(runner, source, file, out.failed, out.failures)
            report.file(file, out.passed, out.skipped, out.failed, out.skipReasons)
        } else {
            val out = WrapperRosetta.run(cases)
            printFailures(runner, source, file, out.failed, out.failures)
            report.file(file, out.passed, out.skipped, out.failed, out.skipReasons)
        }
    }

    private fun printFailures(runner: String, source: String, file: String, failed: Int, failures: List<String>) {
        if (failures.isEmpty()) return
        println("=== $runner $source $file failures ($failed total) ===")
        for (f in failures) println(f)
    }
}
