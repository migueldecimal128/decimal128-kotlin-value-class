// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.D128_QNAN0
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.primitive.verify
import kotlin.math.floor
import kotlin.math.ln

// The base-2 float kernel: Base2Float384, then Base2Float768 (Base2FloatArithmetic), for the
// results the fixed-point paths cannot decide. Slow, simple and right: a port of decimal128-c
// e8ef54e's Base2FloatKernel.c and Base2FloatKernelBody.h, ported from decimal128-c-libbid 648b420
// (src/bid_wide.c, src/bid_wide_impl.h), which checks it against a 20,000-bit oracle: exp, ln, the
// rounding test, the hyperbolic functions, its trig functions and its inverse trig functions
// (angle), to which the half-revolution forms are added (decimal128-c 853412f).
// Each operation is right to a few last bits; base2FloatSafeBitCount leaves 80 bits for all of
// them.

/** The hyperbolic functions (the C's HyperbolicFunction). */
internal const val HYPERBOLIC_FUNCTION_SINH: Int = 0
internal const val HYPERBOLIC_FUNCTION_COSH: Int = 1
internal const val HYPERBOLIC_FUNCTION_TANH: Int = 2
internal const val HYPERBOLIC_FUNCTION_ASINH: Int = 3
internal const val HYPERBOLIC_FUNCTION_ACOSH: Int = 4
internal const val HYPERBOLIC_FUNCTION_ATANH: Int = 5

/**
 * The half-revolution kernels: sin, cos, tan and cot of pi g, for g in (0, 1/4] after the exact
 * reduction of D128TrigPi (the C's TrigPiFunction).
 */
internal const val TRIG_PI_FUNCTION_SIN: Int = 0
internal const val TRIG_PI_FUNCTION_COS: Int = 1
internal const val TRIG_PI_FUNCTION_TAN: Int = 2
internal const val TRIG_PI_FUNCTION_COT: Int = 3

/** sin, cos and tan (the C's TrigFunction). */
internal const val TRIG_FUNCTION_SIN: Int = 0
internal const val TRIG_FUNCTION_COS: Int = 1
internal const val TRIG_FUNCTION_TAN: Int = 2

/** The inverse functions of base2FloatAngle (the C's ArcFunction). */
internal const val ARC_FUNCTION_ATAN2: Int = 0
internal const val ARC_FUNCTION_ASIN: Int = 1
internal const val ARC_FUNCTION_ACOS: Int = 2

// Constants of the base-2 float kernel, 12 words, least significant first, the top bit of
// the last word set: decimal128-c-libbid 648b420 src/bid_wide_tables.h (make_wide_tables.py),
// by way of decimal128-c's Base2FloatTables.h.

// ln 2, 768 fraction bits
internal val BASE2_FLOAT_LN2: LongArray = longArrayOf(
    0x256fa0ec7657f74buL.toLong(), 0xb9ea9bc3b136603buL.toLong(), 0x1acbda11317c387euL.toLong(),
    0x3e96ca16224ae8c5uL.toLong(), 0x27573b291169b825uL.toLong(), 0xed2eae35c1382144uL.toLong(),
    0x559552fb4afa1b10uL.toLong(), 0xe7b876206debac98uL.toLong(), 0x8a0d175b8baafa2buL.toLong(),
    0x40f343267298b62duL.toLong(), 0xc9e3b39803f2f6afuL.toLong(), 0xb17217f7d1cf79abuL.toLong(),
)

/** The bits of a bn-word result that are right: 80 are left for the error of the operations. */
private fun base2FloatSafeBitCount(bn: Int): Int {
    return 64 * bn - 80
}

/** The kernel at one word count, 6 or 12 (the C's Base2FloatKernelBody.h for one BN). */
private class Base2FloatKernel(val bn: Int) {
    private val a = if (bn == 6) BASE2_FLOAT_384 else BASE2_FLOAT_768

    fun exp(x: Base2Float): Base2Float { // |x| below 2^20
        if (a.isZero(x) || (x.e < -64 * bn)) {
            return a.add(a.of(1), x)
        }
        val k = floor(a.toDouble(if (x.e < -900) a.of(0) else x) * 1.4426950408889634 + 0.5).toInt()
        var r = a.sub(x, a.scale(a.mulw(a.load(BASE2_FLOAT_LN2, 0), (if (k < 0) -k else k).toLong()), 0))
        if (k < 0) {
            r = a.add(x, a.mulw(a.load(BASE2_FLOAT_LN2, 0), (-k).toLong()))
        }
        r = Base2Float(r.w, r.e - 12, r.neg)
        var s = a.of(1)
        for (n in 64 * bn / 12 downTo 1) {
            s = a.add(a.of(1), a.divw(a.mul(s, r), n.toLong()))
        }
        for (i in 0 until 12) {
            s = a.sqr(s)
        }
        return a.scale(s, k)
    }

    fun ln(x0: Base2Float): Base2Float { // x > 0
        var k = x0.e
        var x = Base2Float(x0.w, 0, x0.neg)
        if (a.toDouble(x) < 0.7) {
            x = Base2Float(x.w, 1, x.neg)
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
        val l0 = a.mulw(a.load(BASE2_FLOAT_LN2, 0), (if (k < 0) -k else k).toLong())
        val l = Base2Float(l0.w, l0.e, k < 0)
        // Near 1, where they would cancel, k is 0.
        return a.add(l, a.add(y, s))
    }

    /**
     * Rounds v, whose error is below 2^(v.e - safe). null when undecided; 12 words take the
     * result as it is.
     */
    fun round(v0: Base2Float, safe: Int, rounding: Int, ctxnull: Context?): Decimal128? {
        if (a.isZero(v0) || ((safe < 130) && (bn != 12))) {
            return null
        }
        val neg = v0.neg
        val v = Base2Float(v0.w, v0.e, false)
        var d = floor((v.e.toDouble() - 1) * 0.30102999566398120).toInt()
        val t33Lo = powerOfTen128Lo(33)
        val t33Hi = powerOfTen128Hi(33)
        val t34Lo = powerOfTen128Lo(34)
        val t34Hi = powerOfTen128Hi(34)
        for (tries in 0 until 4) {
            val y = a.pow10(v, 33 - d)
            if ((y.e < 100) || (y.e > 127)) {
                return null // y is near 10^33 to 10^34
            }
            // the value is y.w / 2^(64 bn - y.e): the integer, and the 256 bits below it
            val o = LongArray(6)
            shr_u64Array(o, 6, y.w, bn, if (64 * bn - y.e - 256 < 0) 0 else 64 * bn - y.e - 256)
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
        var v: Base2Float
        var safe = base2FloatSafeBitCount(bn)
        if ((fn == HYPERBOLIC_FUNCTION_SINH) || (fn == HYPERBOLIC_FUNCTION_COSH) || (fn == HYPERBOLIC_FUNCTION_TANH)) {
            val e = exp(x)
            val i = a.inv(e)
            val sum = a.add(e, i)
            val diff = a.sub(e, i)
            if (fn != HYPERBOLIC_FUNCTION_COSH) {
                safe -= e.e - diff.e // for a small x
            }
            v = if (fn == HYPERBOLIC_FUNCTION_TANH) a.div(diff, sum) else a.scale(if (fn == HYPERBOLIC_FUNCTION_SINH) diff else sum, -1)
        } else {
            // |x - 1| exactly, for x near 1
            val unitLo = if ((q <= 0) && (q >= -34)) powerOfTen128Lo(-q) else 0L
            val unitHi = if ((q <= 0) && (q >= -34)) powerOfTen128Hi(-q) else 0L
            var less = if ((unitLo or unitHi) != 0L) {
                if (isBelow128(unitLo, unitHi, cLo, cHi)) {
                    a.pow10(a.of128(cLo - unitLo, cHi - unitHi - (if (unsignedLT(cLo, unitLo)) 1L else 0L)), q)
                } else {
                    a.pow10(a.of128(unitLo - cLo, unitHi - cHi - (if (unsignedLT(unitLo, cLo)) 1L else 0L)), q)
                }
            } else {
                a.sub(x, one)
            }
            less = Base2Float(less.w, less.e, false)
            if (fn == HYPERBOLIC_FUNCTION_ATANH) {
                v = a.scale(ln(a.div(a.add(one, x), less)), -1)
            } else {
                val sq = if (fn == HYPERBOLIC_FUNCTION_ACOSH) a.mul(less, a.add(x, one)) else a.add(a.sqr(x), one)
                v = ln(a.add(x, a.sqrt(sq)))
            }
            if (v.e < 0) {
                safe += v.e - 1 // the logarithm of a value near 1
            }
        }
        v = Base2Float(v.w, v.e, neg)
        return round(v, safe, rounding, ctxnull)
    }

    /** sin a, for 0 <= a <= pi/2 */
    fun sin(x: Base2Float): Base2Float {
        val q = a.sqr(x)
        var s = a.of(1)
        for (n in 12 * bn + 12 downTo 1) {
            s = a.sub(a.of(1), a.divw(a.mul(q, s), (2 * n * (2 * n + 1)).toLong()))
        }
        return a.mul(x, s)
    }

    /** fn of pi g, g = n 10^-k / 2^a in (0, 1/4]: sin pi g, and cos pi g as sin pi (1/2 - g). */
    fun trigPi(fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, aShift: Int, rounding: Int, ctxnull: Context?): Decimal128? {
        val g = a.scale(a.pow10(a.of128(nLo, nHi), -k), -aShift)
        val pi = a.load(BASE2_FLOAT_PI, 2)
        val sn = sin(a.mul(pi, g))
        var v = sn
        if (fn != TRIG_PI_FUNCTION_SIN) {
            val cs = sin(a.mul(pi, a.sub(a.scale(a.of(1), -1), g)))
            v = if (fn == TRIG_PI_FUNCTION_COS) cs else if (fn == TRIG_PI_FUNCTION_TAN) a.div(sn, cs) else a.div(cs, sn)
        }
        v = Base2Float(v.w, v.e, neg)
        return round(v, base2FloatSafeBitCount(bn), rounding, ctxnull)
    }

    /**
     * x / pi, plus 1/2 if asked, is k + f: f's distance to the nearest integer, whether k is odd,
     * whether f is above 1/2, and 1/2 less that distance. |x| = c 10^q at least 10^-21. The 7
     * words beyond bn cover 126 bits that a distance can lose, 70 for a small x, and c's 113.
     */
    fun turns(cLo: Long, cHi: Long, q0: Int, plusHalf: Boolean): Base2FloatTurns {
        var q = q0
        val w = LongArray(BASE2_FLOAT_INV_PI_WORDS + 2)
        val cw = longArrayOf(cLo, cHi)
        val n = bn + 7 + (if (q > 0) q * 10 / 192 + 1 else 0) // log2(10) / 64 is below 10 / 192
        mul_u64Array(w, 0, BASE2_FLOAT_INV_PI.copyOfRange(BASE2_FLOAT_INV_PI_WORDS - n, BASE2_FLOAT_INV_PI_WORDS), n, cw, 2)
        while (q < 0) {
            val k = if (q > -19) -q else 19
            val t = powerOfTen128Lo(k)
            var r = 0L
            for (i in n + 1 downTo 0) {
                val qi = udiv128Pow10(r, w[i], k)
                r = w[i] - qi * t
                w[i] = qi
            }
            if (q > -19) {
                break
            }
            q += 19
        }
        while (q > 0) { // only the lowest word of the integer is kept
            val t = powerOfTen128Lo(if (q < 19) q else 19)
            var carry = 0L
            for (i in 0..n) {
                val lo = w[i] * t
                val hi = umulHi_64_64x64(w[i], t)
                val sum = lo + carry
                w[i] = sum
                carry = hi + (if (unsignedLT(sum, lo)) 1L else 0L)
            }
            q -= 19
        }
        if (plusHalf) {
            val s = w[n - 1] + Long.MIN_VALUE
            w[n] += if (unsignedLT(s, w[n - 1])) 1L else 0L
            w[n - 1] = s
        }
        val odd = (w[n] and 1L) != 0L
        val above = w[n - 1] < 0L
        if (above) {
            neg_u64Array(w, n)
        }
        val d = a.norm(w, n, 0, false)
        neg_u64Array(w, n)
        w[n - 1] = w[n - 1] xor Long.MIN_VALUE
        return Base2FloatTurns(d, odd, above, a.norm(w, n, 0, false))
    }

    /** sin, cos or tan of x = (-1)^xneg c 10^q: decimal128-c-libbid's trig. */
    fun trig(fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?): Decimal128? {
        val pi = a.load(BASE2_FLOAT_PI, 2)
        val t = turns(cLo, cHi, q, fn == TRIG_FUNCTION_COS)
        var v = sin(a.mul(pi, t.distance))
        if (fn == TRIG_FUNCTION_TAN) {
            v = a.div(v, sin(a.mul(pi, t.toHalf)))
        }
        val neg = if (fn == TRIG_FUNCTION_SIN) (xneg != t.odd) else if (fn == TRIG_FUNCTION_COS) t.odd else (xneg != t.above)
        v = Base2Float(v.w, v.e, neg)
        return round(v, base2FloatSafeBitCount(bn), rounding, ctxnull)
    }

    /**
     * atan t, for 0 <= t <= 1: y + atan((t cos y - sin y) / (cos y + t sin y)), y = atan t in
     * double. A t below 2^-64 bn is its own arctangent to more than bn words (atan t = t - t^3/3
     * + ...).
     */
    fun atan(t0: Base2Float): Base2Float {
        var t = t0
        if (a.isZero(t) || (t.e < -64 * bn)) {
            return t
        }
        val y = a.ofDouble(kotlin.math.atan(a.toDouble(t)))
        if (!a.isZero(y)) {
            val sn = sin(y)
            val cs = sin(a.sub(a.load(BASE2_FLOAT_PI, 1), y))
            t = a.div(a.sub(a.mul(t, cs), sn), a.add(cs, a.mul(t, sn)))
        }
        if (a.isZero(t)) {
            return y
        }
        val q = a.sqr(t)
        var s = a.of(0) // t is below 2^-45
        for (n in 64 * bn / (-2 * t.e) + 2 downTo 0) {
            s = a.sub(a.divw(a.of(1), (2 * n + 1).toLong()), a.mul(q, s))
        }
        return a.add(y, a.mul(t, s))
    }

    /**
     * The angle of the point (xc 10^xq, yc 10^yq), or of (-xc 10^xq, yc 10^yq) if left, in
     * radians, or divided by pi if pi. Not both are 0. For asin and acos, where one of them is at
     * most 1 (the other's c and q are not used), the other is the root of 1 less its square, which
     * is exact for an argument near 1.
     */
    fun angle(
        fn: Int, pi: Boolean, neg: Boolean, left: Boolean, ycLo: Long, ycHi: Long, yq: Int, xcLo: Long, xcHi: Long,
        xq: Int, rounding: Int, ctxnull: Context?,
    ): Decimal128? {
        var y = a.pow10(a.of128(ycLo, ycHi), yq)
        var x = a.pow10(a.of128(xcLo, xcHi), xq)
        val one = a.of(1)
        if (fn != ARC_FUNCTION_ATAN2) {
            val arg = if (fn == ARC_FUNCTION_ASIN) y else x
            val cLo = if (fn == ARC_FUNCTION_ASIN) ycLo else xcLo
            val cHi = if (fn == ARC_FUNCTION_ASIN) ycHi else xcHi
            val q = if (fn == ARC_FUNCTION_ASIN) yq else xq
            var less = a.sub(one, arg)
            if ((q <= 0) && (q >= -34)) { // exact, near 1
                val tLo = powerOfTen128Lo(-q)
                val tHi = powerOfTen128Hi(-q)
                less = a.pow10(a.of128(tLo - cLo, tHi - cHi - (if (unsignedLT(tLo, cLo)) 1L else 0L)), q)
            }
            val root = a.sqrt(a.mul(less, a.add(one, arg)))
            if (fn == ARC_FUNCTION_ASIN) {
                x = root
            } else {
                y = root
            }
        }
        val d = a.sub(x, y)
        val half = a.load(BASE2_FLOAT_PI, 1)
        var v = if (d.neg) a.sub(half, atan(a.div(x, y))) else atan(a.div(y, x))
        if (left) {
            v = a.sub(a.load(BASE2_FLOAT_PI, 2), v)
        }
        if (pi) {
            v = a.div(v, a.load(BASE2_FLOAT_PI, 2))
        }
        v = Base2Float(v.w, v.e, neg)
        return round(v, base2FloatSafeBitCount(bn), rounding, ctxnull)
    }
}

/** The C's turns' results: the distance, whether k is odd, whether f is above 1/2, and 1/2 less the distance. */
private class Base2FloatTurns(val distance: Base2Float, val odd: Boolean, val above: Boolean, val toHalf: Base2Float)

private val BASE2_FLOAT_KERNEL_384 = Base2FloatKernel(6)
private val BASE2_FLOAT_KERNEL_768 = Base2FloatKernel(12)

/**
 * fn of x = (-1)^neg c 10^q, c = (cHi:cLo), correctly rounded, with every flag. |x| below 10^5
 * for sinh and cosh; not 0, and inside the domain (acosh: x > 1; atanh: |x| < 1); not an exact
 * result (the C's base2FloatHyperbolic).
 */
internal fun base2FloatHyperbolic(
    fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    BASE2_FLOAT_KERNEL_384.hyperbolic(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    BASE2_FLOAT_KERNEL_768.hyperbolic(fn, neg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    verify("12 words round every result") { false }
    return D128_QNAN0
}

/**
 * fn of pi g, g = n 10^-k / 2^a (n = (nHi:nLo) nonzero, k at least 1, a 0 or 1) in (0, 1/4], with
 * the sign neg, correctly rounded, with every flag. Never an exact result (D128TrigPi takes
 * those), and for cos, g at least 10^-18 (D128TrigPi nudges 1 below that) (the C's
 * base2FloatTrigPi).
 */
internal fun base2FloatTrigPi(
    fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, a: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    BASE2_FLOAT_KERNEL_384.trigPi(fn, neg, nLo, nHi, k, a, rounding, ctxnull)?.let { return it }
    BASE2_FLOAT_KERNEL_768.trigPi(fn, neg, nLo, nHi, k, a, rounding, ctxnull)?.let { return it }
    verify("12 words round every result") { false }
    return D128_QNAN0
}

/**
 * sin, cos or tan of x = (-1)^xneg c 10^q, c nonzero and |x| at least 10^-21, correctly rounded,
 * with every flag (the C's base2FloatTrig).
 */
internal fun base2FloatTrig(
    fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    BASE2_FLOAT_KERNEL_384.trig(fn, xneg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    BASE2_FLOAT_KERNEL_768.trig(fn, xneg, cLo, cHi, q, rounding, ctxnull)?.let { return it }
    verify("12 words round every result") { false }
    return D128_QNAN0
}

/**
 * The angle of the point (x, y), x = (-1)^left xc 10^xq and y = yc 10^yq, in radians, or in
 * half-revolutions if pi, with the sign neg, correctly rounded, with every flag: atan2 (atan is
 * atan2(y, 1)); for asin, y = c 10^q is the argument and x the root of 1 - y^2; for acos, x is
 * |argument| and y the root of 1 - x^2. Not both of x and y are 0; asin and acos of an argument
 * below 1 in magnitude; never an exact result (the C's base2FloatAngle).
 */
internal fun base2FloatAngle(
    fn: Int, pi: Boolean, neg: Boolean, left: Boolean, ycLo: Long, ycHi: Long, yq: Int, xcLo: Long, xcHi: Long,
    xq: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    BASE2_FLOAT_KERNEL_384.angle(fn, pi, neg, left, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)?.let { return it }
    BASE2_FLOAT_KERNEL_768.angle(fn, pi, neg, left, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)?.let { return it }
    verify("12 words round every result") { false }
    return D128_QNAN0
}
