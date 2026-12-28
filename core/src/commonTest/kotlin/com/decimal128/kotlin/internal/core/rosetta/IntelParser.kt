// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// Parses an Intel `readtest.in` file (or any sequence of Intel-format lines)
// into a list of IntelCase. Comment-only lines (whose `-- …` strip leaves empty)
// are skipped; every other non-empty line must be a valid case. The file load is
// memoized — readtest.in is ~9 MB and is walked by several tests.
object IntelParser {

    // Parse every line in `fileText` into an IntelCase.
    fun parseAllCases(fileText: String): List<IntelCase> {
        val out = ArrayList<IntelCase>()
        for (line in RosettaText.splitLines(fileText)) {
            val dash = line.indexOf("--")
            val stripped = if (dash >= 0) RosettaText.trim(line.substring(0, dash)) else RosettaText.trim(line)
            if (stripped.isEmpty()) {
                continue
            }
            out.add(IntelCase.parseIntelCase(line))
        }
        return out
    }

    // Parse an explicit array of lines (hand-written Intel fragments).
    fun parseCases(cases: List<String>): List<IntelCase> {
        val out = ArrayList<IntelCase>(cases.size)
        for (line in cases) {
            out.add(IntelCase.parseIntelCase(line))
        }
        return out
    }

    private val FILE_CACHE = HashMap<String, List<IntelCase>>()

    // Load and parse a named Intel test resource, caching the result.
    fun parseTestsInFile(fileName: String): List<IntelCase> {
        return FILE_CACHE.getOrPut(fileName) {
            val fileText = TestResource.loadString(fileName, TestResource.INTEL)
            parseAllCases(fileText)
        }
    }
}
