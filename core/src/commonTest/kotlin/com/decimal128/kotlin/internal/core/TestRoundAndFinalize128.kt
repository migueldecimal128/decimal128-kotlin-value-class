// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256
import kotlin.test.Test
import kotlin.test.assertEquals

// Drives finalize_128_ctxnull / finalize_128_quiet across the fast path, zero-coeff
// rounding, in-range residue rounding, precision truncation, rollover,
// overflow/clamping, and the underflow/subnormal/swamped regions.
//
// The result is rendered with a local FORMAT_COEFFICIENT_QEXP-equivalent.

private val P33 = "1" + "0".repeat(33) // 10^33
private val P33M1 = "9".repeat(33) // 10^33 - 1
private val N34 = "9".repeat(34) // 10^34 - 1

private class TC128(
    val tag: String, val sign: Boolean, val qExpIn: Int, val coeffIn: String,
    val residueIn: Int, val rounding: Int, val expected: String
) {
    override fun toString(): String = tag
}

private fun fromDec(s: String): U128 {
    val v = U256.from(s)
    return U128(v.dw0, v.dw1)
}

private fun render(d: Decimal128): String {
    if (d128_isInfinite(d)) {
        return (if (d128_signFlag(d)) "-" else "") + "Infinity"
    }
    val c = d128_u128(d)
    val coeff = U256(c.dw0, c.dw1, 0, 0).toString()
    val qExp = d128_qExp(d)
    val exp = if (qExp < 0) "E$qExp" else "E+$qExp"
    return (if (d128_signFlag(d)) "-" else "") + coeff + exp
}

class TestRoundAndFinalize128 {

    @Test
    fun testRoundAndFinalize128() {
        val tcs = listOf(
            // Fast path: EXACT residue, in-range, no rounding.
            TC128("zero", false, 0, "0", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E+0"),
            TC128("neg_zero", true, 0, "0", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "-0E+0"),
            TC128("one_e1", false, 1, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E+1"),
            TC128("neg_two_em2", true, -2, "2", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "-2E-2"),
            TC128(
                "max34_digits", false, 0, "1234567890123456789012345678901234", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901234E+0"
            ),
            TC128("qExp_at_eMax", false, 6111, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E+6111"),
            TC128("qExp_at_qTiny", false, -6176, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E-6176"),

            // Zero coefficient + non-EXACT residue (finalizeZero path).
            TC128("zero_lthalf_tte", false, 0, "0", RESIDUE_LT_HALF, ROUND_TIES_TO_EVEN, "0E+0"),
            TC128("zero_half_tte", false, 0, "0", RESIDUE_HALF, ROUND_TIES_TO_EVEN, "0E+0"),
            TC128("zero_gthalf_tte", false, 0, "0", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN, "1E+0"),
            TC128("zero_lthalf_tta", false, 0, "0", RESIDUE_LT_HALF, ROUND_TIES_TO_AWAY, "0E+0"),
            TC128("zero_half_tta", false, 0, "0", RESIDUE_HALF, ROUND_TIES_TO_AWAY, "1E+0"),
            TC128("zero_gthalf_tta", false, 0, "0", RESIDUE_GT_HALF, ROUND_TIES_TO_AWAY, "1E+0"),
            TC128("zero_lthalf_tz", false, 0, "0", RESIDUE_LT_HALF, ROUND_TOWARD_ZERO, "0E+0"),
            TC128("zero_half_tz", false, 0, "0", RESIDUE_HALF, ROUND_TOWARD_ZERO, "0E+0"),
            TC128("zero_gthalf_tz", false, 0, "0", RESIDUE_GT_HALF, ROUND_TOWARD_ZERO, "0E+0"),
            TC128("zero_lthalf_tp_pos", false, 0, "0", RESIDUE_LT_HALF, ROUND_TOWARD_POSITIVE, "1E+0"),
            TC128("zero_half_tp_pos", false, 0, "0", RESIDUE_HALF, ROUND_TOWARD_POSITIVE, "1E+0"),
            TC128("zero_gthalf_tp_pos", false, 0, "0", RESIDUE_GT_HALF, ROUND_TOWARD_POSITIVE, "1E+0"),
            TC128("zero_lthalf_tp_neg", true, 0, "0", RESIDUE_LT_HALF, ROUND_TOWARD_POSITIVE, "-0E+0"),
            TC128("zero_half_tp_neg", true, 0, "0", RESIDUE_HALF, ROUND_TOWARD_POSITIVE, "-0E+0"),
            TC128("zero_gthalf_tp_neg", true, 0, "0", RESIDUE_GT_HALF, ROUND_TOWARD_POSITIVE, "-0E+0"),
            TC128("zero_lthalf_tn_neg", true, 0, "0", RESIDUE_LT_HALF, ROUND_TOWARD_NEGATIVE, "-1E+0"),
            TC128("zero_gthalf_tn_neg", true, 0, "0", RESIDUE_GT_HALF, ROUND_TOWARD_NEGATIVE, "-1E+0"),
            TC128("zero_qexp_pos", false, 5, "0", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E+5"),
            TC128("zero_qexp_neg", false, -5, "0", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-5"),

            // Inbound residue with in-range finite coefficient (no truncation).
            TC128("c2_lthalf_tte", false, 0, "2", RESIDUE_LT_HALF, ROUND_TIES_TO_EVEN, "2E+0"),
            TC128("c2_half_tte", false, 0, "2", RESIDUE_HALF, ROUND_TIES_TO_EVEN, "2E+0"),
            TC128("c2_gthalf_tte", false, 0, "2", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN, "3E+0"),
            TC128("c3_lthalf_tte", false, 0, "3", RESIDUE_LT_HALF, ROUND_TIES_TO_EVEN, "3E+0"),
            TC128("c3_half_tte", false, 0, "3", RESIDUE_HALF, ROUND_TIES_TO_EVEN, "4E+0"),
            TC128("c3_gthalf_tte", false, 0, "3", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN, "4E+0"),
            TC128("c2_half_tta", false, 0, "2", RESIDUE_HALF, ROUND_TIES_TO_AWAY, "3E+0"),
            TC128("c3_gthalf_tz", false, 0, "3", RESIDUE_GT_HALF, ROUND_TOWARD_ZERO, "3E+0"),

            // Precision truncation (digitLen > 34): step 5.
            TC128(
                "trunc_half_even", false, 0, "12345678901234567890123456789012345", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901234E+1"
            ),
            TC128(
                "trunc_half_odd", false, 0, "12345678901234567890123456789012355", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901236E+1"
            ),
            TC128(
                "trunc_lthalf", false, 0, "12345678901234567890123456789012341", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901234E+1"
            ),
            TC128(
                "trunc_gthalf", false, 0, "12345678901234567890123456789012347", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901235E+1"
            ),
            TC128(
                "trunc_merge_inbound", false, 0, "12345678901234567890123456789012340", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901234E+1"
            ),
            TC128(
                "trunc_merge_half_half", false, 0, "12345678901234567890123456789012345", RESIDUE_HALF, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901235E+1"
            ),
            TC128(
                "trunc_half_even_tta", false, 0, "12345678901234567890123456789012345", RESIDUE_EXACT, ROUND_TIES_TO_AWAY,
                "1234567890123456789012345678901235E+1"
            ),

            // Rollover: rounding causes 10^34.
            TC128(
                "rollover_gthalf", false, 0, N34, RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+1"
            ),
            TC128(
                "rollover_half", false, 0, N34, RESIDUE_HALF, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+1"
            ),
            TC128(
                "rollover_via_trunc", false, 0, "9".repeat(35), RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+2"
            ),
            TC128(
                "no_rollover_lthalf", false, 0, N34, RESIDUE_LT_HALF, ROUND_TIES_TO_EVEN,
                "9999999999999999999999999999999999E+0"
            ),

            // Overflow: qExp > 6111 after normalization.
            TC128("clamp_3digit", false, 6113, "123", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "12300E+6111"),
            TC128("clamp_1digit", false, 6112, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "10E+6111"),
            TC128(
                "clamp_33digit", false, 6112, P33M1, RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "9999999999999999999999999999999990E+6111"
            ),
            TC128(
                "at_max_34digit", false, 6111, P33, RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+6111"
            ),
            TC128("overflow_tte", false, 6112, P33, RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "Infinity"),
            TC128("overflow_neg_tte", true, 6112, P33, RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "-Infinity"),
            TC128(
                "overflow_tz", false, 6112, P33, RESIDUE_EXACT, ROUND_TOWARD_ZERO,
                "9999999999999999999999999999999999E+6111"
            ),
            TC128("overflow_tp_pos", false, 6112, P33, RESIDUE_EXACT, ROUND_TOWARD_POSITIVE, "Infinity"),
            TC128(
                "overflow_tp_neg", true, 6112, P33, RESIDUE_EXACT, ROUND_TOWARD_POSITIVE,
                "-9999999999999999999999999999999999E+6111"
            ),
            TC128(
                "overflow_tn_pos", false, 6112, P33, RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE,
                "9999999999999999999999999999999999E+6111"
            ),
            TC128("overflow_tn_neg", true, 6112, P33, RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE, "-Infinity"),
            TC128("overflow_via_rollover", false, 6111, N34, RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN, "Infinity"),

            // Underflow: qExp < -6176. Boundary truncationNeeded == digitLen.
            TC128("ub_lthalf_tte", false, -6177, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC128("ub_half_tte", false, -6177, "5", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC128("ub_half_tta", false, -6177, "5", RESIDUE_EXACT, ROUND_TIES_TO_AWAY, "1E-6176"),
            TC128("ub_gthalf_tte", false, -6177, "6", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E-6176"),
            TC128("ub_lthalf_tp_pos", false, -6177, "1", RESIDUE_LT_HALF, ROUND_TOWARD_POSITIVE, "1E-6176"),
            TC128("ub_lthalf_tn_pos", false, -6177, "1", RESIDUE_LT_HALF, ROUND_TOWARD_NEGATIVE, "0E-6176"),

            // Subnormal region: truncationNeeded < digitLen.
            TC128("sub_exact", false, -6177, "10", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E-6176"),
            TC128("sub_half_odd", false, -6177, "15", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "2E-6176"),
            TC128("sub_half_even", false, -6177, "25", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "2E-6176"),
            TC128("sub_lthalf", false, -6177, "11", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E-6176"),
            TC128("sub_gthalf", false, -6177, "19", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "2E-6176"),
            TC128("sub_merge_residue", false, -6177, "10", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN, "1E-6176"),
            TC128("sub_rollover", false, -6177, "99", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "10E-6176"),

            // Swamped region: truncationNeeded > digitLen.
            TC128("swamp_tte", false, -6200, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC128("swamp_lthalf_tte", false, -6200, "1", RESIDUE_LT_HALF, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC128("swamp_gthalf_tte", false, -6200, "1", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC128("swamp_tp_pos", false, -6200, "1", RESIDUE_EXACT, ROUND_TOWARD_POSITIVE, "1E-6176"),
            TC128("swamp_tn_pos", false, -6200, "1", RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE, "0E-6176"),
            TC128("swamp_tp_neg", true, -6200, "1", RESIDUE_EXACT, ROUND_TOWARD_POSITIVE, "-0E-6176"),
            TC128("swamp_tn_neg", true, -6200, "1", RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE, "-1E-6176"),
            TC128("swamp_tz", false, -6200, "1", RESIDUE_EXACT, ROUND_TOWARD_ZERO, "0E-6176"),
            TC128("swamp_tta", false, -6200, "1", RESIDUE_EXACT, ROUND_TIES_TO_AWAY, "0E-6176")
        )
        for (tc in tcs) {
            val coeff = fromDec(tc.coeffIn)
            val result = finalize_128_ctxnull(tc.sign, tc.qExpIn, coeff, tc.residueIn, tc.rounding, null)
            assertEquals(tc.expected, render(result), "expected: $tc")

            if (tc.rounding != ROUND_TIES_TO_EVEN) {
                continue
            }
            val quietResult = finalize_128_quiet(tc.sign, tc.qExpIn, coeff, tc.residueIn)
            assertEquals(tc.expected, render(quietResult), "quiet expected: $tc")
        }
    }
}
