// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.internal.core.bitLen_u64
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.unsignedLT
import kotlin.math.sqrt

// Base2Float256, Base2Float384 and Base2Float768: radix-2 floating point whose significand is
// 4, 6 or 12 64-bit words (bn); the number is the significand width in bits. A number is
// (-1)^neg * 0.w * 2^e, with the top bit of w set, or zero, with w all 0; e is an int with no
// fixed range, and there are no subnormals, infinities or NaNs. Not an IEEE 754 format.
// The operations: add, multiply, divide, square root and times a power of ten, each right to a few
// last bits. A port of decimal128-c e8ef54e's Base2FloatBody.h, which C includes once for each
// width (256, 384 and 768); here one Base2FloatArithmetic for each (BASE2_FLOAT_256,
// BASE2_FLOAT_384, BASE2_FLOAT_768), and Base2Float the number type. Ported from
// decimal128-c-libbid 648b420 (src/bid_wide_impl.h). No function writes into a Base2Float's words
// once it is made.

/** (-1)^neg * 0.w * 2^e, w having bn words, least significant first (the C's Base2Float). */
internal value class Base2Float(val w: LongArray, val e: Int, val neg: Boolean)

/** The arithmetic of bn-word Base2Floats (the C's W(name) functions for one BN). */
internal class Base2FloatArithmetic(val bn: Int) {
    fun isZero(a: Base2Float): Boolean {
        return a.w[bn - 1] == 0L
    }

    /** n words, at least bn + 1 (the C's norm). */
    fun norm(w: LongArray, n: Int, e: Int, neg: Boolean): Base2Float {
        val r = LongArray(bn)
        var top = n - 1
        while ((top >= 0) && (w[top] == 0L)) {
            top--
        }
        if (top < 0) {
            return Base2Float(r, 0, false)
        }
        val sh = 64 - bitLen_u64(w[top])
        for (i in 0 until bn) {
            val hi = if (top - i >= 0) w[top - i] else 0L
            val lo = if (top - i - 1 >= 0) w[top - i - 1] else 0L
            r[bn - 1 - i] = if (sh == 0) hi else ((hi shl sh) or (lo ushr (64 - sh)))
        }
        return Base2Float(r, e - 64 * (n - 1 - top) - sh, neg)
    }

    fun of(v: Long): Base2Float {
        val w = LongArray(bn + 1)
        w[bn] = if (v < 0) 0L - v else v
        return norm(w, bn + 1, 64, v < 0)
    }

    /** The 128-bit (cHi:cLo) (the C's of128). */
    fun of128(cLo: Long, cHi: Long): Base2Float {
        val w = LongArray(bn + 1)
        w[bn] = cHi
        w[bn - 1] = cLo
        return norm(w, bn + 1, 128, false)
    }

    /** Of 12 words (the C's load). */
    fun load(c: LongArray, e: Int): Base2Float {
        return Base2Float(c.copyOfRange(12 - bn, 12), e, false)
    }

    fun mul(a: Base2Float, b: Base2Float): Base2Float {
        val p = LongArray(2 * bn)
        wordsMultiply(p, 0, a.w, bn, b.w, bn)
        return norm(p, 2 * bn, a.e + b.e, a.neg != b.neg)
    }

    /** a^2, the same as mul(a, a): the exact square, normalized (the C's sqr). */
    fun sqr(a: Base2Float): Base2Float {
        val p = LongArray(2 * bn)
        wordsSquare(p, a.w, bn)
        return norm(p, 2 * bn, 2 * a.e, false)
    }

    fun mulw(a: Base2Float, m: Long): Base2Float {
        val p = LongArray(bn + 1)
        wordsMultiply(p, 0, longArrayOf(m), 1, a.w, bn)
        return norm(p, bn + 1, a.e + 64, a.neg)
    }

    fun divw(a: Base2Float, d: Long): Base2Float {
        val q = LongArray(bn + 2)
        var r = 0L
        for (i in bn + 1 downTo 0) {
            val lo = if (i >= 2) a.w[i - 2] else 0L
            val qi = divide128By64(r, lo, d)
            r = lo - qi * d
            q[i] = qi
        }
        return norm(q, bn + 2, a.e, a.neg)
    }

    /** a / 10^k, k from 0 to 19: divw by 10^k with reciprocal multiplies, no divide (the C's divPow10w). */
    fun divPow10w(a: Base2Float, k: Int): Base2Float {
        val q = LongArray(bn + 2)
        val d = fixedPowerOfTenLow(k)
        var r = 0L
        for (i in bn + 1 downTo 0) {
            val lo = if (i >= 2) a.w[i - 2] else 0L
            val qi = udiv128Pow10(r, lo, k)
            r = lo - qi * d
            q[i] = qi
        }
        return norm(q, bn + 2, a.e, a.neg)
    }

    fun negate(a: Base2Float): Base2Float {
        return Base2Float(a.w, a.e, !a.neg)
    }

    fun scale(a: Base2Float, n: Int): Base2Float {
        return Base2Float(a.w, a.e + n, a.neg)
    }

    fun add(a0: Base2Float, b0: Base2Float): Base2Float {
        if (isZero(a0)) {
            return b0
        }
        if (isZero(b0)) {
            return a0
        }
        var a = a0
        var b = b0
        if (a.e < b.e) {
            val t = a
            a = b
            b = t
        }
        if (a.e - b.e > 64 * (bn + 1)) {
            return a
        }
        val x = LongArray(bn + 2)
        val y = LongArray(bn + 2)
        val z = LongArray(bn + 2)
        for (i in 0 until bn) {
            x[i + 1] = a.w[i]
            y[i + 1] = b.w[i]
        }
        wordsShiftRight(z, bn + 2, y, bn + 2, a.e - b.e)
        var c = 0L
        if (a.neg == b.neg) {
            for (i in 0 until bn + 2) {
                val s = x[i] + z[i]
                val s2 = s + c
                c = (if (unsignedLT(s, x[i])) 1L else 0L) + (if (unsignedLT(s2, s)) 1L else 0L)
                x[i] = s2
            }
            return norm(x, bn + 2, a.e + 64, a.neg)
        }
        for (i in 0 until bn + 2) {
            val d = x[i] - z[i]
            val d2 = d - c
            c = (if (unsignedLT(x[i], z[i])) 1L else 0L) + (if (unsignedLT(d, c)) 1L else 0L)
            x[i] = d2
        }
        if (c != 0L) {
            wordsNegate(x, bn + 2)
        }
        return norm(x, bn + 2, a.e + 64, a.neg != (c != 0L))
    }

    fun sub(a: Base2Float, b: Base2Float): Base2Float {
        return add(a, negate(b))
    }

    /** For |exponent| below 1000. */
    fun toDouble(a: Base2Float): Double {
        val d = scaleDoubleByPowerOfTwo(
            unsignedToDouble(a.w[bn - 1]) + unsignedToDouble(a.w[bn - 2]) * BASE2_FLOAT_TWO_TO_MINUS_64, a.e - 64,
        )
        return if (a.neg) -d else d
    }

    fun ofDouble(d: Double): Base2Float {
        val e = frexpExponent(d)
        val m = frexpFraction(d, e)
        return scale(of(scaleDoubleByPowerOfTwo(m, 53).toLong()), e - 53)
    }

    fun inv(a0: Base2Float): Base2Float {
        val e = a0.e
        val a = Base2Float(a0.w, 0, a0.neg)
        var r = ofDouble(1 / toDouble(a))
        var bits = 50
        while (bits < 64 * bn) {
            r = add(r, mul(r, sub(of(1), mul(a, r))))
            bits *= 2
        }
        return scale(r, -e)
    }

    fun div(a: Base2Float, b: Base2Float): Base2Float {
        return mul(a, inv(b))
    }

    /** a * 10^j */
    fun pow10(a0: Base2Float, j: Int): Base2Float {
        var a = a0
        var n = if (j < 0) -j else j
        if (n <= 76) {
            while (n > 0) {
                val t = if (n < 19) n else 19
                a = if (j < 0) divPow10w(a, t) else mulw(a, fixedPowerOfTenLow(t))
                n -= 19
            }
            return a
        }
        var r = of(1)
        var p = of(10)
        while (n > 0) {
            if ((n and 1) != 0) {
                r = mul(r, p)
            }
            p = sqr(p)
            n = n shr 1
        }
        return if (j < 0) div(a, r) else mul(a, r)
    }

    /** a >= 0 */
    fun sqrt(a0: Base2Float): Base2Float {
        if (isZero(a0)) {
            return a0
        }
        val half = a0.e shr 1
        val a = Base2Float(a0.w, a0.e and 1, a0.neg)
        var r = ofDouble(1 / sqrt(toDouble(a)))
        var bits = 50
        while (bits < 64 * bn) {
            val t = sub(of(1), mul(a, sqr(r)))
            r = add(r, scale(mul(r, t), -1))
            bits *= 2
        }
        return scale(mul(a, r), half)
    }
}

internal val BASE2_FLOAT_256: Base2FloatArithmetic = Base2FloatArithmetic(4)
internal val BASE2_FLOAT_384: Base2FloatArithmetic = Base2FloatArithmetic(6)
internal val BASE2_FLOAT_768: Base2FloatArithmetic = Base2FloatArithmetic(12)

/** 2^-64, the C's 0x1p-64. */
private val BASE2_FLOAT_TWO_TO_MINUS_64: Double = Double.fromBits((1023L - 64L) shl 52)

/** The exponent of the C's frexp(d): d = m 2^e, m in [0.5, 1); 0 for 0. d is finite. */
internal fun frexpExponent(d: Double): Int {
    if (d == 0.0) {
        return 0
    }
    val biased = ((d.toRawBits() ushr 52) and 0x7ffL).toInt()
    if (biased == 0) { // subnormal: scale it up by 2^64 first
        return frexpExponent(d * BASE2_FLOAT_TWO_TO_64) - 64
    }
    return biased - 1022
}

/** The fraction m of the C's frexp(d), given its exponent e: exact. */
internal fun frexpFraction(d: Double, e: Int): Double {
    return if (d == 0.0) d else scaleDoubleByPowerOfTwo(d, -e)
}

private val BASE2_FLOAT_TWO_TO_64: Double = Double.fromBits((1023L + 64L) shl 52)
