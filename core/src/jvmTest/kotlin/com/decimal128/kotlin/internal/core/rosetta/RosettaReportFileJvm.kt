// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

import java.io.FileOutputStream
import java.io.IOException

actual fun rosettaReportDir(): String? = System.getenv("ROSETTA_REPORT_DIR")

actual fun rosettaAppendToFile(path: String, text: String): Boolean {
    val bytes = text.encodeToByteArray()
    val out = try {
        FileOutputStream(path, true)
    } catch (e: IOException) {
        return false
    }
    out.use { it.write(bytes) }
    return true
}

actual fun rosettaPrintError(message: String) = System.err.println(message)
