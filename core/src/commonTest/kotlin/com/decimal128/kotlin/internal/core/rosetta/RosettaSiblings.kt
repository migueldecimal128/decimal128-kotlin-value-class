// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.d128_bitwiseEQ
import com.decimal128.kotlin.internal.core.d128_add_rnd
import com.decimal128.kotlin.internal.core.d128_add_tte
import com.decimal128.kotlin.internal.core.d128_subtract_rnd
import com.decimal128.kotlin.internal.core.d128_subtract_tte
import com.decimal128.kotlin.internal.core.d128_divideInteger
import com.decimal128.kotlin.internal.core.d128_divide_rnd
import com.decimal128.kotlin.internal.core.d128_divide_tte
import com.decimal128.kotlin.internal.core.d128_remainderNear
import com.decimal128.kotlin.internal.core.d128_remainderTrunc
import com.decimal128.kotlin.internal.core.d128_fma_rnd
import com.decimal128.kotlin.internal.core.d128_fma_tte
import com.decimal128.kotlin.internal.core.d128_multiply_rnd
import com.decimal128.kotlin.internal.core.d128_multiply_tte
import com.decimal128.kotlin.internal.core.d128_maximum
import com.decimal128.kotlin.internal.core.d128_maximumMagnitude
import com.decimal128.kotlin.internal.core.d128_maximumMagnitudeNumber
import com.decimal128.kotlin.internal.core.d128_maximumNumber
import com.decimal128.kotlin.internal.core.d128_minimum
import com.decimal128.kotlin.internal.core.d128_minimumMagnitude
import com.decimal128.kotlin.internal.core.d128_minimumMagnitudeNumber
import com.decimal128.kotlin.internal.core.d128_minimumNumber
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.Context

// Rosetta — ladder-sibling consistency (Rosetta.md §8, orthogonal). Several
// Decimal128-returning ops have no-flag-sink siblings that share the `_ctx` op's body
// and differ only in whether flags are raised; each, when applicable, must be
// bit-identical to the `_ctx` result.
object RosettaSiblings {

    // One sibling to check: its label (diagnostics) and the value it produced.
    private data class Sibling(val label: String, val value: Decimal128)

    // The `_rnd` sibling always, plus the `_tte` sibling under ties-to-even.
    private fun rndTte(rnd: Decimal128, includeTte: Boolean, tte: Decimal128): List<Sibling> {
        val out = ArrayList<Sibling>()
        out.add(Sibling("_rnd", rnd))
        if (includeTte) {
            out.add(Sibling("_tte", tte))
        }
        return out
    }

    // The applicable siblings for a canonical op, or empty if it has none.
    private fun siblings(op: CanonicalOp, x: Decimal128, y: Decimal128, z: Decimal128, r: Int): List<Sibling> {
        val tte = (r == ROUND_TIES_TO_EVEN)
        return when (op) {
            CanonicalOp.d128_add_ctx -> rndTte(d128_add_rnd(x, y, r), tte, d128_add_tte(x, y))
            CanonicalOp.d128_subtract_ctx -> rndTte(d128_subtract_rnd(x, y, r), tte, d128_subtract_tte(x, y))
            CanonicalOp.d128_multiply_ctx -> rndTte(d128_multiply_rnd(x, y, r), tte, d128_multiply_tte(x, y))
            CanonicalOp.d128_divide_ctx -> rndTte(d128_divide_rnd(x, y, r), tte, d128_divide_tte(x, y))
            CanonicalOp.d128_fma_ctx -> rndTte(d128_fma_rnd(x, y, z, r), tte, d128_fma_tte(x, y, z))
            CanonicalOp.d128_fms_ctx -> {
                val c = RosettaDispatch.fmsAddend(z)
                rndTte(d128_fma_rnd(x, y, c, r), tte, d128_fma_tte(x, y, c))
            }
            CanonicalOp.d128_divideInteger_ctx -> listOf(Sibling("quiet", d128_divideInteger(x, y)))
            CanonicalOp.d128_remainderNear_ctx -> listOf(Sibling("quiet", d128_remainderNear(x, y)))
            CanonicalOp.d128_remainderTrunc_ctx -> listOf(Sibling("quiet", d128_remainderTrunc(x, y)))
            CanonicalOp.d128_maximumNumber_ctx -> listOf(Sibling("quiet", d128_maximumNumber(x, y)))
            CanonicalOp.d128_minimumNumber_ctx -> listOf(Sibling("quiet", d128_minimumNumber(x, y)))
            CanonicalOp.d128_maximumMagnitudeNumber_ctx -> listOf(Sibling("quiet", d128_maximumMagnitudeNumber(x, y)))
            CanonicalOp.d128_minimumMagnitudeNumber_ctx -> listOf(Sibling("quiet", d128_minimumMagnitudeNumber(x, y)))
            CanonicalOp.d128_minimum_ctx -> listOf(Sibling("quiet", d128_minimum(x, y)))
            CanonicalOp.d128_maximum_ctx -> listOf(Sibling("quiet", d128_maximum(x, y)))
            CanonicalOp.d128_minimumMagnitude_ctx -> listOf(Sibling("quiet", d128_minimumMagnitude(x, y)))
            CanonicalOp.d128_maximumMagnitude_ctx -> listOf(Sibling("quiet", d128_maximumMagnitude(x, y)))
            else -> emptyList()
        }
    }

    private val SIBLING_OPS: Set<CanonicalOp> = setOf(
        CanonicalOp.d128_add_ctx, CanonicalOp.d128_subtract_ctx, CanonicalOp.d128_multiply_ctx,
        CanonicalOp.d128_divide_ctx, CanonicalOp.d128_fma_ctx, CanonicalOp.d128_fms_ctx, CanonicalOp.d128_divideInteger_ctx,
        CanonicalOp.d128_remainderNear_ctx, CanonicalOp.d128_remainderTrunc_ctx,
        CanonicalOp.d128_maximumNumber_ctx, CanonicalOp.d128_minimumNumber_ctx,
        CanonicalOp.d128_maximumMagnitudeNumber_ctx, CanonicalOp.d128_minimumMagnitudeNumber_ctx,
        CanonicalOp.d128_minimum_ctx, CanonicalOp.d128_maximum_ctx,
        CanonicalOp.d128_minimumMagnitude_ctx, CanonicalOp.d128_maximumMagnitude_ctx
    )

    // Returns sibling-mismatch diagnostics (empty = all siblings bit-identical to
    // `observed`, or the op has no siblings).
    fun check(tc: RosettaCase, observed: Decimal128): List<String> {
        if (!SIBLING_OPS.contains(tc.canonicalOp)) {
            return emptyList()
        }
        val ctx = Context()
        val x = RosettaDialect.decodeOperand(tc.operands[0], tc.source, ctx)
        var y = x
        if (tc.operands.size > 1) {
            y = RosettaDialect.decodeOperand(tc.operands[1], tc.source, ctx)
        }
        var z = x
        if (tc.operands.size > 2) {
            z = RosettaDialect.decodeOperand(tc.operands[2], tc.source, ctx)
        }
        val r = RosettaRender.round(tc.rounding)

        val sibs = siblings(tc.canonicalOp, x, y, z, r)
        val fails = ArrayList<String>()
        for (s in sibs) {
            if (!d128_bitwiseEQ(s.value, observed)) {
                fails.add(
                    s.label + " != _ctx (" + tc.canonicalOp.name + "): " + tc.text +
                        "\n    " + s.label + ": " + s.value + "  _ctx: " + observed
                )
            }
        }
        return fails
    }
}
