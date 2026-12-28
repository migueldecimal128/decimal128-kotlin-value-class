// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// Which corpus a RosettaCase came from. Selects the dialect (operand/result
// encoding) and the source-specific quirk steps at run time. NATIVE cases are
// hand-authored (a printed RosettaCase): born canonical (no stage-1 map),
// decoded with all forms available, reconciled on the plain path — no quirks.
enum class Source {
    FPTEST,
    INTEL,
    DECTEST,
    NATIVE,
    // The Cairo University decimal128 vectors: fptest syntax with `h>`
    // (ties-to-away) and the `*+`/`*-`/`V` operators, cohort-exact, no trap
    // column and no `#` result; reconciled strictly (bitwise value, every flag
    // including `u`). CairoVectorsWorkOrder.md C-3, C-6, D-2.
    CAIRO;

    // Lower-case label used in diagnostics (the Swift rawValue).
    fun label(): String = name.lowercase()
}
