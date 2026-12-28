// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.rosetta.RosettaRun
import kotlin.test.Test

//
// Rosetta parity through the PUBLIC `Decimal128` API (the wrapper variant).
//
// Same corpora and files as TestRosettaRunner (the shared data, minus this
// port's wrapper exclusions in resources/rosetta/runner.exclude: none today),
// but every case is driven through public methods. Green here means the wrapper
// faithfully transduces the validated Core, with every file's counts exactly as
// resources/rosetta/expected.tsv says.
//
class TestWrapperRosetta {

    @Test
    fun rosettaWrapperDectest() = RosettaRun.source(RosettaRun.WRAPPER, "dectest")

    @Test
    fun rosettaWrapperFptest() = RosettaRun.source(RosettaRun.WRAPPER, "fptest")

    @Test
    fun rosettaWrapperIntel() = RosettaRun.source(RosettaRun.WRAPPER, "intel")

    // The Cairo University vectors (CairoVectorsWorkOrder.md).
    @Test
    fun rosettaWrapperCairo() = RosettaRun.source(RosettaRun.WRAPPER, "cairo")

    /// The native files run are exactly expected.tsv's native rows.
    @Test
    fun rosettaWrapperNativeSelection() = RosettaRun.nativeSelection(RosettaRun.WRAPPER)

    @Test
    fun rosettaWrapperNative() = RosettaRun.native(RosettaRun.WRAPPER)
}
