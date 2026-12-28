// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.decimal128.kotlin.internal.core.rosetta

// Node: js(...) must be the sole expression of a top-level function, and errors
// are handled inside the JS (see XPlatformLoadTestResourceWasmJs.kt).

actual fun rosettaReportDir(): String? = js("process.env['ROSETTA_REPORT_DIR'] ?? null")

actual fun rosettaAppendToFile(path: String, text: String): Boolean =
    js("{ try { require('fs').appendFileSync(path, text); return true; } catch (e) { return false; } }")

actual fun rosettaPrintError(message: String): Unit = js("console.error(message)")
