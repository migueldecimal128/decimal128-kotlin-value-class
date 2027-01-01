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
import kotlin.math.atan
import kotlin.math.ln

// The base-2 float kernel: Base2Float384, then Base2Float768 (Base2FloatArithmetic), for the
// results the fixed-point paths cannot decide. Slow, simple and right: ported from
// decimal128-c-libbid 648b420 (src/bid_wide.c, src/bid_wide_impl.h), which checks it against a
// 20,000-bit oracle: exp, ln, the rounding test, the hyperbolic functions, its trig functions and
// its inverse trig functions (angle), to which the half-revolution forms are added. A port of
// decimal128-c's Base2FloatKernel.c and Base2FloatKernelBody.h.
// Each operation is right to a few last bits; base2FloatSafeBitCount leaves 80 bits for all of
// them.

/** The functions of base2FloatHyperbolic (the C's HyperbolicFunction). */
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

/** The functions of base2FloatTrig (the C's TrigFunction). */
internal const val TRIG_FUNCTION_SIN: Int = 0
internal const val TRIG_FUNCTION_COS: Int = 1
internal const val TRIG_FUNCTION_TAN: Int = 2

/** The functions of base2FloatAngle (the C's ArcFunction). */
internal const val ARC_FUNCTION_ATAN2: Int = 0
internal const val ARC_FUNCTION_ASIN: Int = 1
internal const val ARC_FUNCTION_ACOS: Int = 2

/** The bits of a bn-word result that are right: 80 are left for the error of the operations. */
private fun base2FloatSafeBitCount(bn: Int): Int {
    return 64 * bn - 80
}

/** |a| below 2^20 (the C's exp). */
private fun expBase2Float(a: Base2Float): Base2Float {
    val bn = a.bn
    if (a.isZero() || (a.e < -64 * bn)) {
        return Base2Float.of(bn, 1).add(a)
    }
    val k = floorToInt((if (a.e < -900) Base2Float.of(bn, 0) else a).toDouble() * 1.4426950408889634 + 0.5)
    var r = if (k < 0) {
        a.add(Base2Float.load(bn, BASE2_FLOAT_LN2, 0).mulw(-k.toLong()))
    } else {
        a.sub(Base2Float.load(bn, BASE2_FLOAT_LN2, 0).mulw(k.toLong()).scale(0))
    }
    r = r.withExponent(r.e - 12)
    var s = Base2Float.of(bn, 1)
    for (n in 64 * bn / 12 downTo 1) {
        s = Base2Float.of(bn, 1).add(s.mul(r).divw(n.toLong()))
    }
    for (i in 0 until 12) {
        s = s.sqr()
    }
    return s.scale(k)
}

/** a > 0 (the C's ln). */
private fun lnBase2Float(a0: Base2Float): Base2Float {
    val bn = a0.bn
    var k = a0.e
    var a = a0.withExponent(0)
    if (a.toDouble() < 0.7) {
        a = a.withExponent(1)
        k--
    }
    val y = Base2Float.ofDouble(bn, ln(a.toDouble()))
    val t = a.mul(expBase2Float(y.negate())).sub(Base2Float.of(bn, 1))
    var s = Base2Float.of(bn, 0)
    if (!t.isZero()) {
        for (n in 64 * bn / -t.e + 2 downTo 1) {
            s = Base2Float.of(bn, 1).divw(n.toLong()).sub(t.mul(s))
        }
        s = s.mul(t)
    }
    val l = Base2Float.load(bn, BASE2_FLOAT_LN2, 0).mulw((if (k < 0) -k else k).toLong()).withSign(k < 0)
    // Near 1, where they would cancel, k is 0.
    return l.add(y.add(s))
}

/**
 * Rounds v, whose error is below 2^(v.e - safe). null when undecided; 12 words take the result
 * as it is (the C's round).
 */
private fun roundBase2Float(v0: Base2Float, safe: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val bn = v0.bn
    if (v0.isZero() || ((safe < 130) && (bn != 12))) {
        return null
    }
    val neg = v0.neg
    val v = v0.withSign(false)
    var d = floorToInt((v.e.toDouble() - 1) * 0.30102999566398120)
    val t33Lo = powerOfTen128Lo(33)
    val t33Hi = powerOfTen128Hi(33)
    val t34Lo = powerOfTen128Lo(34)
    val t34Hi = powerOfTen128Hi(34)
    for (tries in 0 until 4) {
        val y = v.pow10(33 - d)
        if ((y.e < 100) || (y.e > 127)) { // y is near 10^33 to 10^34
            return null
        }
        val o = LongArray(bn + 2)
        val a = LongArray(bn + 2)
        for (i in 0 until bn) {
            a[i] = y.w[i]
        }
        // the value is a / 2^(64 BN - y.e): the integer, and the 256 bits below it
        shr_u64Array(o, 6, a, bn, if (64 * bn - y.e - 256 < 0) 0 else 64 * bn - y.e - 256)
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
            o[0] shl 1, (o[1] shl 1) or (o[0] ushr 63), (o[2] shl 1) or (o[1] ushr 63), (o[3] shl 1) or (o[2] ushr 63),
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
        val residue = if (o[3] < 0L) RESIDUE_GT_HALF else RESIDUE_LT_HALF
        return finalize_128_ctxnull(neg, d - 33, fromLoHi_128_64x64(zLo, zHi), residue, rounding, ctxnull)
    }
    return null
}

/** |x| = c 10^q, below 10^5 for sinh and cosh (the C's hyperbolic, at bn words). */
private fun hyperbolicBase2Float(
    bn: Int, fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val x = Base2Float.of128(bn, cLo, cHi).pow10(q)
    val one = Base2Float.of(bn, 1)
    var v: Base2Float
    var safe = base2FloatSafeBitCount(bn)
    if ((fn == HYPERBOLIC_FUNCTION_SINH) || (fn == HYPERBOLIC_FUNCTION_COSH) || (fn == HYPERBOLIC_FUNCTION_TANH)) {
        val e = expBase2Float(x)
        val i = e.inv()
        val sum = e.add(i)
        val diff = e.sub(i)
        if (fn != HYPERBOLIC_FUNCTION_COSH) { // for a small x
            safe -= e.e - diff.e
        }
        v = if (fn == HYPERBOLIC_FUNCTION_TANH) diff.div(sum) else (if (fn == HYPERBOLIC_FUNCTION_SINH) diff else sum).scale(-1)
    } else {
        // |x - 1| exactly, for x near 1
        val unitInRange = (q <= 0) && (q >= -34)
        val unitLo = if (unitInRange) powerOfTen128Lo(-q) else 0L
        val unitHi = if (unitInRange) powerOfTen128Hi(-q) else 0L
        var less = if ((unitLo or unitHi) != 0L) {
            if (isBelow128(unitLo, unitHi, cLo, cHi)) {
                Base2Float.of128(bn, cLo - unitLo, cHi - unitHi - (if (unsignedLT(cLo, unitLo)) 1L else 0L)).pow10(q)
            } else {
                Base2Float.of128(bn, unitLo - cLo, unitHi - cHi - (if (unsignedLT(unitLo, cLo)) 1L else 0L)).pow10(q)
            }
        } else {
            x.sub(one)
        }
        less = less.withSign(false)
        if (fn == HYPERBOLIC_FUNCTION_ATANH) {
            v = lnBase2Float(one.add(x).div(less)).scale(-1)
        } else {
            val sq = if (fn == HYPERBOLIC_FUNCTION_ACOSH) less.mul(x.add(one)) else x.sqr().add(one)
            v = lnBase2Float(x.add(sq.sqrt()))
        }
        if (v.e < 0) { // the logarithm of a value near 1
            safe += v.e - 1
        }
    }
    v = v.withSign(neg)
    return roundBase2Float(v, safe, rounding, ctxnull)
}

/**
 * fn of x = (-1)^neg c 10^q, correctly rounded, with every flag. |x| below 10^5 for sinh and
 * cosh; not 0, and inside the domain (acosh: x > 1; atanh: |x| < 1); not an exact result (the
 * C's base2FloatHyperbolic).
 */
internal fun base2FloatHyperbolic(
    fn: Int, neg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    val r6 = hyperbolicBase2Float(6, fn, neg, cLo, cHi, q, rounding, ctxnull)
    if (r6 != null) {
        return r6
    }
    val r12 = hyperbolicBase2Float(12, fn, neg, cLo, cHi, q, rounding, ctxnull)
    if (r12 != null) {
        return r12
    }
    verify("12 words round every result") { false }
    return D128_QNAN0
}

/** sin a, for 0 <= a <= pi/2 (the C's sin). */
private fun sinBase2Float(a: Base2Float): Base2Float {
    val bn = a.bn
    val q = a.sqr()
    var s = Base2Float.of(bn, 1)
    for (n in 12 * bn + 12 downTo 1) {
        s = Base2Float.of(bn, 1).sub(q.mul(s).divw((2 * n * (2 * n + 1)).toLong()))
    }
    return a.mul(s)
}

/**
 * fn of pi g, g = n 10^-k / 2^a in (0, 1/4]: sin pi g, and cos pi g as sin pi (1/2 - g) (the C's
 * trigPi, at bn words).
 */
private fun trigPiBase2Float(
    bn: Int, fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, a: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val g = Base2Float.of128(bn, nLo, nHi).pow10(-k).scale(-a)
    val pi = Base2Float.load(bn, BASE2_FLOAT_PI, 2)
    val sn = sinBase2Float(pi.mul(g))
    var v = sn
    if (fn != TRIG_PI_FUNCTION_SIN) {
        val cs = sinBase2Float(pi.mul(Base2Float.of(bn, 1).scale(-1).sub(g)))
        v = if (fn == TRIG_PI_FUNCTION_COS) cs else if (fn == TRIG_PI_FUNCTION_TAN) sn.div(cs) else cs.div(sn)
    }
    v = v.withSign(neg)
    return roundBase2Float(v, base2FloatSafeBitCount(bn), rounding, ctxnull)
}

/**
 * The result of turnsBase2Float: the distance d, whether k is odd and f above 1/2, and 1/2 less
 * d.
 */
private class Base2FloatTurns(val d: Base2Float, val odd: Boolean, val above: Boolean, val toHalf: Base2Float)

/**
 * x / pi, plus 1/2 if asked, is k + f. Returns f's distance to the nearest integer, whether k is
 * odd, whether f is above 1/2, and 1/2 less that distance. |x| = c 10^q at least 10^-21. The 7
 * words beyond BN cover 126 bits that a distance can lose, 70 for a small x, and c's 113 (the
 * C's turns, at bn words).
 */
private fun turnsBase2Float(bn: Int, cLo: Long, cHi: Long, q0: Int, plusHalf: Boolean): Base2FloatTurns {
    var q = q0
    val w = LongArray(BASE2_FLOAT_INV_PI_WORDS + 2)
    val n = bn + 7 + (if (q > 0) q * 10 / 192 + 1 else 0) // log2(10) / 64 is below 10 / 192
    mul_u64Array(w, 0, BASE2_FLOAT_INV_PI.copyOfRange(BASE2_FLOAT_INV_PI_WORDS - n, BASE2_FLOAT_INV_PI_WORDS), n, longArrayOf(cLo, cHi), 2)
    while (q < 0) {
        val k = if (q > -19) -q else 19
        val t = powerOfTen128Lo(k)
        var r = 0L
        for (i in n + 1 downTo 0) {
            val wi = w[i]
            val qi = udiv128Pow10(r, wi, k)
            r = wi - qi * t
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
            var hi = umulHi_64_64x64(w[i], t)
            val s = lo + carry
            if (unsignedLT(s, carry)) {
                hi++
            }
            w[i] = s
            carry = hi
        }
        q -= 19
    }
    if (plusHalf) {
        val s = w[n - 1] + Long.MIN_VALUE
        if (unsignedLT(s, w[n - 1])) {
            w[n]++
        }
        w[n - 1] = s
    }
    val odd = (w[n] and 1L) != 0L
    val above = w[n - 1] < 0L
    if (above) {
        neg_u64Array(w, n)
    }
    val d = Base2Float.norm(bn, w, n, 0, false)
    neg_u64Array(w, n)
    w[n - 1] = w[n - 1] xor Long.MIN_VALUE
    val toHalf = Base2Float.norm(bn, w, n, 0, false)
    return Base2FloatTurns(d, odd, above, toHalf)
}

/** sin, cos or tan of x = (-1)^xneg c 10^q: decimal128-c-libbid's trig (the C's trig, at bn words). */
private fun trigBase2Float(
    bn: Int, fn: Int, xneg: Boolean, cLo: Long, cHi: Long, q: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    val pi = Base2Float.load(bn, BASE2_FLOAT_PI, 2)
    val turns = turnsBase2Float(bn, cLo, cHi, q, fn == TRIG_FUNCTION_COS)
    var v = sinBase2Float(pi.mul(turns.d))
    if (fn == TRIG_FUNCTION_TAN) {
        v = v.div(sinBase2Float(pi.mul(turns.toHalf)))
    }
    val neg = if (fn == TRIG_FUNCTION_SIN) (xneg != turns.odd) else if (fn == TRIG_FUNCTION_COS) turns.odd else (xneg != turns.above)
    v = v.withSign(neg)
    return roundBase2Float(v, base2FloatSafeBitCount(bn), rounding, ctxnull)
}

/**
 * atan t, for 0 <= t <= 1: y + atan((t cos y - sin y) / (cos y + t sin y)), y = atan t in double.
 * A t below 2^-64 BN is its own arctangent to more than BN words (atan t = t - t^3/3 + ...) (the
 * C's atan).
 */
private fun atanBase2Float(t0: Base2Float): Base2Float {
    val bn = t0.bn
    var t = t0
    if (t.isZero() || (t.e < -64 * bn)) {
        return t
    }
    val y = Base2Float.ofDouble(bn, atan(t.toDouble()))
    if (!y.isZero()) {
        val sn = sinBase2Float(y)
        val cs = sinBase2Float(Base2Float.load(bn, BASE2_FLOAT_PI, 1).sub(y))
        t = t.mul(cs).sub(sn).div(cs.add(t.mul(sn)))
    }
    if (t.isZero()) {
        return y
    }
    val q = t.sqr()
    var s = Base2Float.of(bn, 0) // t is below 2^-45
    for (n in 64 * bn / (-2 * t.e) + 2 downTo 0) {
        s = Base2Float.of(bn, 1).divw((2 * n + 1).toLong()).sub(q.mul(s))
    }
    return y.add(t.mul(s))
}

/**
 * The angle of the point (xc 10^xq, yc 10^yq), or of (-xc 10^xq, yc 10^yq) if left, in radians, or
 * divided by pi if pi. Not both are 0. For asin and acos, where one of them is at most 1 (the
 * other's c and q are not used), the other is the root of 1 less its square, which is exact for an
 * argument near 1 (the C's angle, at bn words).
 */
private fun angleBase2Float(
    bn: Int, fn: Int, pi: Boolean, neg: Boolean, left: Boolean, ycLo: Long, ycHi: Long, yq: Int,
    xcLo: Long, xcHi: Long, xq: Int, rounding: Int, ctxnull: Context?,
): Decimal128? {
    var y = Base2Float.of128(bn, ycLo, ycHi).pow10(yq)
    var x = Base2Float.of128(bn, xcLo, xcHi).pow10(xq)
    val one = Base2Float.of(bn, 1)
    if (fn != ARC_FUNCTION_ATAN2) {
        val a = if (fn == ARC_FUNCTION_ASIN) y else x
        val cLo = if (fn == ARC_FUNCTION_ASIN) ycLo else xcLo
        val cHi = if (fn == ARC_FUNCTION_ASIN) ycHi else xcHi
        val q = if (fn == ARC_FUNCTION_ASIN) yq else xq
        var less = one.sub(a)
        if ((q <= 0) && (q >= -34)) { // exact, near 1
            val tLo = powerOfTen128Lo(-q)
            val tHi = powerOfTen128Hi(-q)
            less = Base2Float.of128(bn, tLo - cLo, tHi - cHi - (if (unsignedLT(tLo, cLo)) 1L else 0L)).pow10(q)
        }
        val root = less.mul(one.add(a)).sqrt()
        if (fn == ARC_FUNCTION_ASIN) {
            x = root
        } else {
            y = root
        }
    }
    val d = x.sub(y)
    val half = Base2Float.load(bn, BASE2_FLOAT_PI, 1)
    var v = if (d.neg) half.sub(atanBase2Float(x.div(y))) else atanBase2Float(y.div(x))
    if (left) {
        v = Base2Float.load(bn, BASE2_FLOAT_PI, 2).sub(v)
    }
    if (pi) {
        v = v.div(Base2Float.load(bn, BASE2_FLOAT_PI, 2))
    }
    v = v.withSign(neg)
    return roundBase2Float(v, base2FloatSafeBitCount(bn), rounding, ctxnull)
}

/**
 * fn of pi g, g = n 10^-k / 2^a (n nonzero, k at least 1, a 0 or 1) in (0, 1/4], with the sign
 * neg, correctly rounded, with every flag. Never an exact result (D128TrigPi takes those), and for
 * cos, g at least 10^-18 (D128TrigPi nudges 1 below that) (the C's base2FloatTrigPi).
 */
internal fun base2FloatTrigPi(
    fn: Int, neg: Boolean, nLo: Long, nHi: Long, k: Int, a: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    val r6 = trigPiBase2Float(6, fn, neg, nLo, nHi, k, a, rounding, ctxnull)
    if (r6 != null) {
        return r6
    }
    val r12 = trigPiBase2Float(12, fn, neg, nLo, nHi, k, a, rounding, ctxnull)
    if (r12 != null) {
        return r12
    }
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
    val r6 = trigBase2Float(6, fn, xneg, cLo, cHi, q, rounding, ctxnull)
    if (r6 != null) {
        return r6
    }
    val r12 = trigBase2Float(12, fn, xneg, cLo, cHi, q, rounding, ctxnull)
    if (r12 != null) {
        return r12
    }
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
    val r6 = angleBase2Float(6, fn, pi, neg, left, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)
    if (r6 != null) {
        return r6
    }
    val r12 = angleBase2Float(12, fn, pi, neg, left, ycLo, ycHi, yq, xcLo, xcHi, xq, rounding, ctxnull)
    if (r12 != null) {
        return r12
    }
    verify("12 words round every result") { false }
    return D128_QNAN0
}
