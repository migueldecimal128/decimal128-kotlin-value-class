// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.bigint.BigInt
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The D48 domain (D48KotlinWorkOrder.md Phase 2; Swift TestD48.swift, Java
// TestD48.java): every D48 operation against the Python decimal prec=48 oracle in
// resources/d48/ops.txt (22,505 vectors, from
// decimal128-workorder/d48-prototype/gen_d48_vectors.py), bit for bit -- sign,
// qExp and coefficient; a zero result only has to be zero (the domain has no -0
// and no zero cohort). Plus the Zig prototype's unit tests, as Swift ported them.
// ops.txt is read from the resources submodule at run time on every target,
// through loadResourcesFileAsString (K-11).
class TestD48 {

    private fun d48(s: String): D48 = d48_parse(s)

    private val mask64 = (BigInt.ONE shl 64) - BigInt.ONE

    // A U320 in decimal (test-only, through BigInt).
    private fun decimal(dw0: Long, dw1: Long, dw2: Long, dw3: Long, dw4: Long): String {
        var r = BigInt.ZERO
        for (dw in longArrayOf(dw4, dw3, dw2, dw1, dw0)) {
            r = (r shl 64) + BigInt.from(dw.toULong())
        }
        return r.toString()
    }

    private fun show(v: D48): String =
        (if (d48_signFlag(v)) "-" else "") + decimal(v.coeffDw0, v.coeffDw1, v.coeffDw2, 0L, 0L) + "E" + d48_qExp(v)

    private fun sameD48(got: D48, want: D48): Boolean {
        if (d48_isZero(want)) {
            return d48_isZero(got)
        }
        return (got.qExpAndSignBit == want.qExpAndSignBit) && (got.coeffDw0 == want.coeffDw0) &&
            (got.coeffDw1 == want.coeffDw1) && (got.coeffDw2 == want.coeffDw2)
    }

    private class Run(val total: Int, val failures: List<String>)

    // Run `op args -> expected` lines; returns the failing lines with what D48 gave.
    private fun runVectors(lines: List<String>): Run {
        var total = 0
        val failures = ArrayList<String>()
        for (raw in lines) {
            val line = raw.trimEnd('\r')
            if (line.isEmpty() || line.startsWith("#")) {
                continue
            }
            val tok = line.split(" ")
            val op = tok[0]
            val arrow = tok.indexOf("->")
            val args = ArrayList<D48>()
            for (i in 1 until arrow) {
                args.add(d48(tok[i]))
            }
            val expected = tok[arrow + 1]
            total += 1
            val ok: Boolean
            val got: String
            when (op) {
                "cmp" -> {
                    val r = d48_cmpMag(args[0], args[1])
                    ok = r == expected.toInt()
                    got = r.toString()
                }
                "tol" -> {
                    val r = d48_toLongOrMin(args[0])
                    ok = r == (if (expected == "MIN") Long.MIN_VALUE else expected.toLong())
                    got = r.toString()
                }
                else -> {
                    val r = when (op) {
                        "add" -> d48_add(args[0], args[1])
                        "sub" -> d48_subtract(args[0], args[1])
                        "mul" -> d48_multiply(args[0], args[1])
                        "sqr" -> d48_square(args[0])
                        "div" -> d48_divide(args[0], args[1])
                        "fma" -> d48_fma(args[0], args[1], args[2])
                        "sqrt" -> d48_sqrt(args[0])
                        "rta" -> d48_roundToIntegralTiesToAway(args[0])
                        "rtn" -> d48_roundToIntegralTowardNegative(args[0])
                        else -> throw AssertionError("unknown op $op")
                    }
                    ok = sameD48(r, d48(expected))
                    got = show(r)
                }
            }
            if (!ok) {
                failures.add("$line  got $got")
            }
        }
        return Run(total, failures)
    }

    @Test
    fun matchesPythonDecimalPrec48Oracle() {
        val text = loadResourcesFileAsString("d48/ops.txt")
        assertNotNull(text, "resources/d48/ops.txt not found")
        val run = runVectors(text.split("\n"))
        for (i in 0 until minOf(20, run.failures.size)) {
            println("D48 FAIL: ${run.failures[i]}")
        }
        println("=== TestD48 ops.txt: ${run.total} vectors, ${run.failures.size} failures ===")
        assertEquals(22_505, run.total)
        assertTrue(run.failures.isEmpty(), "${run.failures.size} of ${run.total} D48 vectors failed")
    }

    // The gate's bite check: a corrupted expected value is reported.
    @Test
    fun corruptedExpectedValueIsReported() {
        val good = "mul -82004105643687E169 10000000000000E-325 -> -820041056436870000000000000E-156"
        val bad = "mul -82004105643687E169 10000000000000E-325 -> -820041056436870000000000001E-156"
        assertTrue(runVectors(listOf(good)).failures.isEmpty())
        assertEquals(1, runVectors(listOf(bad)).failures.size)
    }

    // ----- Zig prototype unit tests, ported (via Swift) -----

    private fun f(sign: Boolean, qExp: Int, coeff: String): D48 = d48((if (sign) "-" else "") + coeff + "E" + qExp)

    private fun pow10(c: Long, k: Int): U320 = mulPow10_320(c, 0L, 0L, 0L, 0L, k)

    @Test
    fun packUnpackSignQExpThreeLimbs() {
        val nines = "9".repeat(48)
        val a = f(true, -1234, nines)
        assertEquals(-1234, d48_qExp(a))
        assertTrue(d48_signFlag(a))
        assertEquals(48, d48_digitLen(a))
        assertTrue(!d48_signFlag(d48_negated(a)))
        assertTrue(d48_isZero(D48_ZERO))
    }

    @Test
    fun multiplyKeepsExactProductsRoundsWideOnes() {
        val z = d48_multiply(f(false, 2, "6"), f(true, 3, "7"))   // 6e2 * -7e3 = -42e5
        assertTrue(d48_signFlag(z) && d48_qExp(z) == 5 && show(z) == "-42E5")
        // (10^48 - 1)^2 = 10^96 - 2*10^48 + 1 -> rounds to 99..98 (48 digits), qExp 48.
        val sq = d48_square(f(false, 0, "9".repeat(48)))
        assertTrue(d48_digitLen(sq) == 48 && d48_qExp(sq) == 48)
        assertEquals("9".repeat(47) + "8E48", show(sq))
        assertEquals("-9E0", show(d48_fromInt32(-9)))
    }

    @Test
    fun finalizeRoundsAndRescales() {
        // 49 nines -> 10^48 after rounding -> 10^47 at qExp 2.
        val p49 = pow10(1L, 49)
        val nines49 = sub_320_320x320(p49.dw0, p49.dw1, p49.dw2, p49.dw3, p49.dw4, 1L, 0L, 0L, 0L, 0L)
        assertEquals("1" + "0".repeat(47) + "E2", show(d48_finalize_320(false, 0, nines49, RESIDUE_EXACT)))
        // 10^95 + 5*10^47: drop 48 -> 10^47 (even), exactly half -> keep; with a
        // sticky incoming residue -> round up.
        val a = pow10(1L, 95)
        val b = pow10(5L, 47)
        val c = add_320_320x320(a.dw0, a.dw1, a.dw2, a.dw3, a.dw4, b.dw0, b.dw1, b.dw2, b.dw3, b.dw4)
        assertEquals("1" + "0".repeat(47) + "E48", show(d48_finalize_320(false, 0, c, RESIDUE_EXACT)))
        assertEquals("1" + "0".repeat(46) + "1E48", show(d48_finalize_320(false, 0, c, RESIDUE_LT_HALF)))
    }

    @Test
    fun cmpMagAlignsExponents() {
        assertEquals(1, d48_cmpMag(f(false, 2, "5"), f(false, 0, "5")))
        assertEquals(0, d48_cmpMag(f(false, 0, "12"), f(false, -1, "120")))
        assertEquals(-1, d48_cmpMag(f(true, 0, "3"), f(false, 0, "9")))
        assertEquals(1, d48_cmpMag(f(false, 100000, "1"), f(false, -100000, "7")))   // huge gap
        assertEquals(-1, d48_cmpMag(D48_ZERO, f(false, -100000, "7")))
        assertEquals(0, d48_cmpMag(D48_ZERO, D48_ZERO))
    }

    @Test
    fun fmaBasicCancellationAndWorstCaseSum() {
        assertEquals("17E0", show(d48_fma(f(false, 0, "3"), f(false, 0, "4"), f(false, 0, "5"))))
        assertTrue(d48_isZero(d48_fma(f(false, 0, "3"), f(false, 0, "4"), f(true, 0, "12"))))
        // x = y = c = 10^48 - 1 at every exponent gap: the like-sign sum stays < 10^96.
        val nines = "9".repeat(48)
        for (gap in -200..200) {
            val r = d48_fma(f(false, 0, nines), f(false, 0, nines), f(false, gap, nines))
            assertEquals(48, d48_digitLen(r), "gap $gap")
        }
    }

    @Test
    fun dividePadsExactQuotientsTo48Digits() {
        val r = d48_divide(f(false, 0, "6"), f(false, 0, "3"))   // 2*10^47 at qExp -47
        assertEquals("2" + "0".repeat(47) + "E-47", show(r))
        assertEquals("3".repeat(48) + "E-48", show(d48_divide(f(false, 0, "1"), f(false, 0, "3"))))
        assertEquals("-" + "6".repeat(47) + "7E-48", show(d48_divide(f(false, 0, "2"), f(true, 0, "3"))))
    }

    @Test
    fun squareRoot() {
        assertEquals(0, d48_sciExp(d48_sqrt(f(false, 0, "4"))))
        assertTrue(d48_isZero(d48_sqrt(D48_ZERO)))
        assertEquals("141421356237309504880168872420969807856967187538E-47", show(d48_sqrt(f(false, 0, "2"))))
    }

    @Test
    fun roundToIntegralAndToLong() {
        assertEquals("3E0", show(d48_roundToIntegralTiesToAway(f(false, -1, "25"))))
        assertEquals("-3E0", show(d48_roundToIntegralTiesToAway(f(true, -1, "25"))))
        assertEquals("2E0", show(d48_roundToIntegralTowardNegative(f(false, -1, "27"))))
        assertEquals("-3E0", show(d48_roundToIntegralTowardNegative(f(true, -1, "21"))))
        assertTrue(d48_isZero(d48_roundToIntegralTiesToAway(f(false, -200, "7"))))
        assertEquals("-1E0", show(d48_roundToIntegralTowardNegative(f(true, -200, "7"))))
        assertEquals(0L, d48_toLongOrMin(D48_ZERO))
        assertEquals(500L, d48_toLongOrMin(f(false, 2, "5")))
        assertEquals(-42L, d48_toLongOrMin(f(true, 0, "42")))
        assertEquals(Long.MIN_VALUE, d48_toLongOrMin(f(false, -1, "25")))
        assertEquals(1L, d48_toLongOrMin(f(false, -2, "100")))
        assertEquals(Long.MIN_VALUE, d48_toLongOrMin(f(true, 0, "9223372036854775808")))   // -2^63 itself
    }
}
