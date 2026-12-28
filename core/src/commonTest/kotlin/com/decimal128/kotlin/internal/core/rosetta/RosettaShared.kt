// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

//
// Rosetta — the shared run set (RosettaHarnessAlignmentWorkOrder.md R-1..R-3).
//
// What this harness runs from the dectest, fptest and Intel corpora is data in
// the resources submodule (resources/rosetta, read through TestResource on every
// target), not tables in this port:
//
//   files.index      the corpus files
//   <source>.map     scope filters + operator include (-> CanonicalOp) / exclude
//   <source>.skip    per-line skips, each with a reason tag
//   runner.exclude   operators one port's runner does not run
//   expected.tsv     exact cases / skipped per port x runner x source x file
//
// The only local table is CanonicalOp itself (the dispatch arms). An include
// value that names no CanonicalOp is a load error. A load error never throws:
// the data falls back to empty, every count check fails, and
// TestRosettaCoverage names the error.
//
object RosettaShared {

    const val PORT = "kotlin"

    val MAPPED_SOURCES = listOf("dectest", "fptest", "intel", "cairo")

    class SourceMap {
        val scope = HashMap<String, String>()
        val include = HashMap<String, CanonicalOp>()
        val exclude = HashMap<String, String>()
    }

    class AttrSkip(val tag: String, val ops: Set<String>, val attribute: String)

    class Skips {
        val lines = HashMap<String, String>() // exact trimmed line -> reason tag
        val attrs = ArrayList<AttrSkip>()
    }

    class RunnerExclusion(val port: String, val runner: String, val source: String, val token: String)

    data class Expected(val cases: Int, val skipped: Int)

    private class Data {
        val files = HashMap<String, ArrayList<String>>()
        val maps = HashMap<String, SourceMap>()
        val skips = HashMap<String, Skips>()
        val runnerExclusions = ArrayList<RunnerExclusion>()
        // This port's rows: "runner\tsource\tfile" -> counts; keys in row order.
        val expected = HashMap<String, Expected>()
        val expectedKeys = ArrayList<String>()
        val errors = ArrayList<String>()
    }

    private val loaded: Data by lazy { load() }

    // MARK: - Access

    // Load errors (bad file, unknown canonical op name). Empty when usable.
    val errors: List<String> get() = loaded.errors

    fun map(source: String): SourceMap = loaded.maps[source] ?: SourceMap()

    val dectest: SourceMap get() = map("dectest")
    val fptest: SourceMap get() = map("fptest")
    val cairo: SourceMap get() = map("cairo")
    val intel: SourceMap get() = map("intel")

    fun files(source: String): List<String> = loaded.files[source] ?: emptyList()

    // Operator tokens of `source` (native: canonical op names) that this port's
    // `runner` does not run.
    fun excludedTokens(runner: String, source: String): Set<String> {
        val out = HashSet<String>()
        for (e in loaded.runnerExclusions) {
            if (e.port == PORT && e.source == source && (e.runner.isEmpty() || e.runner == runner)) {
                out.add(e.token)
            }
        }
        return out
    }

    fun expected(runner: String, source: String, file: String): Expected? =
        loaded.expected[runner + "\t" + source + "\t" + file]

    val expectedKeys: List<String> get() = loaded.expectedKeys

    // The reason tag of the per-line skip that drops `tc`, or null. Native has no
    // skips; a source without a .skip file has none either.
    fun skipTag(tc: RosettaCase): String? {
        if (tc.source == Source.NATIVE) return null
        val sk = loaded.skips[tc.source.label()] ?: return null
        if (sk.attrs.isNotEmpty()) {
            val tokens = RosettaText.splitWhitespace(tc.text)
            for (a in sk.attrs) {
                if (tokens.isNotEmpty() && tokens[0] in a.ops && a.attribute in tokens) return a.tag
            }
        }
        return sk.lines[tc.text.trim()]
    }

    // MARK: - Load

    private fun load(): Data {
        val d = Data()
        try {
            loadFiles(TestResource.loadRosettaFile("files.index"), d)
            for (src in MAPPED_SOURCES) {
                d.maps[src] = loadMap(src, TestResource.loadRosettaFile("$src.map"), d)
                val skip = try {
                    TestResource.loadRosettaFile("$src.skip")
                } catch (absent: Throwable) {
                    null // fptest has no skip file
                }
                d.skips[src] = loadSkips(src, skip, d)
            }
            loadRunnerExclusions(TestResource.loadRosettaFile("runner.exclude"), d)
            loadExpected(TestResource.loadRosettaFile("expected.tsv"), d)
        } catch (e: Throwable) {
            d.errors.add(e.message ?: e.toString())
        }
        return d
    }

    private class Line(val number: Int, val text: String)

    // Lines that are not blank or `#` comments, with 1-based numbers. The text
    // keeps its tabs (the field separator).
    private fun dataLines(text: String): List<Line> {
        val out = ArrayList<Line>()
        val raw = text.split("\n")
        for (i in raw.indices) {
            val t = raw[i].trim()
            if (t.isNotEmpty() && !t.startsWith("#")) out.add(Line(i + 1, raw[i]))
        }
        return out
    }

    // Split on tabs into exactly `count` fields (the last keeps any further
    // tabs), or null when there are fewer or one is blank.
    private fun fields(text: String, count: Int): List<String>? {
        val parts = text.split("\t", limit = count).map { it.trim() }
        if (parts.size != count) return null
        for (p in parts) if (p.isEmpty()) return null
        return parts
    }

    private fun loadFiles(text: String, d: Data) {
        for (line in dataLines(text)) {
            val f = fields(line.text, 2)
            if (f == null) {
                d.errors.add("files.index:${line.number}: expected <source>\\t<file>")
                continue
            }
            d.files.getOrPut(f[0]) { ArrayList() }.add(f[1])
        }
    }

    private fun loadMap(source: String, text: String, d: Data): SourceMap {
        val m = SourceMap()
        for (line in dataLines(text)) {
            val where = "$source.map:${line.number}"
            val f = fields(line.text, 3)
            if (f == null) {
                d.errors.add("$where: expected 3 tab-separated fields")
                continue
            }
            when (f[0]) {
                "scope" -> m.scope[f[1]] = f[2]
                "include" -> {
                    val op = CanonicalOp.byName(f[2])
                    if (op == null) {
                        d.errors.add("$where: ${f[1]} includes ${f[2]}, which is no CanonicalOp")
                    } else {
                        m.include[f[1]] = op
                    }
                }
                "exclude" -> m.exclude[f[1]] = f[2]
                else -> d.errors.add("$where: unknown entry kind '${f[0]}'")
            }
        }
        return m
    }

    private fun loadSkips(source: String, text: String?, d: Data): Skips {
        val sk = Skips()
        if (text == null) return sk
        for (line in dataLines(text)) {
            val t = line.text
            val where = "$source.skip:${line.number}"
            if (t.startsWith("=")) continue // a reason definition; the tag is what we report
            if (t.startsWith("line\t")) {
                val f = fields(t, 3)
                if (f == null) d.errors.add("$where: expected line\\t<tag>\\t<line>") else sk.lines[f[2]] = f[1]
                continue
            }
            if (t.startsWith("attr\t")) {
                val f = fields(t, 4)
                if (f == null) {
                    d.errors.add("$where: expected attr\\t<tag>\\t<ops>\\t<attribute>")
                } else {
                    sk.attrs.add(AttrSkip(f[1], f[2].split(",").toSet(), f[3]))
                }
                continue
            }
            d.errors.add("$where: unknown entry")
        }
        return sk
    }

    private fun loadRunnerExclusions(text: String, d: Data) {
        for (line in dataLines(text)) {
            val f = fields(line.text, 4)
            if (f == null) {
                d.errors.add("runner.exclude:${line.number}: expected 4 tab-separated fields")
                continue
            }
            val colon = f[0].indexOf(':')
            val port = if (colon < 0) f[0] else f[0].substring(0, colon)
            val runner = if (colon < 0) "" else f[0].substring(colon + 1)
            d.runnerExclusions.add(RunnerExclusion(port, runner, f[1], f[2]))
        }
    }

    private fun loadExpected(text: String, d: Data) {
        for (line in dataLines(text)) {
            val f = fields(line.text, 6)
            if (f == null) {
                d.errors.add("expected.tsv:${line.number}: expected 6 tab-separated fields")
                continue
            }
            if (f[0] != PORT) continue
            val cases = f[4].toIntOrNull()
            val skipped = f[5].toIntOrNull()
            if (cases == null || skipped == null) {
                d.errors.add("expected.tsv:${line.number}: counts are not integers")
                continue
            }
            val key = f[1] + "\t" + f[2] + "\t" + f[3]
            d.expected[key] = Expected(cases, skipped)
            d.expectedKeys.add(key)
        }
        if (d.expected.isEmpty()) d.errors.add("expected.tsv: no rows for port $PORT")
    }
}
