// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Comparison754.CMP754_EQ
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_LT
import com.decimal128.kotlin.internal.core.d128_bitwiseEQ
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isSignaling
import com.decimal128.kotlin.internal.core.d128_quieted
import com.decimal128.kotlin.internal.core.d128_cmp754Quiet
import com.decimal128.kotlin.internal.core.d128_quantumInt_ctxnull

// Rosetta — Intel expectation-normalize (Rosetta.md §8), gated source == intel
// and applied to the *expected* value. The Intel corpus predates GDAS/IEEE
// 754-2019 on a few choices that don't change the flags, only which equivalent
// representation is "expected"; rewrite Intel's pick to the library's.
object RosettaIntelNormalize {

    // Binary NaN payload: Intel "first-NaN-wins" → GDAS "sNaN-prefers". Gated on
    // `expected` actually equaling Intel's pick, so non-divergent cases pass
    // through untouched.
    fun nanBinary(op1: Decimal128, op2: Decimal128, expected: Decimal128): Decimal128 {
        if (!(d128_isNaN(expected) && d128_isNaN(op1) && d128_isNaN(op2))) {
            return expected
        }

        val intelChoice = d128_quieted(op1) // first NaN wins, quieted in place
        if (!d128_bitwiseEQ(expected, intelChoice)) {
            return expected
        }

        // GDAS: sNaN-prefers, quieted in place.
        if (d128_isSignaling(op1)) {
            return d128_quieted(op1)
        }
        if (d128_isSignaling(op2)) {
            return d128_quieted(op2)
        }
        return d128_quieted(op1)
    }

    // Ternary (fma) NaN payload: Intel first-NaN-wins → GDAS sNaN-prefers,
    // scanning op1, op2, op3 left to right.
    fun nanTernary(op1: Decimal128, op2: Decimal128, op3: Decimal128, expected: Decimal128): Decimal128 {
        if (!d128_isNaN(expected)) {
            return expected
        }
        val anyNaN = d128_isNaN(op1) || d128_isNaN(op2) || d128_isNaN(op3)
        if (!anyNaN) {
            return expected
        }

        // first-NaN-wins: select the operand (default op3, override bottom-up so
        // op1 wins), then quiet only the chosen one.
        var src = op3
        if (d128_isNaN(op2)) {
            src = op2
        }
        if (d128_isNaN(op1)) {
            src = op1
        }
        val intelChoice = d128_quieted(src)
        if (!d128_bitwiseEQ(expected, intelChoice)) {
            return expected
        }

        if (d128_isSignaling(op1)) {
            return d128_quieted(op1)
        }
        if (d128_isSignaling(op2)) {
            return d128_quieted(op2)
        }
        if (d128_isSignaling(op3)) {
            return d128_quieted(op3)
        }
        if (d128_isNaN(op1)) {
            return d128_quieted(op1)
        }
        if (d128_isNaN(op2)) {
            return d128_quieted(op2)
        }
        return d128_quieted(op3)
    }

    /// The same rewrites for the public-API (wrapper) runner
    /// (WrapperIntelNormalizeWorkOrder.md WN-2). Only the *expected* value changes.
    /// Chosen by arity and op exactly as the core dispatch does: binary → NaN
    /// payload (then `number` for the min/max Number forms), ternary (fma) →
    /// ternary NaN payload. (Kotlin's public Decimal128 is the core value, so no
    /// interchange-encoding conversion is needed.)
    fun publicExpected(op: CanonicalOp, operands: List<Decimal128>, expected: Decimal128): Decimal128 {
        if (operands.size == 2) {
            val x = operands[0]
            val y = operands[1]
            var r = nanBinary(x, y, expected)
            if (op == CanonicalOp.d128_maximumNumber_ctx || op == CanonicalOp.d128_maximumMagnitudeNumber_ctx) {
                r = number(x, y, r, true)
            } else if (op == CanonicalOp.d128_minimumNumber_ctx || op == CanonicalOp.d128_minimumMagnitudeNumber_ctx) {
                r = number(x, y, r, false)
            }
            return r
        }
        if (operands.size == 3) {
            return nanTernary(operands[0], operands[1], operands[2], expected)
        }
        return expected
    }

    private val ZERO = d128_fromInt64(0)

    // maxnum/minnum/maxnum_mag/minnum_mag (the *Number forms): reconcile Intel
    // with GDAS/754-2019. (A) exactly one sNaN → 754-2019 returns the *other*
    // operand. (B) equal-value, different-cohort tie on finite nonzero operands →
    // recompute GDAS's sign-asymmetric cohort pick.
    fun number(op1: Decimal128, op2: Decimal128, expected: Decimal128, isMax: Boolean): Decimal128 {
        val xNaN = d128_isNaN(op1)
        val yNaN = d128_isNaN(op2)

        if (xNaN != yNaN && d128_isNaN(expected)) {
            if (xNaN && d128_isSignaling(op1)) {
                return op2
            }
            if (yNaN && d128_isSignaling(op2)) {
                return op1
            }
        }

        if (!xNaN && !yNaN &&
            d128_cmp754Quiet(op1, op2) == CMP754_EQ &&
            d128_cmp754Quiet(op1, ZERO) != CMP754_EQ &&
            !d128_bitwiseEQ(op1, op2)
        ) {
            val negative = d128_cmp754Quiet(op1, ZERO) == CMP754_LT
            val wantLargerExponent = if (isMax) !negative else negative
            val e1 = d128_quantumInt_ctxnull(op1, null)
            val e2 = d128_quantumInt_ctxnull(op2, null)
            val keepFirst = if (wantLargerExponent) (e1 >= e2) else (e1 <= e2)
            return if (keepFirst) op1 else op2
        }

        return expected
    }
}
