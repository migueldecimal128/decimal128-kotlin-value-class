// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Exercises the public quiet comparison predicates on Decimal128
// (the named IEEE forms). See DecimalComparison.kt.
class TestQuietComparison {

    private fun d(s: String): Decimal128 = Decimal128.parse(s) ?: error("unparseable: $s")

    @Test
    fun namedQuietPredicates() {
        val two = d("2")
        val three = d("3")

        assertTrue(two.isEqual(d("2.0")))
        assertTrue(two.isNotEqual(three))
        assertFalse(two.isNotEqual(d("2.0")))

        assertTrue(two.isLess(three))
        assertTrue(two.isLessThanOrEqualTo(d("2.0")))

        assertTrue(three.isGreater(two))
        assertFalse(two.isGreater(three))
        assertFalse(two.isGreater(d("2.0")))

        assertTrue(three.isGreaterThanOrEqualTo(two))
        assertTrue(two.isGreaterThanOrEqualTo(d("2.0")))
        assertFalse(two.isGreaterThanOrEqualTo(three))
    }

    @Test
    fun nanIsUnordered() {
        val two = d("2")
        val nan = Decimal128.NAN

        // NaN is unordered: not-equal is true; ordering predicates are false.
        assertTrue(two.isNotEqual(nan))
        assertFalse(two.isGreater(nan))
        assertFalse(two.isGreaterThanOrEqualTo(nan))
        assertFalse(nan.isGreater(two))
        assertTrue(two.isUnordered(nan))
    }
}
