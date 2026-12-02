// SPDX-License-Identifier: MIT

// IEEE 754-2019 Section 9.2 pow(x, y): x raised to a decimal power. Integer exponents
// in Int32 delegate to d128_pown; a larger integer y keeps x's sign iff y is odd
// (powHugeIntegerY). The finite-nonzero transcendental core computes
// x^y = exp10(y * log10(x)) entirely in the 48-digit D48 intermediate (a single final
// round), with an integer exactness test for results that are exact decimals; an exact
// result takes the GDAS preferred exponent floor(y * Q(x)), an inexact one keeps all 34
// digits (IEEE 754-2019 Section 5.2). Correctly rounded except in the documented 1-ulp
// gap for results very close to 1 in directed modes (CrossPlatformArchitecture.md
// Section 12, "Transcendental Accuracy").

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.cmpMagFnzFnz
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.ctxNanOperand2_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalDivByZero_ctxnull
import com.decimal128.kotlin.internal.core.ctxSignalInvalidOperation_ctxnull
import com.decimal128.kotlin.internal.core.d128_digitLen
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_infinity
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.d128_isFIN
import com.decimal128.kotlin.internal.core.d128_isFNZ
import com.decimal128.kotlin.internal.core.d128_isINF
import com.decimal128.kotlin.internal.core.d128_isNAN
import com.decimal128.kotlin.internal.core.d128_isQNAN
import com.decimal128.kotlin.internal.core.d128_isZER
import com.decimal128.kotlin.internal.core.D128_POS_INFINITY
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_sciExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_toInt64TowardZero_ctxnull
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.div_128_pow10_q128res
import com.decimal128.kotlin.internal.core.InvalidCause
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.core.TINY_SCI_EXP
import com.decimal128.kotlin.internal.core.d48_exactWithPreferred
import com.decimal128.kotlin.internal.core.d48_forceInexact
import com.decimal128.kotlin.internal.core.d48_fromInt32
import com.decimal128.kotlin.internal.core.d48_isZero
import com.decimal128.kotlin.internal.core.d48_multiply
import com.decimal128.kotlin.internal.core.d48_onePlusTiny
import com.decimal128.kotlin.internal.core.d48_roundToIntegralTowardNegative
import com.decimal128.kotlin.internal.core.d48_sciExp
import com.decimal128.kotlin.internal.core.d48_signFlag
import com.decimal128.kotlin.internal.core.d48_toLongOrMin
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.add_320_320x320
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.divRem_q128r64_128x64
import com.decimal128.kotlin.internal.primitive.isGe_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.isqrt_320
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.mul_128_128x128
import com.decimal128.kotlin.internal.primitive.mul_128_64x64
import com.decimal128.kotlin.internal.primitive.mul_256_128x128
import com.decimal128.kotlin.internal.primitive.shl_128_128
import com.decimal128.kotlin.internal.primitive.shr_128_128
import com.decimal128.kotlin.internal.core.ROUND_05_UP
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.roundViaTowardZero_finish_ctxnull

private val D128_POW_ONE: Decimal128 = d128_fromInt64(1L)

// IEEE 754-2019 §9.2 pow(x, y): x raised to a decimal power. Ported from the Swift
// reference (D128Pow.swift). Integer exponents in Int delegate to d128_pown; a
// larger integer y keeps x's sign iff y is odd (powHugeIntegerY). The
// finite-nonzero transcendental core computes x^y = exp10(y · log10(x)) entirely in
// the 48-digit D48 intermediate (a single final round), with an integer exactness
// test for results that are exact decimals; an exact result takes the GDAS
// preferred exponent ⌊y·Q(x)⌋, an inexact one keeps all 34 digits (IEEE 754-2019
// §5.2). Correctly rounded except in the documented 1-ulp gap for results very
// close to 1 in directed modes (CrossPlatformArchitecture.md, "Transcendental
// accuracy").

private const val Q_MAX = 6111
private const val Q_TINY = -6176

internal fun d128_pow_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_pow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
}
internal fun d128_pow_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_pow_rnd_ctxnull(x, y, rnd, null)
}
internal fun d128_pow_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_pow_rnd_ctxnull(x, y, ctx.round, ctx)
}

// IEEE 754-2019 Section 9.2 pow(x, y): x raised to a decimal power. An integer
// y delegates to pown (or, beyond 32 bits, to powHugeIntegerY); the
// finite-nonzero core computes x^y = 10^(y * log10(x)) in D48 with one final
// rounding, then applies the GDAS preferred exponent floor(y * Q(x)).
// Correctly rounded, except within the documented 1-ulp gap
// (CrossPlatformArchitecture.md, "Transcendental accuracy").
internal fun d128_pow_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_pow_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    // Integer exponent -> pown. Covers y = 0 (-> 1 for any x), every integer
    // power, and zero/inf/nan bases with integer y (pown owns those classes).
    if (d128_isExactIntegral(y)) {
        val n = d128_toInt64TowardZero_ctxnull(y, null)
        if (n > Int.MIN_VALUE.toLong() && n <= Int.MAX_VALUE.toLong()) {
            return d128_pown_rnd_ctxnull(x, n.toInt(), rounding, ctxnull)
        }
        return powHugeIntegerY(x, y, rounding, ctxnull)
    }

    // NaN operands (y is not an exact integer here).
    if (d128_isNAN(x) || d128_isNAN(y)) {
        // pow(1, qNaN) = 1 with no exception (IEEE 754-2019 §9.2).
        if (d128_isFNZ(x) && !d128_signFlag(x) && d128_isQNAN(y) &&
            cmpMagFnzFnz(x, D128_POW_ONE) == 0
        ) {
            return d128_fromInt64(1L)
        }
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }

    // x, y finite or infinite; y is non-integer (so y may be inf).
    if (d128_isZER(x)) {
        if (d128_isINF(y)) {
            // pow(+-0, +-inf): y > 0 -> +0, y < 0 -> +inf (no divideByZero).
            return if (d128_signFlag(y)) D128_POS_INFINITY else D128_ZERO
        }
        return powZerFnz(y, ctxnull)
    }
    if (d128_isINF(x)) {
        if (d128_isINF(y)) {
            return powFnzInf(x, y)
        }
        return powInfFnz(y)
    }
    if (d128_isINF(y)) {
        return powFnzInf(x, y)
    }
    return powFnzFnz(x, y, rounding, ctxnull)
}

// pow(x, y) for an integer y outside pown's Int32 window (|y| >= 2^31): x's sign
// survives iff y is odd (IEEE 754-2019 Section 9.2.1); +/-0 and +/-1 take pown's cohorts.
// A finite non-zero |x| != 1 goes through powFromD48 with the result's sign; the
// result is never an exact decimal128 (PowHugeIntegerExponentWorkOrder.md HY-3).
private fun powHugeIntegerY(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (d128_isNAN(x)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    val neg = d128_signFlag(x) && d128_isOddIntegral(y)
    val yNeg = d128_signFlag(y)
    if (d128_isZER(x)) {
        if (yNeg) {
            return ctxSignalDivByZero_ctxnull(ctxnull, neg)    // ±∞, divideByZero
        }
        return d128_zero(neg, d128_qExp(x) * 9999)              // pownZER's cohort (clamped)
    }
    if (d128_isINF(x)) {
        return if (yNeg) d128_zero(neg, 0) else d128_infinity(neg)
    }
    // |x| == 1: pown's cohort, clamp(y·Q(x), −33, 0); |y| >= 2^31 and Q(x) <= 0.
    if (cmpMagFnzFnz(x, D128_POW_ONE) == 0) {
        val q = if (d128_qExp(x) < 0 && !yNeg) -33 else 0
        return d128_oneWithQExp(neg, q)
    }
    return powFromD48(x, y, 0, rounding, ctxnull, neg, true)
}

// MARK: special classes (non-integer y)

// pow(+/-0, y), y finite non-integer. Sign is always positive (y can't be odd).
private fun powZerFnz(y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_signFlag(y)) {
        return ctxSignalDivByZero_ctxnull(ctxnull, false) // y < 0 -> +inf
    }
    return D128_ZERO                     // y > 0 -> +0
}

// pow(+/-inf, y), y finite non-integer.
private fun powInfFnz(y: Decimal128): Decimal128 {
    if (d128_signFlag(y)) {
        return D128_ZERO                 // y < 0 -> +0
    }
    return D128_POS_INFINITY                        // y > 0 -> +inf
}

// pow(x, +/-inf), x finite non-zero or +/-inf.
private fun powFnzInf(x: Decimal128, y: Decimal128): Decimal128 {
    if (d128_isFNZ(x) && cmpMagFnzFnz(x, D128_POW_ONE) == 0) {
        return d128_fromInt64(1L)
    }
    val xLessThanOne = d128_isFNZ(x) && d128_sciExp(x) < 0
    val yNeg = d128_signFlag(y)
    return if (xLessThanOne != yNeg) D128_ZERO else D128_POS_INFINITY
}

// MARK: finite non-zero core (D48; Java D128Pow.java, Swift D128Pow.swift)

private fun powFnzFnz(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // Negative base with non-integer exponent → invalid.
    if (d128_signFlag(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, InvalidCause.POWER_OF_NEG_BASE_NON_INTEGER_EXPONENT)
    }
    // GDAS preferred exponent ⌊y·Q(x)⌋, taken by exact results only.
    val preferred = powPreferredQExp(x, y)
    return powFromD48(x, y, preferred, rounding, ctxnull, false, false)
}

// MARK: huge integer y

private fun powPreferredQExp(x: Decimal128, y: Decimal128): Int {
    val qX = d128_qExp(x)
    if (qX == 0) {
        return 0
    }
    if (d128_sciExp(y) >= 5) {
        return if (d128_signFlag(y)) Q_TINY else Q_MAX
    }
    // y·Q(x) is exact in D48 (34 + 5 digits).
    val prod = d48_multiply(d48_fromD128(y, d128_signFlag(y)), d48_fromInt32(qX))
    val floored = d48_roundToIntegralTowardNegative(prod)
    val l = d48_toLongOrMin(floored)
    return maxOf(minOf(l, Q_MAX.toLong()), Q_TINY.toLong()).toInt()
}

// pow(x, y) = 10^u, u = y*log10(x), over D48, rounded once. The D48 bound grows
// with |u|: log10(x)'s relative error ~E_LOG_D48 units becomes an absolute error
// |u|*1e-44 in u, a relative error ~= 2.3*|u|*1e-44 of 10^u: < 1000*|u| units.
// An ambiguous result goes to the exact rules (powExact, then the tiny-argument
// rule); one they don't decide is rounded as is (the documented 1-ulp gap).
// `sign` is the result's sign (true only for a negative base to an odd huge
// integer y). `integerY`: y is an integer with |y| >= 2^31, so x^y is never an
// exact decimal128 -- no exact rules, and a D48 u that lands on an integer is
// still Inexact (PowHugeIntegerExponentWorkOrder.md HY-3).
private fun powFromD48(
    x: Decimal128, y: Decimal128, preferred: Int, rounding: Int, ctxnull: Context?,
    sign: Boolean, integerY: Boolean
): Decimal128 {
    val log10X48 = d48_logMagnitude(d48_fromD128(x, false), true)
    val u = d48_multiply(d48_fromD128(y, d128_signFlag(y)), log10X48)
    if (integerY) {
        val t = exp10Trivial(sign, u, rounding, ctxnull)
        if (t != null) {
            return d48_forceInexact(t, ctxnull)
        }
        val s = exp10Scaled_d48(u)
        return finalizeScaled(sign, s.z, s.n, rounding, ctxnull)
    }
    // An integer u in range: x^y = 10^u exactly, at the preferred exponent
    // (pow(100, 0.5) = 10, not 1E+1). Non-integers read as Long.MIN_VALUE.
    val l = d48_toLongOrMin(u)
    if ((l >= -6176L) && (l <= 6144L)) {
        return d48_exactWithPreferred(sign, U128(1L, 0L), l.toInt(), preferred, rounding, ctxnull)
    }
    val t = exp10Trivial(sign, u, rounding, ctxnull)
    if (t != null) {
        return t
    }
    val s = exp10Scaled_d48(u)
    val uMag = mulPow10_320(1000L, 0L, 0L, 0L, 0L, maxOf(0, d48_sciExp(u) + 1))
    val e = add_320_320x320(
        E_EXP_D48.dw0, E_EXP_D48.dw1, E_EXP_D48.dw2, E_EXP_D48.dw3, E_EXP_D48.dw4,
        uMag.dw0, uMag.dw1, uMag.dw2, uMag.dw3, uMag.dw4
    )
    if (ambiguousScaled(s, e)) {
        val r = powExact(x, y, preferred, rounding, ctxnull)
        if (r != null) {
            return r
        }
        if (!d48_isZero(u) && (d48_sciExp(u) < TINY_SCI_EXP - 1)) {
            return d48_forceInexact(d48_onePlusTiny(!d48_signFlag(u), rounding, ctxnull), ctxnull)
        }
    }
    return finalizeScaled(sign, s.z, s.n, rounding, ctxnull)
}

// x^y when it is exactly a decimal128 value (D48ZigPrototypeWorkOrder.md Section 6.7),
// for x > 0 and y not an integer; nil otherwise. Write y = m/n in lowest terms
// (n = 2^a2*5^a5 >= 2) and x = 2^A*5^B*w with w coprime to 10. x^y is a finite
// decimal iff n | A, n | B and w = r^n; then x^y = 2^(A*m/n)*5^(B*m/n)*r^m. For
// w > 1, r >= 3 and r^m < 10^34 bound n and m by 71, and m must be positive (a
// negative power of r doesn't terminate). Integer operations only; the result
// takes the exponent closest to `preferred` (pow's preferred exponent).
private fun powExact(x: Decimal128, y: Decimal128, preferred: Int, rounding: Int, ctxnull: Context?): Decimal128? {
    val rem = LongArray(1)
    // y = ±cy·10^−k with cy free of trailing zeros, then reduced to m/n.
    var cy = d128_u128(y)
    var qy = d128_qExp(y)
    while (true) {
        val q = divSmall(cy, 10L, rem)
        if (rem[0] != 0L) {
            break
        }
        cy = q
        qy += 1
    }
    if (qy >= 0) {
        return null   // an integer y never reaches this path
    }
    val k = -qy
    var t2 = 0
    while ((t2 < k) && ((cy.dw0 and 1L) == 0L)) {
        cy = shr_128_128(cy.dw0, cy.dw1, 1)
        t2 += 1
    }
    var t5 = 0
    while (t5 < k) {
        val q = divSmall(cy, 5L, rem)
        if (rem[0] != 0L) {
            break
        }
        cy = q
        t5 += 1
    }
    val m = cy
    val a2 = k - t2
    val a5 = k - t5
    // |A|, |B| < 2^14: a larger n divides them only when x = 1 (decided elsewhere).
    if ((a2 > 20) || (a5 > 10)) {
        return null
    }
    var n = 1L shl a2
    var i = 0
    while (i < a5) {
        n *= 5L
        i += 1
    }

    // x = 2^A·5^B·w.
    var cx = d128_u128(x)
    val p2 = ctz128(cx)
    cx = shr_128_128(cx.dw0, cx.dw1, p2)
    var p5 = 0
    while (true) {
        val q = divSmall(cx, 5L, rem)
        if (rem[0] != 0L) {
            break
        }
        cx = q
        p5 += 1
    }
    val bigA = p2.toLong() + d128_qExp(x)
    val bigB = p5.toLong() + d128_qExp(x)
    if (((bigA % n) != 0L) || ((bigB % n) != 0L)) {
        return null
    }

    // r^m, with w = r^n checked one root at a time (each step must be exact).
    var rm = U128(1L, 0L)
    if ((cx.dw0 != 1L) || (cx.dw1 != 0L)) {
        val mSmall = (m.dw1 == 0L) && (m.dw0.toULong() <= 71uL)
        if ((n > 71L) || d128_signFlag(y) || !mSmall) {
            return null
        }
        var r = cx
        i = 0
        while (i < a5) {
            r = iroot5(r) ?: return null
            i += 1
        }
        i = 0
        while (i < a2) {
            val sq = isqrt_u128(r)
            val sq2 = mul_128_128x128(sq.dw0, sq.dw1, sq.dw0, sq.dw1)   // sq < 2^64
            if ((sq2.dw0 != r.dw0) || (sq2.dw1 != r.dw1)) {
                return null
            }
            r = sq
            i += 1
        }
        var j = 0L
        while (j < m.dw0) {
            rm = mulBelow10e34(rm, r) ?: return null
            j += 1
        }
    }

    // x^y = 2^ap·5^bp·r^m = coeff·10^min(ap, bp). Swift computes ap = (A/n)·m in
    // Int128; here (as C and Java) m can exceed 2^40 only when x = 2^A·5^B
    // (r^m = 1). Then a nonzero ap or bp is at least 2^40 in size, so 2^dd /
    // 5^−dd is over 34 digits or e is out of range: Swift's checks reject it, as
    // does this.
    val aq = bigA / n
    val bq = bigB / n
    val ap: Long
    val bp: Long
    val mBig = (m.dw1 != 0L) || (m.dw0.toULong() > (1uL shl 40))
    if (mBig) {
        if ((aq != 0L) || (bq != 0L)) {
            return null
        }
        ap = 0L
        bp = 0L
    } else {
        val mS = if (d128_signFlag(y)) -m.dw0 else m.dw0
        ap = aq * mS   // |aq| < 2^14, |mS| <= 2^40
        bp = bq * mS
    }
    val dd = ap - bp
    if ((dd > 112L) || (dd < -48L)) {
        return null   // 2^dd or 5^−dd alone is over 34 digits
    }
    val e = minOf(ap, bp)
    if ((e < -6176L - 40L) || (e > 6144L + 40L)) {
        return null   // fully out of range: the D48 path decides
    }
    var f = U128(1L, 0L)
    if (dd >= 0L) {
        f = shl_128_128(1L, 0L, dd.toInt())
    } else {
        i = 0
        while (i < (-dd).toInt()) {
            f = mul_128_128x128(f.dw0, f.dw1, 5L, 0L)
            i += 1
        }
    }
    val coeff = mulBelow10e34(rm, f) ?: return null
    return d48_exactWithPreferred(false, coeff, e.toInt(), preferred, rounding, ctxnull)
}

// ----- pow exactness (integer arithmetic on U128; C D128Pow.c's spelling) -----

// c / d for a small d; the remainder in rem[0].
private fun divSmall(c: U128, d: Long, rem: LongArray): U128 {
    val qr = divRem_q128r64_128x64(c.dw0, c.dw1, d)
    rem[0] = qr.remDw0
    return U128(qr.quotDw0, qr.quotDw1)
}

// Trailing zero bits of a nonzero c.
internal fun ctz128(c: U128): Int {
    return if (c.dw0 != 0L) c.dw0.countTrailingZeroBits() else 64 + c.dw1.countTrailingZeroBits()
}

// a·b when the product is below 10^34; null on a wider product.
private fun mulBelow10e34(a: U128, b: U128): U128? {
    val p = mul_256_128x128(a.dw0, a.dw1, b.dw0, b.dw1)
    if ((p.dw2 or p.dw3) != 0L) {
        return null
    }
    if (isGe_pow10_34_bool_128(p.dw0, p.dw1)) {
        return null
    }
    return U128(p.dw0, p.dw1)
}

// The exact integer fifth root of v, or nil: binary search over r < 7*10^6
// (r^5 < 10^34), so no floating point and at most 23 steps.
private fun iroot5(v: U128): U128? {
    if (isGe_pow10_34_bool_128(v.dw0, v.dw1)) {
        return null
    }
    var lo = 0L
    var hi = 7_000_000L
    while (lo < hi) {
        val mid = (lo + hi + 1L) shr 1
        val p = pow5(mid)
        if (cmp_int_128x128(p.dw0, p.dw1, v.dw0, v.dw1) <= 0) {
            lo = mid
        } else {
            hi = mid - 1L
        }
    }
    val p5 = pow5(lo)
    if ((p5.dw0 != v.dw0) || (p5.dw1 != v.dw1)) {
        return null
    }
    return U128(lo, 0L)
}

// r^5 for r < 7·10^6 (< 2^115).
private fun pow5(r: Long): U128 {
    val sq = mul_128_64x64(r, r)                               // < 2^46
    val p = mul_128_128x128(sq.dw0, sq.dw1, sq.dw0, sq.dw1)     // < 2^92
    return mul_128_128x128(p.dw0, p.dw1, r, 0L)                 // < 2^115
}

// floor(sqrt(v)) for a U128, Newton from above.
private fun isqrt_u128(v: U128): U128 {
    val s = isqrt_320(v.dw0, v.dw1, 0L, 0L, 0L)
    return U128(s.dw0, s.dw1)
}

// MARK: integrality predicates

// True iff x is an exact integer (a finite value with no fractional part).
internal fun d128_isExactIntegral(x: Decimal128): Boolean {
    if (!d128_isFIN(x)) {
        return false
    }
    if (d128_isZER(x)) {
        return true
    }
    val q = d128_qExp(x)
    if (q >= 0) {
        return true
    }
    val drop = -q
    val digitLen = d128_digitLen(x)
    if (drop >= digitLen) {
        return false // |x| < 1, nonzero
    }
    val qr = div_128_pow10_q128res(d128_u128(x), drop)
    return qr.residue == RESIDUE_EXACT
}

// True iff x is an odd integer. The caller guarantees x is an exact integer.
internal fun d128_isOddIntegral(x: Decimal128): Boolean {
    val q = d128_qExp(x)
    if (q > 0) {
        return false // a multiple of 10
    }
    val c = d128_u128(x)
    if (q == 0) {
        return (c.dw0 and 1L) != 0L
    }
    val qr = div_128_pow10_q128res(c, -q)
    return (qr.quotDw0 and 1L) != 0L
}
