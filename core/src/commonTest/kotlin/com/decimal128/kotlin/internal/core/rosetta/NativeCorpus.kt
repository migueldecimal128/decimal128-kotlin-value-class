// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// The native corpus files a Rosetta runner runs: every file in
// resources/rosetta/native.index, minus this port's lines in
// resources/rosetta/native.exclude (NativeCorpusExclusionWorkOrder.md). Ports
// never list native/ themselves, so excluding or re-enabling a file is a change
// in decimal128-resources only. Read through the cross-platform resource seam,
// so every target (JVM, native, wasmJs) selects the same files.
//
// native.exclude lines: `<port>[:<runner>] <file> <reason>`, `#` comments. A
// line without a runner applies to every runner of the port. Errors (D-4): an
// exclusion of ours naming a file not in the index, an exclusion with no reason,
// an index entry with no file on disk. Mirrors the Swift reference
// (Tests/Decimal128Tests/rosetta/NativeCorpus.swift).
object NativeCorpus {

    const val PORT = "kotlin"

    data class Exclusion(val file: String, val reason: String)

    class Selection {
        val run = ArrayList<String>()
        val excluded = ArrayList<Exclusion>()
    }

    class NativeCorpusException(message: String) : RuntimeException(message)

    private class Line(val number: Int, val text: String)

    // Lines that are not blank or `#` comments, trimmed, with 1-based numbers.
    private fun contentLines(text: String): List<Line> {
        val out = ArrayList<Line>()
        val raw = text.split("\n")
        var i = 0
        while (i < raw.size) {
            val t = raw[i].trim()
            if (t.isNotEmpty() && !t.startsWith("#")) {
                out.add(Line(i + 1, t))
            }
            i += 1
        }
        return out
    }

    private val BLANKS = Regex("[ \t]+")

    // The selection for port/runner from the two files' text. Pure: no resource
    // access.
    fun select(index: String, exclude: String, port: String, runner: String): Selection {
        val files = ArrayList<String>()
        for (l in contentLines(index)) files.add(l.text)
        val sel = Selection()
        val excluded = ArrayList<String>()
        for (l in contentLines(exclude)) {
            val fields = l.text.split(BLANKS, limit = 3)
            val scope = fields[0]
            val colon = scope.indexOf(':')
            val linePort = if (colon < 0) scope else scope.substring(0, colon)
            val lineRunner = if (colon < 0) "" else scope.substring(colon + 1)
            if ((linePort != port) || (lineRunner.isNotEmpty() && (lineRunner != runner))) {
                continue // another port's or another runner's line
            }
            if ((fields.size < 3) || fields[2].isBlank()) {
                throw NativeCorpusException("native.exclude:${l.number}: exclusion has no reason")
            }
            if (fields[1] !in files) {
                throw NativeCorpusException("native.exclude:${l.number}: ${fields[1]} is not in native.index (stale exclusion)")
            }
            if (fields[1] !in excluded) {
                excluded.add(fields[1])
                sel.excluded.add(Exclusion(fields[1], fields[2].trim()))
            }
        }
        for (f in files) {
            if (f !in excluded) sel.run.add(f)
        }
        return sel
    }

    // The selection for one of this port's runners ("core" or "wrapper"); also
    // checks that every indexed file exists, prints the run count and each
    // exclusion with its reason (D-6), and fails on an empty selection.
    fun selection(runner: String): Selection {
        val sel = select(TestResource.loadRosettaFile("native.index"),
            TestResource.loadRosettaFile("native.exclude"), PORT, runner)
        for (f in sel.run) {
            if (!TestResource.exists(f, TestResource.NATIVE)) {
                throw NativeCorpusException("native.index lists $f, which is not in native/")
            }
        }
        if (sel.run.isEmpty()) throw NativeCorpusException("native.index selects no files for $PORT:$runner")
        println("=== native $runner: ${sel.run.size} files, ${sel.excluded.size} excluded ===")
        for (e in sel.excluded) println("    excluded ${e.file}: ${e.reason}")
        return sel
    }
}
