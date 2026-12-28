// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

// Ported from Swift Tests/PrimitiveTests/TestU128Div10.swift.
class TestU128Div10 {

    private class TC(val name: String, val n: BigInt, val expectedResidue: Int)

    private val tcs = listOf(
        TC("zero", BigInt.ZERO, RESIDUE_EXACT),
        TC("small_exact", BigInt.from(100L), RESIDUE_EXACT),
        TC("small_ltHalf", BigInt.from(102L), RESIDUE_LT_HALF),
        TC("small_half", BigInt.from(105L), RESIDUE_HALF),
        TC("small_gtHalf", BigInt.from(107L), RESIDUE_GT_HALF),
        TC("uint64_boundary", M64MASK, RESIDUE_HALF),
        TC("uint128_max", M128 - BigInt.ONE, RESIDUE_HALF),
    )

    @Test
    fun testCases() {
        for (tc in tcs) {
            val limbs = limbsOf(tc.n)
            val r = div1e1_q128res_128_magic(limbs[0], limbs[1])
            assertEquals((tc.n / ten(1)).toString(), big128(r.quotDw0, r.quotDw1).toString(), tc.name)
            assertEquals(tc.expectedResidue, r.residue, tc.name)
        }
    }
}
