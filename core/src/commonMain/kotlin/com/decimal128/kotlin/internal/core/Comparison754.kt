// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// Comparison754 is the Core's compare currency (used by the compare cores and the IEEE
// 754 predicate family). Its values ARE the tri-state boundary codes (LT = 0, EQ = 1,
// GT = 2, UNORDERED = 3), so the cores cross the wrapper/core boundary with the raw
// value -- no mapping table, no conversion. The CMP754_* constants are the single point
// that names those codes for callers of the `d128_cmp754Quiet*` Int API, so the two
// can never drift.
//
// In Kotlin: there is no enum; the Int constants are the one holder, with Swift's names
// and values.

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.verify

internal object Comparison754 {

    const val CMP754_LT = 0
    const val CMP754_EQ = 1
    const val CMP754_GT = 2
    const val CMP754_UNORDERED = 3

    // Maps a signum (`-1`/`0`/`1`) to `.LT`/`.EQ`/`.GT` by shifting it into
    // the raw-value domain (`signum + 1`). Never yields `.UNORDERED` -- that is
    // set explicitly on the NaN path.
    fun fromSignum(signum: Int): Int {
        verify("") { signum >= -1 && signum <= 1 }
        return signum + 1
    }
}
