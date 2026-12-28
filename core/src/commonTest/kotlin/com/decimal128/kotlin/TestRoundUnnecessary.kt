// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// Rounding.UNNECESSARY: an exact result comes back unchanged (the same value and
// quantum as toward-zero); a result that needs rounding throws ArithmeticException
// ("Rounding necessary"). Every operation that takes a rounding direction is covered,
// on the Rounding receiver and on a DecimalContext.

class TestRoundUnnecessary {

    private val u = Rounding.UNNECESSARY
    private val tz = Rounding.TOWARD_ZERO

    private fun d(s: String): Decimal128 = s.toDecimal128()

    private fun assertExact(expected: Decimal128, actual: Decimal128) {
        assertEquals(expected.toString(), actual.toString())
    }

    private fun assertRounds(block: () -> Unit) {
        val e = assertFailsWith<ArithmeticException> { block() }
        assertEquals("Rounding necessary", e.message)
    }

    @Test
    fun arithmetic() {
        val big = d("9999999999999999999999999999999999")
        assertExact(tz.add(d("1.5"), d("2.25")), u.add(d("1.5"), d("2.25")))
        assertRounds { u.add(big, d("0.5")) }
        assertExact(tz.subtract(d("1.5"), d("2.25")), u.subtract(d("1.5"), d("2.25")))
        assertRounds { u.subtract(big, d("-0.5")) }
        assertExact(d("2.25"), u.multiply(d("1.5"), d("1.5")))
        assertRounds { u.multiply(d("1.000000000000000000000000000000001"), d("1.000000000000000000000000000000001")) }
        assertExact(d("2.25"), u.square(d("1.5")))
        assertRounds { u.square(d("1.000000000000000000000000000000001")) }
        assertExact(d("0.25"), u.divide(d("1"), d("4")))
        assertRounds { u.divide(d("1"), d("3")) }
        assertExact(d("7"), u.fma(d("2"), d("3"), d("1")))
        assertRounds { u.fma(d("1.000000000000000000000000000000001"), d("1.000000000000000000000000000000001"), d("1")) }
        assertExact(d("2"), u.sqrt(d("4")))
        assertRounds { u.sqrt(d("2")) }
    }

    // Overflow needs rounding; an exact subnormal and the non-finite results do not.
    @Test
    fun overflowUnderflowAndSpecials() {
        assertRounds { u.multiply(d("9E+6144"), d("10")) }
        assertExact(d("1E-6176"), u.divide(d("1E-6175"), d("10")))
        assertTrue(u.add(Decimal128.NAN, d("1")).isNaN())
        assertExact(tz.divide(d("1"), d("0")), u.divide(d("1"), d("0")))
    }

    @Test
    fun integralAndQuantize() {
        assertExact(d("3"), u.roundToIntegral(d("3.0")))
        // roundToIntegral never signals inexact, but unnecessary still fails.
        assertRounds { u.roundToIntegral(d("2.5")) }
        assertExact(d("1.5"), u.quantized(d("1.50"), d("0.1")))
        assertRounds { u.quantized(d("1.55"), d("0.1")) }
    }

    // A fractional input fails; an integral value out of range is the invalid
    // sentinel, as in every direction.
    @Test
    fun integerConversions() {
        assertEquals(42L, u.toInt64(d("42.0")))
        assertRounds { u.toInt64(d("42.5")) }
        assertEquals(Long.MIN_VALUE, u.toInt64(d("1E+30")))
        assertEquals(-42L, u.toInt64SignalingInexact(d("-42")))
        assertRounds { u.toInt64SignalingInexact(d("-42.5")) }
        assertEquals(42uL, u.toUInt64(d("42")))
        assertRounds { u.toUInt64(d("0.5")) }
        assertEquals(42uL, u.toUInt64SignalingInexact(d("42")))
        assertRounds { u.toUInt64SignalingInexact(d("42.1")) }
    }

    @Test
    fun transcendentals() {
        assertExact(tz.exp(d("0")), u.exp(d("0")))
        assertRounds { u.exp(d("1")) }
        assertExact(tz.exp10(d("2")), u.exp10(d("2")))
        assertRounds { u.exp10(d("0.5")) }
        assertExact(tz.log(d("1")), u.log(d("1")))
        assertRounds { u.log(d("2")) }
        assertExact(tz.log10(d("100")), u.log10(d("100")))
        assertRounds { u.log10(d("2")) }
        assertExact(tz.logp1(d("0")), u.logp1(d("0")))
        assertRounds { u.logp1(d("1")) }
        assertExact(tz.log2p1(d("1")), u.log2p1(d("1")))
        assertRounds { u.log2p1(d("2")) }
        assertExact(tz.log10p1(d("99")), u.log10p1(d("99")))
        assertRounds { u.log10p1(d("1")) }
        assertExact(tz.expm1(d("0")), u.expm1(d("0")))
        assertRounds { u.expm1(d("1")) }
        assertExact(tz.exp10m1(d("2")), u.exp10m1(d("2")))
        assertRounds { u.exp10m1(d("0.5")) }
        assertExact(d("1024"), u.pown(d("2"), 10))
        assertRounds { u.pown(d("3"), -1) }
        assertExact(tz.pow(d("2"), d("3")), u.pow(d("2"), d("3")))
        assertRounds { u.pow(d("2"), d("0.5")) }
        assertExact(tz.rootn(d("8"), 3), u.rootn(d("8"), 3))
        assertRounds { u.rootn(d("2"), 2) }
        assertExact(tz.compound(d("1"), 3), u.compound(d("1"), 3))
        assertRounds { u.compound(d("0.1"), 50) }
    }

    // On a context: an exact result raises no flags; parse and scaleB, which round
    // only through a context, fail when they would round.
    @Test
    fun onContext() {
        val ctx = DecimalContext(Rounding.UNNECESSARY)
        assertExact(d("3.75"), ctx.add(d("1.5"), d("2.25")))
        assertEquals(DecimalFlags(0), ctx.raisedFlags)
        assertRounds { ctx.divide(d("1"), d("3")) }
        assertExact(d("1.5"), ctx.parseOrNaN("1.5"))
        assertRounds { ctx.parseOrNaN("1.00000000000000000000000000000000001") }
        assertExact(d("1E+7"), ctx.scaleB(d("1"), 7))
        assertRounds { ctx.scaleB(d("1"), 7000) }
        assertEquals(DecimalFlags(0), ctx.raisedFlags)
    }
}
