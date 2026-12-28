// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN

// Environment state accumulated from dectest directive lines (precision:,
// maxExponent:, minExponent:, rounding:, extended:, clamp:). A fresh DectestEnv
// carries the IEEE 754 decimal128 defaults; the parser updates a copy as it
// walks directives.
//
// `rounding == null` means "rounding mode not supported by this harness" (e.g.
// dectest up/05up/half_down); cases under such a directive are skipped.
class DectestEnv {

    var extended = true
    var clamp = true
    var precision = 34
    var maxExp = 6144
    var minExp = -6143
    var rounding: Int? = ROUND_TIES_TO_EVEN

    constructor()

    private constructor(other: DectestEnv) {
        this.extended = other.extended
        this.clamp = other.clamp
        this.precision = other.precision
        this.maxExp = other.maxExp
        this.minExp = other.minExp
        this.rounding = other.rounding
    }

    // A copy of this env (the parser mutates copies, leaving prior cases' env
    // snapshots intact).
    fun copy(): DectestEnv {
        return DectestEnv(this)
    }

    fun isValid(): Boolean {
        return rounding != null
    }
}
