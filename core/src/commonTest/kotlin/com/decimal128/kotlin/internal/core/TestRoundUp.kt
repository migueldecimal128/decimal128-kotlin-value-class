// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import kotlin.test.Test
import kotlin.test.assertEquals

// Exercises needsRoundUp across all five rounding directions x four residues x
// both signs x odd/even least-significant digit — i.e. the packed
// forMagnitude/ulpBias lookup tables.

private class RoundUpTC(
    val roundingDirection: Int, val residue: Int, val lsdw: Int,
    val sign: Boolean, val expectedRoundUp: Boolean
) {
    override fun toString(): String =
        "${description(roundingDirection)} residue:$residue sign:$sign lsb:$lsdw expectedBias:$expectedRoundUp"
}

class TestRoundUp {

    @Test
    fun ulpBiasCase() {
        val roundingCases = listOf(
            // roundTiesToEven
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_HALF, 0, false, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_HALF, 2, true, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_HALF, 5, false, true),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_HALF, 7, true, true),

            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_LT_HALF, 4, false, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_LT_HALF, 6, true, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_LT_HALF, 9, false, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_LT_HALF, 1, true, false),

            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_GT_HALF, 0, false, true),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_GT_HALF, 2, true, true),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_GT_HALF, 9, false, true),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_GT_HALF, 1, true, true),

            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_EXACT, 4, false, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_EXACT, 6, true, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_EXACT, 1, false, false),
            RoundUpTC(ROUND_TIES_TO_EVEN, RESIDUE_EXACT, 3, true, false),

            // roundTiesToAway
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_HALF, 8, false, true),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_HALF, 0, true, true),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_HALF, 7, false, true),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_HALF, 9, true, true),

            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_LT_HALF, 2, false, false),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_LT_HALF, 4, true, false),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_LT_HALF, 1, false, false),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_LT_HALF, 3, true, false),

            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_GT_HALF, 6, false, true),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_GT_HALF, 8, true, true),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_GT_HALF, 1, false, true),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_GT_HALF, 3, true, true),

            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_EXACT, 2, false, false),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_EXACT, 4, true, false),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_EXACT, 3, false, false),
            RoundUpTC(ROUND_TIES_TO_AWAY, RESIDUE_EXACT, 5, true, false),

            // roundTowardZero
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_HALF, 6, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_HALF, 8, true, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_HALF, 9, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_HALF, 1, true, false),

            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_LT_HALF, 0, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_LT_HALF, 2, true, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_LT_HALF, 3, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_LT_HALF, 5, true, false),

            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_GT_HALF, 4, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_GT_HALF, 6, true, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_GT_HALF, 3, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_GT_HALF, 5, true, false),

            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_EXACT, 8, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_EXACT, 0, true, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_EXACT, 5, false, false),
            RoundUpTC(ROUND_TOWARD_ZERO, RESIDUE_EXACT, 7, true, false),

            // roundTowardPositive
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_HALF, 2, false, true),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_HALF, 4, true, false),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_HALF, 1, false, true),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_HALF, 3, true, false),

            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_LT_HALF, 6, false, true),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_LT_HALF, 8, true, false),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_LT_HALF, 5, false, true),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_LT_HALF, 7, true, false),

            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_GT_HALF, 0, false, true),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_GT_HALF, 0, true, false),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_GT_HALF, 5, false, true),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_GT_HALF, 7, true, false),

            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_EXACT, 0, false, false),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_EXACT, 0, true, false),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_EXACT, 7, false, false),
            RoundUpTC(ROUND_TOWARD_POSITIVE, RESIDUE_EXACT, 9, true, false),

            // roundTowardNegative
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_HALF, 0, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_HALF, 0, true, true),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_HALF, 3, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_HALF, 5, true, true),

            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_LT_HALF, 0, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_LT_HALF, 0, true, true),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_LT_HALF, 7, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_LT_HALF, 9, true, true),

            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_GT_HALF, 0, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_GT_HALF, 0, true, true),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_GT_HALF, 7, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_GT_HALF, 9, true, true),

            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_EXACT, 0, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_EXACT, 0, true, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_EXACT, 9, false, false),
            RoundUpTC(ROUND_TOWARD_NEGATIVE, RESIDUE_EXACT, 1, true, false),

            // roundAwayFromZero (GDAS round-up): up on any nonzero residue, either sign
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_LT_HALF, 0, false, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_LT_HALF, 3, true, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_LT_HALF, 5, false, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_LT_HALF, 8, true, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_HALF, 0, false, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_HALF, 3, true, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_HALF, 5, false, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_HALF, 8, true, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_GT_HALF, 0, false, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_GT_HALF, 3, true, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_GT_HALF, 5, false, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_GT_HALF, 8, true, true),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_EXACT, 0, false, false),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_EXACT, 3, true, false),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_EXACT, 5, false, false),
            RoundUpTC(ROUND_AWAY_FROM_ZERO, RESIDUE_EXACT, 8, true, false)
        )
        for (tc in roundingCases) {
            val isOdd = (tc.lsdw and 1) != 0
            val observedRoundUp = needsRoundUp(tc.roundingDirection, tc.sign, isOdd, tc.residue)
            assertEquals(tc.expectedRoundUp, observedRoundUp, tc.toString())
        }
    }
}
