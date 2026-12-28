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

// Drives finalize_256_ctxnull: the hi==0 delegation to the 128-bit path, and the
// full-width 256->128 path for 39..77 digit coefficients (precision truncation,
// residue merge, rollover, overflow/clamping, underflow/subnormal/swamped).

private class TC256(
    val tag: String, val sign: Boolean, val qExpIn: Int, val str256: String,
    val residueIn: Int, val rounding: Int, val expected: String
) {
    override fun toString(): String = tag
}

private fun render256(d: Decimal128): String {
    if (d128_isInfinite(d)) {
        return (if (d128_signFlag(d)) "-" else "") + "Infinity"
    }
    val c = d128_u128(d)
    val coeff = U256(c.dw0, c.dw1, 0, 0).toString()
    val qExp = d128_qExp(d)
    val exp = if (qExp < 0) "E$qExp" else "E+$qExp"
    return (if (d128_signFlag(d)) "-" else "") + coeff + exp
}

class TestRoundAndFinalize256 {

    @Test
    fun testRoundAndFinalize256() {
        val tcs = listOf(
            // hi==0 delegation to the 128-bit path.
            TC256("delegate_one_e1", false, 1, "1", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "1E+1"),
            TC256(
                "delegate_max34", false, 0, "1234567890123456789012345678901234", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901234E+0"
            ),
            TC256(
                "delegate_38digit_trunc", false, 0, "12345678901234567890123456789012345678", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901235E+4"
            ),

            // True 256-bit territory: 39+ digits (hi != 0).
            TC256(
                "trunc_5_exact", false, 0, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+5"
            ),
            TC256(
                "trunc_half_even", false, 0, "100000000000000000000000000000000050000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+5"
            ),
            TC256(
                "trunc_half_odd", false, 0, "100000000000000000000000000000000150000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000002E+5"
            ),
            TC256(
                "trunc_lthalf", false, 0, "100000000000000000000000000000000000001", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+5"
            ),
            TC256(
                "trunc_gthalf", false, 0, "100000000000000000000000000000000070000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000001E+5"
            ),
            TC256(
                "trunc_half_tta", false, 0, "100000000000000000000000000000000050000", RESIDUE_EXACT, ROUND_TIES_TO_AWAY,
                "1000000000000000000000000000000001E+5"
            ),
            TC256(
                "trunc_gthalf_tz", false, 0, "100000000000000000000000000000000070000", RESIDUE_EXACT, ROUND_TOWARD_ZERO,
                "1000000000000000000000000000000000E+5"
            ),
            TC256(
                "trunc_merge_inbound_gthalf", false, 0, "100000000000000000000000000000000000000", RESIDUE_GT_HALF, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+5"
            ),
            TC256(
                "trunc_merge_half_half", false, 0, "100000000000000000000000000000000050000", RESIDUE_HALF, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000001E+5"
            ),
            TC256(
                "trunc_merge_half_lthalf", false, 0, "100000000000000000000000000000000050000", RESIDUE_LT_HALF, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000001E+5"
            ),
            TC256(
                "trunc_50digit", false, 0, "12345678901234567890123456789012345678901234567890", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1234567890123456789012345678901235E+16"
            ),
            TC256(
                "trunc_77digit_max", false, 0, "9".repeat(77), RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+44"
            ),

            // Rollover.
            TC256(
                "rollover_via_trunc_gthalf", false, 0, "9".repeat(39), RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+6"
            ),
            TC256(
                "rollover_40digit", false, 0, "9".repeat(40), RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E+7"
            ),

            // Overflow: qExp > 6111 after normalization.
            TC256("overflow_39digit_tte", false, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "Infinity"),
            TC256("overflow_39digit_neg_tte", true, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "-Infinity"),
            TC256(
                "overflow_39digit_tz", false, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_ZERO,
                "9999999999999999999999999999999999E+6111"
            ),
            TC256("overflow_39digit_tp_pos", false, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_POSITIVE, "Infinity"),
            TC256(
                "overflow_39digit_tp_neg", true, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_POSITIVE,
                "-9999999999999999999999999999999999E+6111"
            ),
            TC256(
                "overflow_39digit_tn_pos", false, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE,
                "9999999999999999999999999999999999E+6111"
            ),
            TC256("overflow_39digit_tn_neg", true, 6111, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE, "-Infinity"),
            TC256("overflow_via_rollover", false, 6106, "9".repeat(39), RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "Infinity"),

            // Underflow.
            TC256("underflow_39digit_subnormal", false, -6216, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC256(
                "underflow_at_qtiny", false, -6181, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN,
                "1000000000000000000000000000000000E-6176"
            ),
            TC256("underflow_40digit", false, -6217, "1000000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-6176"),

            // Swamped.
            TC256("swamped_39digit", false, -7000, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_EVEN, "0E-6176"),
            TC256("swamped_39digit_tta", false, -7000, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TIES_TO_AWAY, "0E-6176"),
            TC256("swamped_39digit_tp_pos", false, -7000, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_POSITIVE, "1E-6176"),
            TC256("swamped_39digit_tn_pos", false, -7000, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE, "0E-6176"),
            TC256("swamped_39digit_tp_neg", true, -7000, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_POSITIVE, "-0E-6176"),
            TC256("swamped_39digit_tn_neg", true, -7000, "100000000000000000000000000000000000000", RESIDUE_EXACT, ROUND_TOWARD_NEGATIVE, "-1E-6176")
        )
        for (tc in tcs) {
            val u256 = U256.from(tc.str256)
            val result = finalize_256_ctxnull(tc.sign, tc.qExpIn, u256, tc.residueIn, tc.rounding, null)
            assertEquals(tc.expected, render256(result), "expected: $tc")
        }
    }
}
