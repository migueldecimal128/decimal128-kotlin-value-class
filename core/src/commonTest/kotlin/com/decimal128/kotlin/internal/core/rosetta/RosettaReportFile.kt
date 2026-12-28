// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
package com.decimal128.kotlin.internal.core.rosetta

// The platform seam for the report file (RosettaCITotalsWorkOrder.md T-1).

// The ROSETTA_REPORT_DIR environment variable, or null when unset.
expect fun rosettaReportDir(): String?

// Append `text` (a whole line with its newline) to the file at `path` in one
// write: opened in append mode, written, closed. False if it cannot be opened.
expect fun rosettaAppendToFile(path: String, text: String): Boolean

// Print one line to stderr.
expect fun rosettaPrintError(message: String)
