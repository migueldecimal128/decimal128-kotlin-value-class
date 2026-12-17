// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_QNAN0
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.primitive.verify
import kotlin.math.floor
import kotlin.math.ln

// The wide-precision kernel: binary floating point of 6, then 12, 64-bit words
// (WidePrecisionArithmetic), for the results the fixed-point paths cannot decide. Slow,
// simple and right: a port of decimal128-c e8ef54e's WidePrecisionKernel.c and
// WidePrecisionKernelBody.h, ported from decimal128-c-libbid 648b420 (src/bid_wide.c,
// src/bid_wide_impl.h), which checks it against a 20,000-bit oracle: exp, ln, the rounding
// test and the hyperbolic functions; its trig functions follow with their own step.
// Each operation is right to a few last bits; WIDE_SAFE leaves 80 bits for all of them.

/** The hyperbolic functions (the C's WideHyperbolic). */
internal const val WIDE_SINH: Int = 0
internal const val WIDE_COSH: Int = 1
internal const val WIDE_TANH: Int = 2
internal const val WIDE_ASINH: Int = 3
internal const val WIDE_ACOSH: Int = 4
internal const val WIDE_ATANH: Int = 5

// Constants of the wide-precision kernel, 12 words, least significant first, the top bit of
// the last word set: decimal128-c-libbid 648b420 src/bid_wide_tables.h (make_wide_tables.py),
// by way of decimal128-c's WidePrecisionTables.h.

// ln 2, 768 fraction bits
internal val WIDE_LN2: LongArray = longArrayOf(
    0x256fa0ec7657f74buL.toLong(), 0xb9ea9bc3b136603buL.toLong(), 0x1acbda11317c387euL.toLong(),
    0x3e96ca16224ae8c5uL.toLong(), 0x27573b291169b825uL.toLong(), 0xed2eae35c1382144uL.toLong(),
    0x559552fb4afa1b10uL.toLong(), 0xe7b876206debac98uL.toLong(), 0x8a0d175b8baafa2buL.toLong(),
    0x40f343267298b62duL.toLong(), 0xc9e3b39803f2f6afuL.toLong(), 0xb17217f7d1cf79abuL.toLong(),
)

/** The kernel at one word count, 6 or 12 (the C's WidePrecisionKernelBody.h for one BN). */
private class WidePrecisionKernel(val bn: Int) {
    private val a = if (bn == 6) WIDE6 else WIDE12
    private val wideSafe = 64 * bn - 80

    fun exp(x: WideFloat): WideFloat { // |x| below 2^20
        if (a.isZero(x) || (x.e < -64 * bn)) {
            return a.add(a.of(1), x)
        }
        val k = floor(a.toDouble(if (x.e < -900) a.of(0) else x) * 1.4426950408889634 + 0.5).toInt()
        var r = a.sub(x, a.scale(a.mulw(a.load(WIDE_LN2, 0), (if (k < 0) -k else k).toLong()), 0))
        if (k < 0) {
            r = a.add(x, a.mulw(a.load(WIDE_LN2, 0), (-k).toLong()))
        }
        r = WideFloat(r.w, r.e - 12, r.neg)
        var s = a.of(1)
        for (n in 64 * bn / 12 downTo 1) {
            s = a.add(a.of(1), a.divw(a.mul(s, r), n.toLong()))
        }
        for (i in 0 until 12) {
            s = a.mul(s, s)
        }
        return a.scale(s, k)
    }

    fun ln(x0: WideFloat): WideFloat { // x > 0
        var k = x0.e
        var x = WideFloat(x0.w, 0, x0.neg)
        if (a.toDouble(x) < 0.7) {
            x = WideFloat(x.w, 1, x.neg)
            k--
        }
        val y = a.ofDouble(ln(a.toDouble(x)))
        val t = a.sub(a.mul(x, exp(a.negate(y))), a.of(1))
        var s = a.of(0)
        if (!a.isZero(t)) {
            for (n in 64 * bn / -t.e + 2 downTo 1) {
                s = a.sub(a.divw(a.of(1), n.toLong()), a.mul(t, s))
            }
            s = a.mul(s, t)
        }
        val l0 = a.mulw(a.load(WIDE_LN2, 0), (if (k < 0) -k else k).toLong())
        val l = WideFloat(l0.w, l0.e, k < 0)
        // Near 1, where they would cancel, k is 0.
        return a.add(l, a.add(y, s))
    }

    /**
     * Rounds v, whose error is below 2^(v.e - safe). null when undecided; 12 words take the
     * result as it is.
     */
    fun round(v0: WideFloat, safe: Int, rounding: Int, ctxnull: Context?): Decimal128? {
        if (a.isZero(v0) || ((safe < 130) && (bn != 12))) {
            return null
        }
        val neg = v0.neg
        val v = WideFloat(v0.w, v0.e, false)
        var d = floor((v.e.toDouble() - 1) * 0.30102999566398120).toInt()
        val t33Lo = fixedPowerOfTenLow(33)
        val t33Hi = fixedPowerOfTenHigh(33)
        val t34Lo = fixedPowerOfTenLow(34)
        val t34Hi = fixedPowerOfTenHigh(34)
        for (tries in 0 until 4) {
            val y = a.pow10(v, 33 - d)
            if ((y.e < 100) || (y.e > 127)) {
                return null // y is near 10^33 to 10^34
            }
            // the value is y.w / 2^(64 bn - y.e): the integer, and the 256 bits below it
            val o = LongArray(6)
            wordsShiftRight(o, 6, y.w, bn, if (64 * bn - y.e - 256 < 0) 0 else 64 * bn - y.e - 256)
            val zLo = o[4]
            val zHi = o[5]
            if (!isBelow128(zLo, zHi, t34Lo, t34Hi)) {
                d++
                continue
            }
            if (isBelow128(zLo, zHi, t33Lo, t33Hi)) {
                d--
                continue
            }
            val f = longArrayOf(
                o[0] shl 1, (o[1] shl 1) or (o[0] ushr 63), (o[2] shl 1) or (o[1] ushr 63),
                (o[3] shl 1) or (o[2] ushr 63),
            )
            var window = safe - y.e
            if (window > 250) {
                window = 250
            }
            var all0 = 0L
            var all1 = -1L
            var left = window - 1
            var i = 3
            while ((left > 0) && (i >= 0)) {
                val mask = if (left >= 64) -1L else (-1L ushr left).inv()
                all0 = all0 or (f[i] and mask)
                all1 = all1 and (f[i] or mask.inv())
                left -= 64
                i--
            }
            if (((window < 8) || (all0 == 0L) || (all1 == -1L)) && (bn != 12)) {
                return null
            }
            val residue = if (o[3] < 0) RESIDUE_GT_HALF else RESIDUE_LT_HALF
            return finalize_128_ctxnull(neg, d - 33, fromLoHi_128_64x64(zLo, zHi), residue, rounding, ctxnull)
        }
        return null
    }

    /** |x| = c 10^q, below 10^5 for sinh and cosh. */
    fun hyperbolic(fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?): Decimal128? {
        val x = a.pow10(a.of128(cLo, cHi), q)
        val one = a.of(1)
        var v: WideFloat
        var safe = wideSafe
        if ((fn == WIDE_SINH) || (fn == WIDE_COSH) || (fn == WIDE_TANH)) {
            val e = exp(x)
            val i = a.inv(e)
            val sum = a.add(e, i)
            val diff = a.sub(e, i)
            if (fn != WIDE_COSH) {
                safe -= e.e - diff.e // for a small x
            }
            v = if (fn == WIDE_TANH) a.div(diff, sum) else a.scale(if (fn == WIDE_SINH) diff else sum, -1)
        } else {
            // |x - 1| exactly, for x near 1
            val unitLo = if ((q <= 0) && (q >= -34)) fixedPowerOfTenLow(-q) else 0L
            val unitHi = if ((q <= 0) && (q >= -34)) fixedPowerOfTenHigh(-q) else 0L
            var less = if ((unitLo or unitHi) != 0L) {
                if (isBelow128(unitLo, unitHi, cLo, cHi)) {
                    a.pow10(a.of128(cLo - unitLo, cHi - unitHi - (if (unsignedLT(cLo, unitLo)) 1L else 0L)), q)
                } else {
                    a.pow10(a.of128(unitLo - cLo, unitHi - cHi - (if (unsignedLT(unitLo, cLo)) 1L else 0L)), q)
                }
            } else {
                a.sub(x, one)
            }
            less = WideFloat(less.w, less.e, false)
            if (fn == WIDE_ATANH) {
                v = a.scale(ln(a.div(a.add(one, x), less)), -1)
            } else {
                val sq = if (fn == WIDE_ACOSH) a.mul(less, a.add(x, one)) else a.add(a.mul(x, x), one)
                v = ln(a.add(x, a.sqrt(sq)))
            }
            if (v.e < 0) {
                safe += v.e - 1 // the logarithm of a value near 1
            }
        }
        v = WideFloat(v.w, v.e, neg)
        return round(v, safe, rounding, ctxnull)
    }
}

private val WIDE_KERNEL6 = WidePrecisionKernel(6)
private val WIDE_KERNEL12 = WidePrecisionKernel(12)

/**
 * fn of x = (-1)^neg c 10^q, c = (cHi:cLo), correctly rounded, with every flag. |x| below 10^5
 * for sinh and cosh; not 0, and inside the domain (acosh: x > 1; atanh: |x| < 1); not an exact
 * result (the C's widePrecisionHyperbolic).
 */
internal fun widePrecisionHyperbolic(
    fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    WIDE_KERNEL6.hyperbolic(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    WIDE_KERNEL12.hyperbolic(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    verify("12 words round every result") { false }
    return D128_QNAN0
}
