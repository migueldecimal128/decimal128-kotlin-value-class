// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.internal.core.loadTestResourceAsString

// Loads test-vector files. Files live under core/src/jvmTest/resources/<suite>/
// <name> and are reached through the cross-platform loadTestResourceAsString
// seam ("/<suite>/<name>").
object TestResource {

    const val DECTEST = "dectest"
    const val INTEL = "intel"
    const val FPTEST = "fptest"
    const val NATIVE = "native"

    // Load a resource file (stem + extension, e.g. "dqAdd.decTest") as a UTF-8
    // string. Throws if the resource is absent.
    fun loadString(fileName: String, suite: String): String {
        val path = "/$suite/$fileName"
        return loadTestResourceAsString(path)
            ?: throw RuntimeException("test resource '$fileName' not found in suite '$suite'")
    }

    // Load a file at the top of resources/rosetta (outside the suite
    // directories), e.g. "native.index".
    fun loadRosettaFile(fileName: String): String {
        return loadTestResourceAsString("/$fileName")
            ?: throw RuntimeException("test resource '$fileName' not found in resources/rosetta")
    }

    // True if a suite file exists (every target reads it through the same seam).
    fun exists(fileName: String, suite: String): Boolean {
        return loadTestResourceAsString("/$suite/$fileName") != null
    }
}
