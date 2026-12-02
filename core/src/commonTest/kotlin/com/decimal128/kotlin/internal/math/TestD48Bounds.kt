// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.bigint.BigInt
import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.D48
import com.decimal128.kotlin.internal.core.d128_parse
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d48_multiply
import com.decimal128.kotlin.internal.core.d48_qExp
import com.decimal128.kotlin.internal.core.d48_sciExp
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.d48_toLongOrMin
import com.decimal128.kotlin.internal.core.loadResourcesFileAsString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// D48 kernel error bounds (D48KotlinWorkOrder.md Phase 3, K-11; Java
// TestD48Bounds.java, Swift TestD48Bounds.swift): for every
// resources/d48/transc_truth.txt line (130-digit truth from Python decimal), the
// error of the D48 kernel value in units of its last digit. Each per-function
// count and maximum must equal the other ports' (exp 400 / 42, exp10 378 / 41, ln
// 400 / 93, log10 400 / 42, pow 400 / 3,764), and every value must be under the
// bound the boundary test assumes (10^4; pow 10^4 + 1000·|u|). Runs on the D48
// kernels directly, so it needs no switch.
class TestD48Bounds {

    private class Big(val neg: Boolean, val c: BigInt, val q: Int)

    private fun parseBig(tok: String): Big {
        val neg = tok.startsWith("-")
        val body = if (neg) tok.substring(1) else tok
        val e = body.indexOf('E')
        return Big(neg, BigInt.from(body.substring(0, e)), body.substring(e + 1).toInt())
    }

    private fun coeff(z: D48): BigInt =
        (BigInt.from(z.coeffDw2.toULong()) shl 128) + (BigInt.from(z.coeffDw1.toULong()) shl 64) +
            BigInt.from(z.coeffDw0.toULong())

    private val huge = BigInt.ONE shl 1000

    // |R − truth| in units of R's last digit (rounded up), R = coeff·10^qExp; a
    // huge sentinel on a sign mismatch or an absurd exponent spread.
    private fun unitsOff(neg: Boolean, c: BigInt, qExp: Int, t: Big): BigInt {
        if (neg != t.neg) {
            return huge
        }
        val m = minOf(qExp, t.q)
        if ((qExp - m > 250) || (t.q - m > 250)) {
            return huge
        }
        val a = c * BigInt.TEN.pow(qExp - m)
        val b = t.c * BigInt.TEN.pow(t.q - m)
        val diff = (a - b).abs()
        val unit = BigInt.TEN.pow(qExp - m)
        return (diff + unit - BigInt.ONE) / unit
    }

    // The other ports' count and maximum per function on the same vectors (Zig,
    // Swift, C, Rust, Go, Java).
    private val ports: Map<String, IntArray> = mapOf(
        "exp" to intArrayOf(400, 42), "exp10" to intArrayOf(378, 41), "ln" to intArrayOf(400, 93),
        "log10" to intArrayOf(400, 42), "pow" to intArrayOf(400, 3764)
    )

    @Test
    fun kernelErrorsAtOrBelowZigMaxima() {
        val text = loadResourcesFileAsString("d48/transc_truth.txt")
        assertNotNull(text, "resources/d48/transc_truth.txt not found")
        val n = HashMap<String, Int>()
        val maxErr = HashMap<String, BigInt>()
        var over = 0
        val bound = BigInt.from(10_000)
        for (raw in text.split("\n")) {
            val line = raw.trimEnd('\r')
            if (line.isEmpty() || line.startsWith("#")) {
                continue
            }
            val tok = line.split(" ")
            val fn = tok[0]
            val x: Decimal128 = d128_parse(tok[1])!!
            var y: Decimal128? = null
            var arrow = 2
            if (tok[2] != "->") {
                y = d128_parse(tok[2])!!
                arrow = 3
            }
            val truth = parseBig(tok[arrow + 1])
            val x48 = d48_fromD128(x, d128_signFlag(x))

            val err: BigInt
            var limit = bound
            when (fn) {
                "exp" -> {
                    if (d128_sciExp(x) >= 6) {
                        continue
                    }
                    val s = expScaled_d48(x)
                    err = unitsOff(false, coeff(s.z), d48_qExp(s.z) + s.n, truth)
                }
                "exp10" -> {
                    if (d48_toLongOrMin(x48) != Long.MIN_VALUE) {
                        continue // exact integer power
                    }
                    val s = exp10Scaled_d48(x48)
                    err = unitsOff(false, coeff(s.z), d48_qExp(s.z) + s.n, truth)
                }
                "ln", "log10" -> {
                    val r = d48_logMagnitude(x48, fn == "log10")
                    err = unitsOff(d48_signFlag(r), coeff(r), d48_qExp(r), truth)
                }
                "pow" -> {
                    val yy = y!!
                    val u = d48_multiply(d48_fromD128(yy, d128_signFlag(yy)), d48_logMagnitude(x48, true))
                    if (d48_toLongOrMin(u) != Long.MIN_VALUE) {
                        continue
                    }
                    val s = exp10Scaled_d48(u)
                    err = unitsOff(false, coeff(s.z), d48_qExp(s.z) + s.n, truth)
                    limit = bound + BigInt.from(1000) * BigInt.TEN.pow(maxOf(0, d48_sciExp(u) + 1))
                }
                else -> throw AssertionError("unknown fn $fn")
            }
            n[fn] = (n[fn] ?: 0) + 1
            if (err > (maxErr[fn] ?: BigInt.ZERO)) {
                maxErr[fn] = err
            }
            if (err > limit) {
                over += 1
            }
        }
        for (fn in listOf("exp", "exp10", "ln", "log10", "pow")) {
            val m = maxErr[fn] ?: BigInt.ZERO
            val want = ports.getValue(fn)
            println("BOUNDS $fn: n=${n[fn] ?: 0} D48 max $m units (ports: n=${want[0]} max ${want[1]})")
            assertEquals(want[0], n[fn] ?: 0, "$fn vector count")
            assertEquals(want[1].toString(), m.toString(), "$fn maximum error")
        }
        assertEquals(0, over, "$over kernel values outside the boundary-test bound")
    }
}
