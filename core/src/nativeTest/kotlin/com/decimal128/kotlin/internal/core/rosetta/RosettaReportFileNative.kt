// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.stderr

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun rosettaReportDir(): String? = getenv("ROSETTA_REPORT_DIR")?.toKString()

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun rosettaAppendToFile(path: String, text: String): Boolean {
    val f = fopen(path, "ab") ?: return false
    fputs(text, f)
    fclose(f)
    return true
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun rosettaPrintError(message: String) {
    fputs(message + "\n", stderr)
}
