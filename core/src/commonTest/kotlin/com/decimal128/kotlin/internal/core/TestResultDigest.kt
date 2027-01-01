// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
// Result digests (PortParityCheckWorkOrder.md, check C1). Every core computes
// the digests in resources/rosetta/digests.tsv from the same generated inputs:
// a hash of the BID128 result and the exception flags of every call. A
// difference in any result, in any port, changes the digest. The generator,
// operands and hash are specified in resources/rosetta/digests.md.
//
// Lines whose digest is "-" are computed and printed, for recording. (Kotlin
// common code has no environment access, so PARITY_DIGEST_RECORD is not read
// here; set a line's digest to "-" to record it.)

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.interchange.d128_to_bid128
import com.decimal128.kotlin.internal.math.d128_compound_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_exp10_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_exp10m1_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_exp2_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_exp2m1_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_log2_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_rSqrt_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_powr_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_hypot_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_sinh_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_cosh_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_tanh_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_asinh_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_acosh_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_atanh_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_sin_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_cos_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_tan_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_asin_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_acos_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_atan_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_sinPi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_cosPi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_tanPi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_asinPi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_acosPi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_atanPi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_atan2_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_atan2Pi_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_exp_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_expm1_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_log_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_logp1_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_log10_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_log10p1_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_log2p1_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_pow_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_pown_rnd_ctxnull
import com.decimal128.kotlin.internal.math.d128_rootn_rnd_ctxnull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// SplitMix64, as in digests.md.
private class DigestRng(var state: Long)

// The SplitMix64 output function.
private fun digestMix(zIn: Long): Long {
    var z = zIn
    z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xBF58476D1CE4E5B9
    z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94D049BB133111EB
    return z xor (z ushr 31)
}

private fun digestNext(rng: DigestRng): Long {
    rng.state += -0x61c8864680b583ebL // 0x9E3779B97F4A7C15
    return digestMix(rng.state)
}

private fun digestBelow(rng: DigestRng, m: Long): Int {
    return (digestNext(rng).toULong() % m.toULong()).toInt()
}

// A decimal operand string (digests.md, "Operands").
private fun digestDecimalString(rng: DigestRng): String {
    val c = digestBelow(rng, 16)
    if (c == 0) {
        val k = digestBelow(rng, 6)
        if (k == 0) {
            return "NaN"
        }
        if (k == 1) {
            return "-NaN"
        }
        if (k == 2) {
            return "sNaN"
        }
        if (k == 3) {
            return "Inf"
        }
        if (k == 4) {
            return "-Inf"
        }
        val s = digestBelow(rng, 2)
        val e = digestBelow(rng, 41) - 20
        return (if (s == 1) "-" else "") + "0E" + e
    }
    val s = digestBelow(rng, 2)
    val n = 1 + digestBelow(rng, 34)
    val b = StringBuilder()
    if (s == 1) {
        b.append('-')
    }
    var i = 0
    while (i < n) {
        b.append('0' + digestBelow(rng, 10))
        i += 1
    }
    var q: Int
    if (c <= 2) {
        q = digestBelow(rng, 12288) - 6176
    } else {
        val e = digestBelow(rng, 41) - 20
        q = e - (n - 1)
    }
    b.append('E').append(q)
    return b.toString()
}

private fun digestDecimal(rng: DigestRng): Decimal128 {
    val text = digestDecimalString(rng)
    val x = d128_parse(text)
    assertNotNull(x, "digest operand did not parse: $text")
    return x
}

// An integer operand in [-1000, 1000].
private fun digestInteger(rng: DigestRng): Int {
    return digestBelow(rng, 2001) - 1000
}

// One call of op, drawing its operands in argument order.
private fun digestCall(op: String, rng: DigestRng, mode: Int, ctx: Context): Decimal128 {
    if (op == "sqrt") {
        return d128_sqrt_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "exp") {
        return d128_exp_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "exp10") {
        return d128_exp10_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "expm1") {
        return d128_expm1_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "exp10m1") {
        return d128_exp10m1_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "exp2") {
        return d128_exp2_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "exp2m1") {
        return d128_exp2m1_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "log2") {
        return d128_log2_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "rSqrt") {
        return d128_rSqrt_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "sinh") {
        return d128_sinh_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "cosh") {
        return d128_cosh_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "tanh") {
        return d128_tanh_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "asinh") {
        return d128_asinh_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "acosh") {
        return d128_acosh_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "atanh") {
        return d128_atanh_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "sin") {
        return d128_sin_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "cos") {
        return d128_cos_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "tan") {
        return d128_tan_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "asin") {
        return d128_asin_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "acos") {
        return d128_acos_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "atan") {
        return d128_atan_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "sinPi") {
        return d128_sinPi_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "cosPi") {
        return d128_cosPi_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "tanPi") {
        return d128_tanPi_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "asinPi") {
        return d128_asinPi_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "acosPi") {
        return d128_acosPi_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "atanPi") {
        return d128_atanPi_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "log") {
        return d128_log_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "logp1") {
        return d128_logp1_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "log10") {
        return d128_log10_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "log10p1") {
        return d128_log10p1_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if (op == "log2p1") {
        return d128_log2p1_rnd_ctxnull(digestDecimal(rng), mode, ctx)
    }
    if ((op == "compound") || (op == "pown") || (op == "rootn")) {
        val x = digestDecimal(rng)
        val n = digestInteger(rng)
        if (op == "compound") {
            return d128_compound_rnd_ctxnull(x, n, mode, ctx)
        }
        if (op == "pown") {
            return d128_pown_rnd_ctxnull(x, n, mode, ctx)
        }
        return d128_rootn_rnd_ctxnull(x, n, mode, ctx)
    }
    val x = digestDecimal(rng)
    val y = digestDecimal(rng)
    if (op == "add") {
        return d128_add_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "subtract") {
        return d128_subtract_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "multiply") {
        return d128_multiply_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "divide") {
        return d128_divide_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "pow") {
        return d128_pow_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "powr") {
        return d128_powr_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "hypot") {
        return d128_hypot_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "quantize") {
        return d128_quantize_rnd_ctxnull(x, y, mode, ctx)
    }
    // The first operand drawn is the first argument: atan2(y, x) is called with (x, y) here.
    if (op == "atan2") {
        return d128_atan2_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "atan2Pi") {
        return d128_atan2Pi_rnd_ctxnull(x, y, mode, ctx)
    }
    if (op == "fma") {
        val z = digestDecimal(rng)
        return d128_fma_rnd_ctxnull(x, y, z, mode, ctx)
    }
    throw AssertionError("digests.tsv: unknown op $op")
}

// The digest of one table line (digests.md, "Digest").
private fun digestLine(op: String, mode: Int, count: Int, seed: Long): Long {
    val rng = DigestRng(seed)
    var h = 0L
    var i = 0
    while (i < count) {
        val ctx = Context()
        val r = d128_to_bid128(digestCall(op, rng, mode, ctx))
        val lo = r.dw0
        val hi = r.dw1
        val f = ctx.flags.raw()
        h = digestMix(h xor lo)
        h = digestMix(h xor hi)
        h = digestMix(h xor f)
        i += 1
    }
    return h
}

private fun hex16(v: Long): String {
    return v.toULong().toString(16).padStart(16, '0')
}

class TestResultDigest {

    @Test
    fun resultDigests() {
        val text = loadTestResourceAsString("/digests.tsv")
        assertNotNull(text, "digests.tsv not found")
        var failures = 0
        var checked = 0
        for (line in text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue
            }
            val f = line.split("\t")
            assertEquals(5, f.size, "digests.tsv: bad line $line")
            val got = hex16(digestLine(f[0], f[1].toInt(), f[2].toInt(), f[3].toULong().toLong()))
            if (f[4] == "-") {
                println("${f[0]}\t${f[1]}\t${f[2]}\t${f[3]}\t$got")
                continue
            }
            if (got != f[4]) {
                println("FAIL digest ${f[0]} mode ${f[1]}: expected ${f[4]}, got $got")
                failures += 1
            }
            checked += 1
        }
        assertTrue(checked > 0, "digests.tsv: no recorded digests")
        assertEquals(0, failures, "result_digest: failures")
    }
}
