// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// The pair a dispatch arm produces: the value our library computed and the value
// the corpus expects, both as same-kind ResultValue (Rosetta.md §7).
data class DispatchResult(val observed: ResultValue, val expected: ResultValue)
