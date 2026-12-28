// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals

// Ported from Swift Tests/PrimitiveTests/TestTrivial.swift.
class TestTrivial {

    @Test
    fun testTrivialPasses() {
        assertEquals(U256.ZERO, U256.ZERO)
    }

    @Test
    fun testOne() {
        assertEquals("1234", U256.from("1234").toString())
    }
}
