// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.internal.core.bitLen_u64
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import kotlin.math.floor

// Base2Float256, Base2Float384 and Base2Float768: radix-2 floating point whose significand is
// 4, 6 or 12 64-bit words (BN); the number is the significand width in bits. A number is
// (-1)^neg * 0.w * 2^e, with the top bit of w set, or zero, with w all 0; e is an int with no
// fixed range, and there are no subnormals, infinities or NaNs. Not an IEEE 754 format.
// The operations: add, multiply, divide, square root and times a power of ten, each right to a few
// last bits. The base-2 float kernel (Base2FloatKernel) uses it at 384 and 768 bits and
// FixedPointHyperbolic at 256. Ported from decimal128-c-libbid 648b420 (src/bid_wide_impl.h). A
// port of decimal128-c's Base2FloatBody.h.
//
// In Kotlin: the C includes the body once for each width (name_base2Float<bits>, the type
// Base2Float); here BN is the length of w, and one class serves every width. A Base2Float is
// immutable: each operation returns a new one. The constructors that need BN (the C's of, of128,
// load, norm and ofDouble) take it as their first argument.

internal value class Base2Float(val w: LongArray, val e: Int, val neg: Boolean) {

    /** The number of words, the C's BN. */
    val bn: Int get() = w.size

    fun isZero(): Boolean {
        return w[bn - 1] == 0L
    }

    fun withExponent(e: Int): Base2Float {
        return Base2Float(w, e, neg)
    }

    fun withSign(neg: Boolean): Base2Float {
        return Base2Float(w, e, neg)
    }

    fun mul(b: Base2Float): Base2Float {
        val p = LongArray(2 * bn)
        mul_u64Array(p, 0, w, bn, b.w, bn)
        return norm(bn, p, 2 * bn, e + b.e, neg != b.neg)
    }

    /** this^2, the same as mul(this): the exact square, normalized (the C's sqr). */
    fun sqr(): Base2Float {
        val p = LongArray(2 * bn)
        sqr_u64Array(p, w, bn)
        return norm(bn, p, 2 * bn, 2 * e, false)
    }

    fun mulw(m: Long): Base2Float {
        val p = LongArray(bn + 1)
        mul_u64Array(p, 0, longArrayOf(m), 1, w, bn)
        return norm(bn, p, bn + 1, e + 64, neg)
    }

    fun divw(d: Long): Base2Float {
        val q = LongArray(bn + 2)
        var r = 0L
        for (i in bn + 1 downTo 0) {
            val lo = if (i >= 2) w[i - 2] else 0L
            val qi = divide128By64(r, lo, d)
            r = lo - qi * d
            q[i] = qi
        }
        return norm(bn, q, bn + 2, e, neg)
    }

    /** this / 10^k, k from 0 to 19: divw by 10^k with reciprocal multiplies, no divide (the C's divPow10w). */
    fun divPow10w(k: Int): Base2Float {
        val q = LongArray(bn + 2)
        val d = powerOfTen128Lo(k)
        var r = 0L
        for (i in bn + 1 downTo 0) {
            val lo = if (i >= 2) w[i - 2] else 0L
            val qi = udiv128Pow10(r, lo, k)
            r = lo - qi * d
            q[i] = qi
        }
        return norm(bn, q, bn + 2, e, neg)
    }

    fun negate(): Base2Float {
        return Base2Float(w, e, !neg)
    }

    fun scale(n: Int): Base2Float {
        return Base2Float(w, e + n, neg)
    }

    fun add(b0: Base2Float): Base2Float {
        if (isZero()) {
            return b0
        }
        if (b0.isZero()) {
            return this
        }
        var a = this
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
        var c = 0L
        for (i in 0 until bn) {
            x[i + 1] = a.w[i]
            y[i + 1] = b.w[i]
        }
        shr_u64Array(z, bn + 2, y, bn + 2, a.e - b.e)
        if (a.neg == b.neg) {
            for (i in 0 until bn + 2) {
                val s = x[i] + z[i] + c
                c = carryOfSum(x[i], z[i], s)
                x[i] = s
            }
            return norm(bn, x, bn + 2, a.e + 64, a.neg)
        }
        for (i in 0 until bn + 2) {
            val d = x[i] - z[i] - c
            c = borrowOfDifference(x[i], z[i], d)
            x[i] = d
        }
        if (c != 0L) {
            neg_u64Array(x, bn + 2)
        }
        return norm(bn, x, bn + 2, a.e + 64, a.neg != (c != 0L))
    }

    fun sub(b: Base2Float): Base2Float {
        return add(b.negate())
    }

    /** For |exponent| below 1000. */
    fun toDouble(): Double {
        val d = scaleDoubleByPowerOfTwo(unsignedToDouble(w[bn - 1]) + unsignedToDouble(w[bn - 2]) * TWO_TO_MINUS_64, e - 64)
        return if (neg) -d else d
    }

    fun inv(): Base2Float {
        val a = withExponent(0)
        var r = ofDouble(bn, 1 / a.toDouble())
        var bits = 50
        while (bits < 64 * bn) {
            r = r.add(r.mul(of(bn, 1).sub(a.mul(r))))
            bits *= 2
        }
        return r.scale(-e)
    }

    fun div(b: Base2Float): Base2Float {
        return mul(b.inv())
    }

    /** this * 10^j */
    fun pow10(j: Int): Base2Float {
        var n = if (j < 0) -j else j
        var a = this
        if (n <= 76) {
            while (n > 0) {
                val t = if (n < 19) n else 19
                a = if (j < 0) a.divPow10w(t) else a.mulw(powerOfTen128Lo(t))
                n -= 19
            }
            return a
        }
        var r = of(bn, 1)
        var p = of(bn, 10)
        while (n > 0) {
            if ((n and 1) != 0) {
                r = r.mul(p)
            }
            p = p.sqr()
            n = n shr 1
        }
        return if (j < 0) a.div(r) else a.mul(r)
    }

    /** this >= 0 */
    fun sqrt(): Base2Float {
        if (isZero()) {
            return this
        }
        val half = e shr 1
        val a = withExponent(e and 1)
        var r = ofDouble(bn, 1 / kotlin.math.sqrt(a.toDouble()))
        var bits = 50
        while (bits < 64 * bn) {
            val t = of(bn, 1).sub(a.mul(r.sqr()))
            r = r.add(r.mul(t).scale(-1))
            bits *= 2
        }
        return a.mul(r).scale(half)
    }

    companion object {
        /** n words, at least bn + 1 */
        fun norm(bn: Int, w: LongArray, n: Int, e: Int, neg: Boolean): Base2Float {
            var top = n - 1
            while ((top >= 0) && (w[top] == 0L)) {
                top--
            }
            if (top < 0) {
                return Base2Float(LongArray(bn), 0, false)
            }
            val r = LongArray(bn)
            val sh = 64 - bitLen_u64(w[top])
            for (i in 0 until bn) {
                val hi = if (top - i >= 0) w[top - i] else 0L
                val lo = if (top - i - 1 >= 0) w[top - i - 1] else 0L
                r[bn - 1 - i] = if (sh == 0) hi else ((hi shl sh) or (lo ushr (64 - sh)))
            }
            return Base2Float(r, e - 64 * (n - 1 - top) - sh, neg)
        }

        fun of(bn: Int, v: Long): Base2Float {
            val w = LongArray(bn + 1)
            w[bn] = if (v < 0) 0L - v else v
            return norm(bn, w, bn + 1, 64, v < 0)
        }

        /** The unsigned 128-bit (hi:lo). */
        fun of128(bn: Int, lo: Long, hi: Long): Base2Float {
            val w = LongArray(bn + 1)
            w[bn] = hi
            w[bn - 1] = lo
            return norm(bn, w, bn + 1, 128, false)
        }

        /** Of 12 words. */
        fun load(bn: Int, c: LongArray, e: Int): Base2Float {
            val r = LongArray(bn)
            for (i in 0 until bn) {
                r[i] = c[12 - bn + i]
            }
            return Base2Float(r, e, false)
        }

        fun ofDouble(bn: Int, d: Double): Base2Float {
            // m = frexp(d, &e), in [0.5, 1); ldexp(m, 53) is the 53-bit integer m 2^53.
            val bits = d.toRawBits()
            var biased = ((bits ushr 52) and 0x7ffL).toInt()
            var mantissa = bits and ((1L shl 52) - 1)
            var e = 0
            if ((biased == 0) && (mantissa == 0L)) { // frexp(0) is 0, and e 0
                return of(bn, 0).scale(e - 53)
            }
            if (biased == 0) { // subnormal: normalize
                val s = mantissa.countLeadingZeroBits() - 11
                mantissa = mantissa shl s
                biased = 1 - s
            }
            mantissa = (mantissa and ((1L shl 52) - 1)) or (1L shl 52)
            e = biased - 1022
            val m53 = if (d < 0) -mantissa else mantissa
            return of(bn, m53).scale(e - 53)
        }

        /** 2^-64, the C's 0x1p-64. */
        private val TWO_TO_MINUS_64: Double = Double.fromBits((1023L - 64L) shl 52)
    }
}

/** The carry out of a + b + c (c 0 or 1), whose 64-bit sum is sum (the C's addCarry64). */
private fun carryOfSum(a: Long, b: Long, sum: Long): Long {
    return ((a and b) or ((a or b) and sum.inv())) ushr 63
}

/**
 * The borrow out of a - b - c (c 0 or 1), whose 64-bit difference is difference (the C's
 * subBorrow64).
 */
private fun borrowOfDifference(a: Long, b: Long, difference: Long): Long {
    return ((a.inv() and b) or ((a xor b).inv() and difference)) ushr 63
}

/** floor(v), as the C's (int)floor(v), for v in int range. */
internal fun floorToInt(v: Double): Int {
    return floor(v).toInt()
}
