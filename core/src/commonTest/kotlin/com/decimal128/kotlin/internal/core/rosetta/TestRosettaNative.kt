// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.Test

// Rosetta — proof that the native dialect (Source.NATIVE) runs through the same
// dispatch + reconcile core as the three corpora.
class TestRosettaNative {

    @Test
    fun assertOneArithmetic() {
        RosettaShim.assertOne("d128_add_ctx TIES_TO_EVEN 1.5 2.5 -> 4.0")
        RosettaShim.assertOne("d128_divide_ctx TIES_TO_EVEN 1 3 -> 0.3333333333333333333333333333333333 x")
    }

    @Test
    fun assertOnePredicate() {
        RosettaShim.assertOne("d128_isLess_ctx TIES_TO_EVEN -Inf 0 -> 1")
    }

    @Test
    fun inlineArithmetic() {
        RosettaShim.nativeLines(
            listOf(
                "d128_add_ctx TIES_TO_EVEN 1 2 -> 3",
                "d128_subtract_ctx TIES_TO_EVEN 5 2 -> 3",
                "d128_multiply_ctx TIES_TO_EVEN 1.5 2 -> 3.0",
                "d128_divide_ctx TIES_TO_EVEN 1 4 -> 0.25",
                "d128_fma_ctx TIES_TO_EVEN 2 3 4 -> 10",
                "d128_sqrt_ctx TIES_TO_EVEN 4 -> 2"
            )
        )
    }

    @Test
    fun inlinePredicates() {
        RosettaShim.nativeLines(
            listOf(
                "d128_isNaN TIES_TO_EVEN NaN -> 1",
                "d128_isNaN TIES_TO_EVEN 1 -> 0",
                "d128_isInf TIES_TO_EVEN Inf -> 1",
                "d128_isZero TIES_TO_EVEN 0 -> 1",
                "d128_isSigned TIES_TO_EVEN -1 -> 1",
                "d128_isLess_ctx TIES_TO_EVEN 1 2 -> 1",
                "d128_isGreater_ctx TIES_TO_EVEN 1 2 -> 0",
                "d128_isEqual_ctx TIES_TO_EVEN 1.0 1 -> 1",
                "d128_compare_ctx TIES_TO_EVEN 1 2 -> -1",
                "d128_compare_ctx TIES_TO_EVEN 2 2 -> 0",
                "d128_compareTotal TIES_TO_EVEN 1 2 -> -1"
            )
        )
    }
}
