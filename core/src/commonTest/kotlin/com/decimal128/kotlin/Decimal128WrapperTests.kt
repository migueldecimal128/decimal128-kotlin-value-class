// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Exercises the public wrapper surface end-to-end, through the `…wrapper` API a
// real consumer sees, sitting on top of the validated Core.
//
// Ported from the Swift WrapperTests. Two structural differences from Swift:
//
//  1. Value equality is asserted with `isEqual` (IEEE), not `==`: in Kotlin `==`
//     binds to `equals`, which the wrapper deliberately leaves at its default
//     (deferred — see WrapperLayer.md §4.2), so `==` here is reference identity.
//  2. Swift's literal conformances, `Comparable`/`sorted()`, `init(exactly:)`,
//     and mutating `negate()` have no Kotlin analog; those tests are adapted to
//     explicit construction / `isLess` / unary `-`.

class Decimal128WrapperTests {

    // Parse a string literal that is known-valid (the Swift `Decimal128("…")`).
    private fun d(s: String): Decimal128 = Decimal128.parse(s) ?: error("unparseable: $s")

    @Test fun constructFromInt() {
        assertEquals("42", Decimal128(42).toString())
        assertEquals("-7", Decimal128(-7).toString())
        assertTrue(Decimal128(0).isZero)
    }

    @Test fun parseValidAndInvalid() {
        assertEquals("3.14", Decimal128.parse("3.14")?.toString())
        assertNotNull(Decimal128.parse("-1E+10"))
        assertNull(Decimal128.parse("not a number"))

        // Throwing variant (mirrors String.toInt): valid parses, malformed throws.
        assertEquals("3.14", "3.14".toDecimal128().toString())
        assertTrue((Decimal128(1) + Decimal128(2)).isEqual("3".toDecimal128()))
        assertFailsWith<NumberFormatException> { "not a number".toDecimal128() }

        // OrNull variant: null on malformed, value otherwise.
        assertEquals("3.14", "3.14".toDecimal128OrNull()?.toString())
        assertNull("not a number".toDecimal128OrNull())

        // OrNaN variant: quiet NaN on malformed, value otherwise.
        assertEquals("3.14", "3.14".toDecimal128OrNaN().toString())
        assertTrue("not a number".toDecimal128OrNaN().isNaN())
    }

    @Test fun constructionFromValueAndString() {
        val a = Decimal128(100)
        val b = d("2.5")
        assertTrue(a.isEqual(Decimal128(100)))
        assertEquals("2.5", b.toString())
    }

    @Test fun arithmetic() {
        val x = d("0.1")
        val y = d("0.2")
        // The headline decimal property: 0.1 + 0.2 is exactly 0.3.
        assertEquals("0.3", (x + y).toString())
        assertTrue((Decimal128(6) * Decimal128(7)).isEqual(Decimal128(42)))
        assertTrue((Decimal128(10) - Decimal128(3)).isEqual(Decimal128(7)))
        assertTrue((Decimal128(1) / Decimal128(4)).isEqual(d("0.25")))
    }

    @Test fun accumulation() {
        // Kotlin synthesizes +=/-=/*= from the plus/minus/times operators.
        var acc = Decimal128(0)
        acc += Decimal128(5)
        acc -= Decimal128(2)
        acc *= Decimal128(4)
        assertTrue(acc.isEqual(Decimal128(12)))
    }

    @Test fun comparingAndSorting() {
        val unsorted = listOf(3, 1, 2, -5, 10).map { Decimal128(it) }
        val sorted = unsorted.sortedWith { p, q ->
            when {
                p.isLess(q) -> -1
                q.isLess(p) -> 1
                else -> 0
            }
        }
        val expected = listOf(-5, 1, 2, 3, 10).map { Decimal128(it) }
        for (i in expected.indices) assertTrue(sorted[i].isEqual(expected[i]))
        assertTrue(Decimal128(1).isLess(Decimal128(2)))
        assertTrue(Decimal128.ZERO.isEqual(Decimal128(0)))
    }

    @Test fun ieeeEqualitySemantics() {
        // +0 == -0, and NaN != NaN, matching Double.
        assertTrue(Decimal128(0).isEqual(-Decimal128(0)))
        assertFalse(Decimal128.NAN.isEqual(Decimal128.NAN))
        assertFalse(Decimal128.NAN.isLess(Decimal128(1)))
    }

    @Test fun signAndMagnitude() {
        assertEquals("-3", (-Decimal128(3)).toString())
        assertTrue(Decimal128(-9).absoluteValue.isEqual(Decimal128(9)))
        var v = Decimal128(4)
        v = -v
        assertTrue(v.isEqual(Decimal128(-4)))
    }

    @Test fun classification() {
        assertTrue(Decimal128.POSITIVE_INFINITY.isInfinite())
        assertTrue((-Decimal128.POSITIVE_INFINITY).isInfinite())
        assertTrue(Decimal128.NAN.isNaN())
        assertTrue(Decimal128.SIGNALING_NAN.isSignalingNaN)
        assertTrue(Decimal128(0).isFinite())
        assertTrue(Decimal128(-1).isNegative)
        assertFalse(Decimal128(1).isNegative)
    }

    @Test fun roundingModeBridge() {
        val third = Rounding.TOWARD_ZERO.divide(Decimal128(1), Decimal128(3))
        // Toward-zero keeps the last digit a 3, never rounding the tail up.
        assertTrue(third.string().endsWith("3"))

        val up = Rounding.TOWARD_POSITIVE.divide(Decimal128(1), Decimal128(3))
        assertTrue(up.string().endsWith("4"))
    }

    @Test fun formatStyles() {
        val v = d("1500")
        assertEquals("1500", v.string(DecimalStyle.AUTOMATIC))
        assertEquals("1.500E+3", v.string(DecimalStyle.EXPONENTIAL))
        assertEquals("1500E+0", v.string(DecimalStyle.COEFFICIENT_EXPONENT))
        assertEquals("+1500E+0", v.string(DecimalStyle.INTEL_LIBBID))
        assertEquals("-50E-3", d("-0.050").string(DecimalStyle.INTEL_LIBBID))
        assertEquals("-Inf", d("-Infinity").string(DecimalStyle.INTEL_LIBBID))
        assertEquals("+NaN", d("NaN12").string(DecimalStyle.INTEL_LIBBID)) // no payload
        assertEquals("-SNaN", d("-sNaN").string(DecimalStyle.INTEL_LIBBID))
        // Engineering keeps a value within plain range as-is.
        assertEquals("1500", v.string(DecimalStyle.ENGINEERING))

        val w = d("0.00001234")
        assertEquals("1.234E-5", w.string(DecimalStyle.EXPONENTIAL))
        assertEquals("0.00001234", w.string())
    }

    @Test fun decimalFlagsBitLayout() {
        // Raw bit positions are load-bearing: they must equal the core's
        // Exception754 ordering so a snapshot crosses as a bare Int.
        assertEquals(1 shl 0, DecimalFlags.INVALID_OPERATION.rawValue)
        assertEquals(1 shl 1, DecimalFlags.DIVISION_BY_ZERO.rawValue)
        assertEquals(1 shl 2, DecimalFlags.OVERFLOW.rawValue)
        assertEquals(1 shl 3, DecimalFlags.UNDERFLOW.rawValue)
        assertEquals(1 shl 4, DecimalFlags.INEXACT.rawValue)
    }

    @Test fun decimalFlagsSetAlgebra() {
        var f = DecimalFlags.INEXACT + DecimalFlags.OVERFLOW
        assertTrue(DecimalFlags.OVERFLOW in f)
        assertFalse(DecimalFlags.UNDERFLOW in f)
        assertEquals((1 shl 4) or (1 shl 2), f.rawValue)
        f += DecimalFlags.UNDERFLOW
        assertTrue(DecimalFlags.UNDERFLOW in f)
        // Round-trips through the raw Int the core boundary hands back; the
        // value class gives structural equality for free.
        assertEquals(f, DecimalFlags(f.rawValue))
        assertTrue(DecimalFlags.NONE.isEmpty)
    }

    @Test fun contextAccumulatesAndClearsFlags() {
        val ctx = DecimalContext()
        assertTrue(ctx.raisedFlags.isEmpty)

        // 1/3 is inexact.
        ctx.divide(Decimal128(1), Decimal128(3))
        assertTrue(DecimalFlags.INEXACT in ctx.raisedFlags)

        ctx.clearFlags()
        assertTrue(ctx.raisedFlags.isEmpty)

        // An exact operation raises nothing.
        ctx.add(Decimal128(2), Decimal128(2))
        assertTrue(ctx.raisedFlags.isEmpty)
    }

    @Test fun contextSignalsDivisionByZero() {
        val ctx = DecimalContext()
        val result = ctx.divide(Decimal128(1), Decimal128(0))
        assertTrue(result.isInfinite())
        assertTrue(DecimalFlags.DIVISION_BY_ZERO in ctx.raisedFlags)
    }

    @Test fun contextRoundingDirects() {
        val down = DecimalContext(Rounding.TOWARD_ZERO)
        val up = DecimalContext(Rounding.TOWARD_POSITIVE)
        val a = down.divide(Decimal128(2), Decimal128(3))
        val b = up.divide(Decimal128(2), Decimal128(3))
        assertTrue(a.string().endsWith("6"))   // 0.666…6 truncated
        assertTrue(b.string().endsWith("7"))   // rounded up
        assertTrue(DecimalFlags.INEXACT in down.raisedFlags)
    }

    @Test fun squareRootAndFma() {
        assertTrue(Decimal128(144).sqrt().isEqual(Decimal128(12)))
        assertTrue(Decimal128(9).sqrt().isEqual(Decimal128(3)))
        // a*b + c = 2*3 + 1 with a single rounding.
        assertTrue(Decimal128.fma(Decimal128(2), Decimal128(3), Decimal128(1)).isEqual(Decimal128(7)))

        val ctx = DecimalContext()
        ctx.sqrt(Decimal128(2))   // √2 is inexact
        assertTrue(DecimalFlags.INEXACT in ctx.raisedFlags)
    }

    @Test fun transcendentals() {
        assertTrue(Decimal128(0).exp().isEqual(Decimal128(1)))     // e^0 = 1
        assertTrue(Decimal128(2).exp10().isEqual(Decimal128(100))) // 10^2 = 100
        assertTrue(Decimal128(1).log().isEqual(Decimal128(0)))      // ln 1 = 0
        assertTrue(d("1000").log10().isEqual(Decimal128(3)))       // log10 1000 = 3
    }

    @Test fun remainders() {
        // Truncating: quotient toward zero (5/3 -> 1, rem 2).
        assertTrue(Decimal128(5).remainderTrunc(Decimal128(3)).isEqual(Decimal128(2)))
        // The `%` operator binds to the truncating remainder.
        assertTrue((Decimal128(5) % Decimal128(3)).isEqual(Decimal128(2)))
        // IEEE nearest: quotient to nearest even (5/3 -> 2, rem -1).
        assertTrue(Decimal128(5).remainderNear(Decimal128(3)).isEqual(Decimal128(-1)))
    }

    @Test fun roundToIntegral() {
        assertTrue(d("2.5").round().isEqual(Decimal128(2)))   // ties to even
        assertTrue(d("3.5").round().isEqual(Decimal128(4)))   // ties to even
        assertTrue(Rounding.TOWARD_ZERO.roundToIntegral(d("2.5")).isEqual(Decimal128(2)))
        assertTrue(Rounding.TOWARD_POSITIVE.roundToIntegral(d("2.5")).isEqual(Decimal128(3)))

        val ctx = DecimalContext()
        ctx.roundToIntegral(d("2.5"))
        assertTrue(DecimalFlags.INEXACT in ctx.raisedFlags)
    }

    @Test fun adjacentValues() {
        assertTrue(Decimal128(1).nextUp().isLess(Decimal128(1)).not())
        assertTrue(Decimal128(1).isLess(Decimal128(1).nextUp()))
        assertTrue(Decimal128(1).nextDown().isLess(Decimal128(1)))
    }

    @Test fun scaleAndQuantum() {
        assertTrue(Decimal128(5).scaleB(byPowerOf10 = 2).isEqual(Decimal128(500)))
        val v = d("2.5")
        assertEquals("2.5", v.quantized(d("0.1")).string())
        assertEquals("2", v.quantized(Decimal128(1)).string())   // to integer, ties to even
        assertTrue(v.hasSameQuantum(d("0.1")))
        assertFalse(v.hasSameQuantum(Decimal128(1)))
    }

    @Test fun minMax() {
        assertTrue(Decimal128.minimum(Decimal128(2), Decimal128(5)).isEqual(Decimal128(2)))
        assertTrue(Decimal128.maximum(Decimal128(2), Decimal128(5)).isEqual(Decimal128(5)))
        assertTrue(Decimal128.minimumMagnitude(Decimal128(-3), Decimal128(2)).isEqual(Decimal128(2)))
        assertTrue(Decimal128.maximumMagnitude(Decimal128(-3), Decimal128(2)).isEqual(Decimal128(-3)))
        // NaN propagates (IEEE 754-2019 minimum/maximum).
        assertTrue(Decimal128.minimum(Decimal128.NAN, Decimal128(5)).isNaN())
    }

    @Test fun finerClassification() {
        assertTrue(Decimal128(1).isNormal)
        assertFalse(Decimal128(0).isNormal)
        assertTrue(Decimal128(1).isCanonical)
        assertFalse(Decimal128(1).isSubnormal)
        assertTrue(d("1E-6176").isSubnormal)
    }

    @Test fun totalOrderAndCopySign() {
        assertTrue(Decimal128(1).isTotallyOrderedBelowOrEqualTo(Decimal128(2)))
        assertFalse(Decimal128(2).isTotallyOrderedBelowOrEqualTo(Decimal128(1)))
        // NaN is greatest in total order.
        assertTrue(Decimal128(1).isTotallyOrderedBelowOrEqualTo(Decimal128.NAN))

        // magnitude of 5, sign taken from -1 → -5.
        assertTrue(Decimal128(5).withSign(sign = Decimal128(-1)).isEqual(Decimal128(-5)))
        assertTrue(Decimal128(-5).withSign(sign = Decimal128(1)).isEqual(Decimal128(5)))
    }

    @Test fun threeWayCompare() {
        assertEquals(DecimalComparison.ASCENDING, Decimal128(1).comparePartial(Decimal128(2)))
        assertEquals(DecimalComparison.EQUAL, Decimal128(2).comparePartial(Decimal128(2)))
        assertEquals(DecimalComparison.DESCENDING, Decimal128(3).comparePartial(Decimal128(2)))
        assertEquals(DecimalComparison.UNORDERED, Decimal128.NAN.comparePartial(Decimal128(1)))
        // Cohorts compare numerically equal under the IEEE compare.
        assertEquals(DecimalComparison.EQUAL, d("1.0").comparePartial(d("1.00")))
    }

    @Test fun compareSignalsOnNaN() {
        // Quiet compare: a quiet NaN does not signal; a signaling NaN does.
        val q = DecimalContext()
        q.comparePartial(Decimal128.NAN, Decimal128(1))
        assertTrue(q.raisedFlags.isEmpty)

        val s = DecimalContext()
        s.comparePartial(Decimal128.SIGNALING_NAN, Decimal128(1))
        assertTrue(DecimalFlags.INVALID_OPERATION in s.raisedFlags)

        // Signaling compare: even a quiet NaN signals.
        val sig = DecimalContext()
        val r = sig.comparePartialSignaling(Decimal128.NAN, Decimal128(1))
        assertEquals(DecimalComparison.UNORDERED, r)
        assertTrue(DecimalFlags.INVALID_OPERATION in sig.raisedFlags)
    }

    @Test fun totalOrderingThreeWay() {
        assertEquals(DecimalComparison.ASCENDING, Decimal128(1).totalOrdering(Decimal128(2)))
        assertEquals(DecimalComparison.EQUAL, Decimal128(2).totalOrdering(Decimal128(2)))
        // Distinct cohorts are NOT equal under total order.
        assertTrue(d("1.0").totalOrdering(d("1.00")) != DecimalComparison.EQUAL)
        // Magnitude total order ignores sign.
        assertEquals(DecimalComparison.EQUAL, Decimal128(-5).totalMagnitudeOrdering(Decimal128(5)))
    }

    @Test fun ieeePredicates() {
        assertTrue(Decimal128(1).isEqual(Decimal128(1)))
        assertTrue(Decimal128(1).isLess(Decimal128(2)))
        assertTrue(Decimal128(2).isLessThanOrEqualTo(Decimal128(2)))
        assertTrue(Decimal128.NAN.isUnordered(Decimal128(1)))
        assertFalse(Decimal128(1).isUnordered(Decimal128(2)))
        // NaN is unequal and not less-than anything.
        assertFalse(Decimal128.NAN.isEqual(Decimal128.NAN))
        assertFalse(Decimal128.NAN.isLess(Decimal128(1)))
    }

    @Test fun integerDivisionAndRemainder() {
        assertTrue(Decimal128(7).integerDivided(Decimal128(2)).isEqual(Decimal128(3)))
        val ctx = DecimalContext()
        val r = ctx.remainderNear(Decimal128(7), Decimal128(0))
        assertTrue(r.isNaN())
        assertTrue(DecimalFlags.INVALID_OPERATION in ctx.raisedFlags)
    }

    @Test fun minMaxNumberIgnoresNaN() {
        // "Number" forms return the number when one operand is NaN…
        assertTrue(Decimal128.maximumNumber(Decimal128.NAN, Decimal128(5)).isEqual(Decimal128(5)))
        assertTrue(Decimal128.minimumNumber(Decimal128(2), Decimal128.NAN).isEqual(Decimal128(2)))
        // …whereas the propagating forms yield NaN.
        assertTrue(Decimal128.maximum(Decimal128.NAN, Decimal128(5)).isNaN())
    }

    @Test fun contextParseIEEE() {
        // Valid, in-precision: exact, no flags.
        val ctx = DecimalContext()
        assertEquals("3.14", ctx.parseOrNaN("3.14").string())
        assertTrue(ctx.raisedFlags.isEmpty)

        // Over-precision literal (35 digits) is rounded → inexact.
        val ctxRound = DecimalContext()
        val v = ctxRound.parseOrNaN("1.0000000000000000000000000000000005")
        assertTrue(v.isFinite())
        assertTrue(DecimalFlags.INEXACT in ctxRound.raisedFlags)

        // Malformed input → quiet NaN + invalidOperation (never null/trap).
        val ctxBad = DecimalContext()
        assertTrue(ctxBad.parseOrNaN("not a number").isNaN())
        assertTrue(DecimalFlags.INVALID_OPERATION in ctxBad.raisedFlags)

        // Rounding direction governs the over-precision rounding.
        val up = DecimalContext(Rounding.TOWARD_POSITIVE)
        val r = up.parseOrNaN("1.0000000000000000000000000000000001")
        assertTrue(r.string().endsWith("1"))   // rounded up at the 34th digit
    }

    @Test fun classAndQuantumExponent() {
        assertEquals(DecimalClass.POSITIVE_NORMAL, Decimal128(1).decimalClass)
        assertEquals(DecimalClass.NEGATIVE_NORMAL, Decimal128(-1).decimalClass)
        assertEquals(DecimalClass.POSITIVE_ZERO, Decimal128(0).decimalClass)
        assertEquals(DecimalClass.NEGATIVE_ZERO, (-Decimal128(0)).decimalClass)
        assertEquals(DecimalClass.POSITIVE_INFINITY, Decimal128.POSITIVE_INFINITY.decimalClass)
        assertEquals(DecimalClass.QUIET_NAN, Decimal128.NAN.decimalClass)
        assertEquals(DecimalClass.SIGNALING_NAN, Decimal128.SIGNALING_NAN.decimalClass)
        assertEquals(DecimalClass.POSITIVE_SUBNORMAL, d("1E-6176").decimalClass)

        // Quantum exponent = the value's decimal (stored) exponent.
        assertEquals(-2, d("1.00").quantumExponent())
        assertEquals(5, d("1E5").quantumExponent())
        // NaN is an invalid quantum query.
        val ctx = DecimalContext()
        ctx.quantumExponent(Decimal128.NAN)
        assertTrue(DecimalFlags.INVALID_OPERATION in ctx.raisedFlags)
    }

    @Test fun toInt64Conversions() {
        val threeSeven = d("3.7")
        val twoFive = d("2.5")

        // (a) Range guard: rounding-independent, range only (not integrality).
        assertTrue(threeSeven.fitsInLong)
        assertTrue(threeSeven.fitsInULong)
        assertTrue((-threeSeven).fitsInLong)
        assertFalse((-threeSeven).fitsInULong)               // negative nonzero
        assertFalse(d("1E100").fitsInLong)
        assertFalse(Decimal128.NAN.fitsInLong)

        // (b) Fallible-exact: succeeds only for exact integers in range.
        assertEquals(3L, Decimal128(3).toLongExact())
        assertEquals(-3L, Decimal128(-3).toLongExact())
        assertEquals(3L, Decimal128(3).toLongOrNull())
        assertEquals(3uL, Decimal128(3).toULongExact())
        assertEquals(0uL, d("-0").toULongExact())            // -0 converts to 0
        assertNull(threeSeven.toLongOrNull())                // fractional → null
        assertNull(Decimal128(-3).toULongOrNull())           // negative → null
        assertNull(d("1E100").toLongOrNull())                // out of range → null
        assertNull(Decimal128.NAN.toLongOrNull())            // NaN → null
        assertFailsWith<ArithmeticException> { threeSeven.toLongExact() }
        assertFailsWith<ArithmeticException> { Decimal128(-3).toULongExact() }

        // (c) Directed forms round a fraction (unchanged).
        assertEquals(4L, Rounding.TIES_TO_EVEN.toInt64(threeSeven))
        assertEquals(2L, Rounding.TIES_TO_EVEN.toInt64(twoFive))      // ties to even
        assertEquals(3L, Rounding.TOWARD_POSITIVE.toInt64(twoFive))

        // signal-inexact variant records a discarded fraction…
        val ctx = DecimalContext()
        ctx.toInt64SignalingInexact(threeSeven)
        assertTrue(DecimalFlags.INEXACT in ctx.raisedFlags)
        // …but an exact value raises nothing.
        val ctxExact = DecimalContext()
        ctxExact.toInt64SignalingInexact(Decimal128(5))
        assertTrue(ctxExact.raisedFlags.isEmpty)

        // Out-of-range is an invalid conversion.
        val ctxRange = DecimalContext()
        ctxRange.toInt64(d("1E100"))
        assertTrue(DecimalFlags.INVALID_OPERATION in ctxRange.raisedFlags)
    }

    @Test fun bidDpdInterchange() {
        // Both encodings round-trip losslessly, preserving value AND cohort.
        val bits = LongArray(2)
        for (s in listOf("3.14", "-1E+10", "0", "-0", "1.00", "Infinity", "-Infinity", "NaN")) {
            val v = d(s)
            val raw = v.string(DecimalStyle.COEFFICIENT_EXPONENT)
            v.toBid128(bits)
            val fromBid = Decimal128.fromBid128(bits[0], bits[1])
            v.toDpd128(bits)
            val fromDpd = Decimal128.fromDpd128(bits[0], bits[1])
            assertEquals(raw, fromBid.string(DecimalStyle.COEFFICIENT_EXPONENT))
            assertEquals(raw, fromDpd.string(DecimalStyle.COEFFICIENT_EXPONENT))
        }
        // Cohort survives the round trip (1.00 stays 1.00, not 1).
        val oneHundredths = d("1.00")
        oneHundredths.toDpd128(bits)
        val rt = Decimal128.fromDpd128(bits[0], bits[1])
        assertEquals("1.00", rt.string())
        // The two encodings of the same value decode equal.
        val fortyTwo = Decimal128(42)
        fortyTwo.toBid128(bits)
        assertTrue(
            Decimal128.fromBid128(bits[0], bits[1]).isEqual(fortyTwo))
    }

    @Test fun stripTrailingZerosAndLogB() {
        assertEquals("1.2", d("1.200").strippingTrailingZeros().string())
        assertTrue(d("1000").logB().isEqual(Decimal128(3)))   // adjusted exponent

        val ctx = DecimalContext()
        val r = ctx.logB(Decimal128(0))
        assertTrue(r.isInfinite() && r.isNegative)              // logB(0) = -∞
        assertTrue(DecimalFlags.DIVISION_BY_ZERO in ctx.raisedFlags)
    }
}
