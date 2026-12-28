// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

// Rosetta — the canonical test case (Rosetta.md §3). Pure data, identical shape
// across all sources. Operand and result strings stay verbatim; decoding to
// Decimal128/Int/Bool is the dialect's job (§5), done at run time.
//
//   text          — original line, for diagnostics
//   canonicalOp   — resolved by the stage-1 include map; the stage-2 dispatch key
//   operands      — 1...3, verbatim from the source
//   resultStr     — verbatim from the source
//   expectedFlags — canonical letter string (xuozi order), see §4
//   rounding      — Round's SCREAMING_SNAKE case name; → Round at ctx build
//   traps         — fptest trap column; null elsewhere (source-specific metadata)
data class RosettaCase(
    val source: Source,
    val text: String,
    val canonicalOp: CanonicalOp,
    val operands: List<String>,
    val resultStr: String,
    val expectedFlags: String,
    val rounding: String,
    val traps: String?
) {
    override fun toString(): String = "[${source.label()}] ${canonicalOp.name}: $text"
}
