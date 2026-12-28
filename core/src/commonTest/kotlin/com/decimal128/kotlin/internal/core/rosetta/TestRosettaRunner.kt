// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.Test

//
// Rosetta — the Core runner (RosettaHarnessAlignmentWorkOrder.md).
//
// One test per source. Each runs every file the shared data selects
// (files.index, or native.index minus native.exclude), prints the ROSETTA report
// lines, and checks every file's counts against resources/rosetta/expected.tsv.
// Green = no failures and every count exactly as expected.
//
class TestRosettaRunner {

    @Test
    fun rosettaCoreDectest() = RosettaRun.source(RosettaRun.CORE, "dectest")

    @Test
    fun rosettaCoreFptest() = RosettaRun.source(RosettaRun.CORE, "fptest")

    @Test
    fun rosettaCoreIntel() = RosettaRun.source(RosettaRun.CORE, "intel")

    // The Cairo University vectors (CairoVectorsWorkOrder.md).
    @Test
    fun rosettaCoreCairo() = RosettaRun.source(RosettaRun.CORE, "cairo")

    /// The native files run are exactly expected.tsv's native rows.
    @Test
    fun rosettaCoreNativeSelection() = RosettaRun.nativeSelection(RosettaRun.CORE)

    @Test
    fun rosettaCoreNative() = RosettaRun.native(RosettaRun.CORE)
}
