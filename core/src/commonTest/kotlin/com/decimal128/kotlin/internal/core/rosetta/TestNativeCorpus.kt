// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// NativeCorpus.select: native.index minus this port's native.exclude lines
// (NativeCorpusExclusionWorkOrder.md D-1..D-4), on inline text.
class TestNativeCorpus {

    private val index = "# header comment\nadd.txt\npow.txt\n\npown.txt\n"

    private fun run(exclude: String, runner: String): List<String> =
        NativeCorpus.select(index, exclude, "kotlin", runner).run

    @Test
    fun noExclusionsRunsTheIndexInOrder() {
        val sel = NativeCorpus.select(index, "# nothing excluded\n", "kotlin", "core")
        assertEquals(listOf("add.txt", "pow.txt", "pown.txt"), sel.run)
        assertTrue(sel.excluded.isEmpty())
    }

    @Test
    fun portWideExclusionAppliesToEveryRunner() {
        for (runner in listOf("core", "wrapper")) {
            val sel = NativeCorpus.select(index, "kotlin  pow.txt  still on D38; remove at the D48 switch\n", "kotlin", runner)
            assertEquals(listOf("add.txt", "pown.txt"), sel.run)
            assertEquals(listOf(NativeCorpus.Exclusion("pow.txt", "still on D38; remove at the D48 switch")), sel.excluded)
        }
    }

    @Test
    fun runnerExclusionAppliesToThatRunnerOnly() {
        val ex = "kotlin:wrapper pown.txt not exposed on the wrapper\n"
        assertEquals(listOf("add.txt", "pow.txt"), run(ex, "wrapper"))
        assertEquals(listOf("add.txt", "pow.txt", "pown.txt"), run(ex, "core"))
    }

    @Test
    fun otherPortsLinesAreIgnored() {
        val ex = "java pow.txt a Java reason\nkotlinx pow.txt a longer name is another port\n" +
            "c gone.txt another port's stale line is not ours to report\n"
        assertEquals(listOf("add.txt", "pow.txt", "pown.txt"), run(ex, "core"))
    }

    @Test
    fun staleExclusionFails() {
        val e = assertFailsWith<NativeCorpus.NativeCorpusException> { run("# comment\nkotlin gone.txt removed long ago\n", "core") }
        assertEquals("native.exclude:2: gone.txt is not in native.index (stale exclusion)", e.message)
    }

    @Test
    fun exclusionWithoutReasonFails() {
        val e = assertFailsWith<NativeCorpus.NativeCorpusException> { run("kotlin:core pow.txt\n", "core") }
        assertEquals("native.exclude:1: exclusion has no reason", e.message)
    }

    @Test
    fun realIndexLoadsAndEveryFileExists() {
        assertTrue(NativeCorpus.selection("core").run.contains("transcendental_pown.txt"))
    }
}
