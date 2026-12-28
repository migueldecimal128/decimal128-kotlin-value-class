// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Exercises the composite quiet predicates on Decimal128 and the signaling
// predicate family on DecimalContext (which raise invalidOperation on any
// NaN operand). See DecimalComparison.kt.
class TestCompareFamily {

    private fun d(s: String): Decimal128 = Decimal128.parse(s) ?: error("unparseable: $s")

    @Test
    fun quietComposites() {
        val two = d("2")
        val three = d("3")
        val nan = Decimal128.NAN

        // isNotGreater == NOT(self > other): true when <= or unordered.
        assertTrue(two.isNotGreater(three))
        assertFalse(three.isNotGreater(two))
        assertTrue(two.isNotGreater(nan))

        // isNotLess == NOT(self < other): mirror.
        assertTrue(three.isNotLess(two))
        assertFalse(two.isNotLess(three))
        assertTrue(two.isNotLess(nan))

        // isOrdered: true iff neither operand is NaN.
        assertTrue(two.isOrdered(three))
        assertFalse(two.isOrdered(nan))

        // isGreaterUnordered: self > other OR unordered.
        assertTrue(three.isGreaterUnordered(two))
        assertFalse(two.isGreaterUnordered(three))
        assertTrue(two.isGreaterUnordered(nan))

        // isLessUnordered: self < other OR unordered (mirror).
        assertTrue(two.isLessUnordered(three))
        assertFalse(three.isLessUnordered(two))
        assertTrue(two.isLessUnordered(nan))
    }

    @Test
    fun signalingPredicates() {
        val two = d("2")
        val three = d("3")

        val ctx = DecimalContext(Rounding.TIES_TO_EVEN)

        // Boolean results agree with the ordering; no NaN, so no flag raised.
        assertTrue(ctx.isGreaterSignaling(three, two))
        assertFalse(ctx.isGreaterSignaling(two, three))
        assertTrue(ctx.isLessSignaling(two, three))
        assertTrue(ctx.isEqualSignaling(two, d("2.0")))
        assertTrue(ctx.isNotEqualSignaling(two, three))
        assertTrue(ctx.isLessThanOrEqualToSignaling(two, d("2.0")))
        assertTrue(ctx.isGreaterThanOrEqualToSignaling(three, two))
        assertTrue(ctx.isNotGreaterSignaling(two, three))
        assertTrue(ctx.isNotLessSignaling(three, two))
        assertTrue(ctx.isOrderedSignaling(two, three))
        assertFalse(ctx.isUnorderedSignaling(two, three))
        assertFalse(DecimalFlags.INVALID_OPERATION in ctx.raisedFlags)
    }

    @Test
    fun signalingRaisesOnNaN() {
        val two = d("2")
        val nan = Decimal128.NAN

        val ctx = DecimalContext(Rounding.TIES_TO_EVEN)
        assertFalse(DecimalFlags.INVALID_OPERATION in ctx.raisedFlags)

        // Any NaN operand raises invalidOperation into the context.
        ctx.isGreaterSignaling(two, nan)
        assertTrue(DecimalFlags.INVALID_OPERATION in ctx.raisedFlags)

        // A fresh context: unordered-signaling also signals on NaN.
        val ctx2 = DecimalContext(Rounding.TIES_TO_EVEN)
        ctx2.isUnorderedSignaling(two, nan)
        assertTrue(DecimalFlags.INVALID_OPERATION in ctx2.raisedFlags)
    }
}
