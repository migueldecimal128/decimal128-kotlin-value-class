// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals

// Residue conformance (D17). Runs on every target (no BigInteger).
class TestResidue {

    @Test
    fun encodingValuesAreFrozen() {
        assertEquals(0, RESIDUE_EXACT)
        assertEquals(1, RESIDUE_LT_HALF)
        assertEquals(2, RESIDUE_HALF)
        assertEquals(3, RESIDUE_GT_HALF)
    }

    @Test
    fun fromDecimalDigit_mapsEachDigit() {
        assertEquals(RESIDUE_EXACT, residueFromDecimalDigit(0))
        assertEquals(RESIDUE_LT_HALF, residueFromDecimalDigit(1))
        assertEquals(RESIDUE_LT_HALF, residueFromDecimalDigit(4))
        assertEquals(RESIDUE_HALF, residueFromDecimalDigit(5))
        assertEquals(RESIDUE_GT_HALF, residueFromDecimalDigit(6))
        assertEquals(RESIDUE_GT_HALF, residueFromDecimalDigit(9))
    }
}
