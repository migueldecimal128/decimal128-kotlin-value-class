// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.DIV_BY_ZERO_IN_REMAINDER_OP
import com.decimal128.kotlin.internal.core.InvalidCause.DIV_INF_BY_INF
import com.decimal128.kotlin.internal.core.InvalidCause.DIV_INT_OVERFLOWS_COEFFICIENT
import com.decimal128.kotlin.internal.core.InvalidCause.DIV_ZERO_BY_ZERO
import com.decimal128.kotlin.internal.core.InvalidCause.INF_NUMERATOR_IN_REMAINDER_OP
import com.decimal128.kotlin.internal.primitive.u256DivResidue_128
import com.decimal128.kotlin.internal.primitive.u256DivRem_128
import com.decimal128.kotlin.internal.primitive.mul_256_128x128
import com.decimal128.kotlin.internal.primitive.pow10U128
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.shl_128_128
import com.decimal128.kotlin.internal.primitive.sub_128_128x128
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.mulPow10_256_128
import com.decimal128.kotlin.internal.primitive.inv5pow_128
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.divRem_q128r64_128x64
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.residueFromRemainderDivisor_64
import com.decimal128.kotlin.internal.primitive.strip_s128sc_128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.vReciprocal_64_64_mgNewton
import com.decimal128.kotlin.internal.primitive.vReciprocal_64_128_mgNewton
import com.decimal128.kotlin.internal.primitive.divRem_q64r64_128x64x64_v_mg
import com.decimal128.kotlin.internal.primitive.divRem_q64r128_192x128x64_v_mg
import com.decimal128.kotlin.internal.primitive.Quot64Rem128
import com.decimal128.kotlin.internal.primitive.Quot128Rem64
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.primitive.Stripped128StripCount
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256

// IEEE 754 divide, divideInteger, and remainderTrunc / remainderNear.
// `d128_divide_rnd_ctxnull` is the general divide body; the `_tte`, `_rnd` and `_ctx`
// forms fold in rounding/context. divideInteger and the remainders never round: the
// result is exact or NaN.

// d128_divide_tte is the ties-to-even divide without a context, in one frame for a
// one-word divisor (GoUbdKernelGapWorkOrder.md L2, L3); everything else goes to
// divideSlow_tte, which takes a two-word divisor in one more frame. Every other case (a
// special or zero operand, an exponent that leaves the format, a quotient that rounds up
// to 10^34) goes to d128_divide_rnd_ctxnull, which gives the same value there.
//
//   - A power-of-ten divisor moves the point: the dividend, stripped of up to
//     digits(y) - 1 trailing zeros toward the preferred exponent.
//   - Otherwise the dividend is scaled by 10^k so that the quotient has exactly 34 digits
//     (k from the digit counts and one branch-free compare), half of the divisor is
//     added, and the division is two steps of two words by one. The rounded quotient is
//     then the truncated one; a remainder equal to the half means the division was exact
//     (the quotient is stripped back toward the preferred exponent), and a zero remainder
//     with an even divisor is a tie (made even).
//   - The two steps divide by 32-bit halves on the hardware divider for a divisor below
//     2^32, and otherwise by the Moller-Granlund reciprocal (vReciprocal_64_64_mgNewton,
//     no divide): a 128/64 divide is a software routine on arm64.
internal fun d128_divide_tte(x: Decimal128, y: Decimal128): Decimal128 {
    val a = x.ubdLo64
    val xhi = d128_hi49(x)
    val b = y.ubdLo64
    if (!d128_bothFinite(x, y) || d128_hi49(y) != 0L || b == 0L || (a or xhi) == 0L) {
        return divideSlow_tte(x, y)
    }
    val signBit = (x.ubdHi64 xor y.ubdHi64) and (1L shl 49) // the quotient's sign, at bit 49
    val exp = d128_qExp(x) - d128_qExp(y) // the preferred exponent
    val db = digitLen_word(b)

    if (b == pow10_128_dw0(db - 1)) {
        // A power of ten.
        var q0 = a
        var q1 = xhi
        var e = exp - (db - 1)
        if (db > 1) {
            val ss = strip_s128sc_128(a, xhi, db - 1)
            q0 = ss.strippedDw0
            q1 = ss.strippedDw1
            e = e + ss.stripCount
        }
        if (e < -6176 || e > 6111) {
            return d128_divide_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
        }
        return Decimal128(q0, (e.toLong() shl 50) or signBit or q1)
    }

    // An exact quotient of one-word operands, without the long division
    // (GoUbdKernelGapWorkOrder.md L3). With b = 2^tb * 5^fb * g, b divides a * 10^j for some
    // j exactly when g divides a; the least such j is then max(tb - twos(a), fb - fives(a),
    // 0), and a * 10^j / b is the result at j places below the preferred exponent, already
    // stripped. An inexact division leaves at the test of g.
    if (xhi == 0L) {
        val tb = b.countTrailingZeroBits()
        // factorsOf5_64, written in: the count fb and g, b without its twos and fives.
        var g = b ushr tb
        var fb = 0
        while (true) {
            val m = g * -3689348814741910323L // 0xCCCCCCCCCCCCCCCD
            if (unsignedLT(0x3333333333333333L, m)) {
                break
            }
            g = m
            fb = fb + 1
        }
        if ((a.toULong() % g.toULong()) == 0UL) {
            val fa = factorsOf5UpTo_128(a, 0L, fb)
            val j = maxOf(maxOf(tb - a.countTrailingZeroBits(), fb - fa), 0)
            if (j <= 19) {
                val p10 = pow10_128_dw0(j)
                if (umulHi_64_64x64(a, p10) == 0L) {
                    val e = exp - j
                    if (e >= -6176 && e <= 6111) {
                        return Decimal128(((a * p10).toULong() / b.toULong()).toLong(), (e.toLong() shl 50) or signBit)
                    }
                }
            }
        }
    }

    // The dividend scaled by 10^k, three words, with k such that the quotient has 34
    // digits: lt is 1 when the dividend's leading digits are below the divisor's once both
    // are aligned.
    var n0: Long
    var n1: Long
    var n2: Long
    val k: Int
    if (xhi == 0L) {
        // One-word dividend: whichever coefficient is shorter is scaled by the difference
        // in digits, the other by 10^0.
        val e = db - digitLen_word(a)
        val ea = maxOf(e, 0)
        val eb = maxOf(-e, 0)
        val pa = pow10_128_dw0(ea)
        val pb = pow10_128_dw0(eb)
        val lt = borrow128(a * pa, umulHi_64_64x64(a, pa), b * pb, umulHi_64_64x64(b, pb))
        k = 33 + e + lt.toInt()
        var m = a
        var p = k
        if (k > 38) {
            // Past the last 128-bit power: a has at most digits(b) - 4 digits then, and
            // a * 10^(k - 38) fits one word.
            m = a * pow10_128_dw0(k - 38)
            p = 38
        }
        val t0 = pow10_128_dw0(p)
        val t1 = pow10_128_dw1(p)
        n0 = m * t0
        val h0 = umulHi_64_64x64(m, t0)
        val l1 = m * t1
        n2 = umulHi_64_64x64(m, t1)
        n1 = h0 + l1
        n2 += carry(n1, h0)
    } else {
        // Two-word dividend: it is the longer by e >= 0 digits, and the divisor scaled by
        // 10^e still fits two words.
        val e = digitLen_int_128(a, xhi) - db
        var t0 = pow10_128_dw0(e)
        var t1 = pow10_128_dw1(e)
        val bl = b * t0
        val bh = umulHi_64_64x64(b, t0) + b * t1
        val lt = borrow128(a, xhi, bl, bh)
        k = 33 - e + lt.toInt()
        t0 = pow10_128_dw0(k)
        t1 = pow10_128_dw1(k)
        val l00 = a * t0
        val h00 = umulHi_64_64x64(a, t0)
        val l01 = a * t1
        val h01 = umulHi_64_64x64(a, t1)
        val l10 = xhi * t0
        val h10 = umulHi_64_64x64(xhi, t0)
        n0 = l00
        val t = h00 + l01
        val c1 = carry(t, h00)
        n1 = t + l10
        val c2 = carry(n1, t)
        n2 = h01 + h10 + xhi * t1 + c1 + c2
    }
    val half = b ushr 1
    var t = n0 + half
    var c = carry(t, n0)
    n0 = t
    t = n1 + c
    c = carry(t, n1)
    n1 = t
    n2 += c

    // The quotient is below 2^113, so n2 < b: each step's quotient is one word.
    var q1: Long
    var q0: Long
    val rem: Long
    if ((b ushr 32) == 0L) {
        // 32 bits at a time: each partial dividend is below b * 2^32.
        val ub = b.toULong()
        var w = (n2 shl 32) or (n1 ushr 32)
        var qa = (w.toULong() / ub).toLong()
        w = ((w - qa * b) shl 32) or (n1 and 0xFFFFFFFFL)
        var qb = (w.toULong() / ub).toLong()
        w = ((w - qb * b) shl 32) or (n0 ushr 32)
        q1 = (qa shl 32) or qb
        qa = (w.toULong() / ub).toLong()
        w = ((w - qa * b) shl 32) or (n0 and 0xFFFFFFFFL)
        qb = (w.toULong() / ub).toLong()
        q0 = (qa shl 32) or qb
        rem = w - qb * b
    } else {
        val s = b.countLeadingZeroBits()
        val dn = b shl s
        val v = vReciprocal_64_64_mgNewton(dn)
        var st = divRem_q64r64_128x64x64_v_mg((n2 shl s) or shr64(n1, 64 - s), (n1 shl s) or shr64(n0, 64 - s), dn, v)
        q1 = st.quotDw0
        val r = st.remDw0
        st = divRem_q64r64_128x64x64_v_mg(r, n0 shl s, dn, v)
        q0 = st.quotDw0
        rem = st.remDw0 ushr s
    }

    var e = exp - k
    if (rem == half) {
        // Exact: the zeros the scale put in go, as far as the preferred exponent.
        // q * b = x * 10^k, so q has k - j trailing zeros to strip, with j the least power
        // for which b divides x * 10^j (see the one-word test above): one exact division
        // by 10^(k - j).
        val tb = b.countTrailingZeroBits()
        val fb = factorsOf5_64(b ushr tb)
        var tx = a.countTrailingZeroBits()
        if (a == 0L) {
            tx = 64 + xhi.countTrailingZeroBits()
        }
        val j = maxOf(maxOf(tb - tx, fb - factorsOf5UpTo_128(a, xhi, fb)), 0)
        // divExactPow10_128, written in: the factor 2^(k-j) a shift, the factor 5^(k-j) a
        // multiply by its inverse modulo 2^128.
        val sd = k - j
        val lo = shr64(q0, sd) or shl64(q1, 64 - sd)
        val hi = shr64(q1, sd)
        val i0 = inv5pow_128((sd shl 1) and 127)
        val i1 = inv5pow_128(((sd shl 1) or 1) and 127)
        q0 = lo * i0
        q1 = umulHi_64_64x64(lo, i0) + lo * i1 + hi * i0
        e = exp - j
    } else if (rem == 0L && (b and 1L) == 0L) {
        q0 = q0 and 1L.inv() // a tie: the even neighbour
    }
    if ((q1 == pow10_128_dw1(34) && q0 == pow10_128_dw0(34)) || e < -6176 || e > 6111) {
        return d128_divide_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    }
    return Decimal128(q0, (e.toLong() shl 50) or signBit or q1)
}

// divideSlow_tte is what d128_divide_tte's one-word path does not take. A two-word divisor
// (20 to 34 digits) with finite nonzero operands has the same scale, bias and reading of
// the remainder as the one-word path, with the division as two Moller-Granlund 3-by-2
// steps (Alg. 5). Everything else goes to d128_divide_rnd_ctxnull. It is a function of its
// own, reached from the one-word path's fallback, as in every port (in Go the other
// placements slowed the one-word bands).
internal fun divideSlow_tte(x: Decimal128, y: Decimal128): Decimal128 {
    val a = x.ubdLo64
    val xhi = d128_hi49(x)
    val b = y.ubdLo64
    val yhi = d128_hi49(y)
    if (!d128_bothFinite(x, y) || yhi == 0L || (a or xhi) == 0L) {
        return d128_divide_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    }
    val signBit = (x.ubdHi64 xor y.ubdHi64) and (1L shl 49)
    val exp = d128_qExp(x) - d128_qExp(y)
    val dx = digitLen_u128(a, xhi)
    val dy = digitLen_u128(b, yhi)
    // lt is 1 when x's leading digits are below y's once aligned: the shorter coefficient
    // is scaled by the difference, the other by 10^0.
    val e = dy - dx
    val ex = maxOf(e, 0)
    val ey = maxOf(-e, 0)
    var p0 = pow10_128_dw0(ex)
    var p1 = pow10_128_dw1(ex)
    val xl = a * p0
    val xh = umulHi_64_64x64(a, p0) + a * p1 + xhi * p0
    p0 = pow10_128_dw0(ey)
    p1 = pow10_128_dw1(ey)
    val yl = b * p0
    val yh = umulHi_64_64x64(b, p0) + b * p1 + yhi * p0
    val lt = borrow128(xl, xh, yl, yh)
    val k = 33 + e + lt.toInt()

    // n = x * 10^k, four words. Past the last 128-bit power, x takes the excess first: it
    // has at most dy - 4 digits then, so the product still fits two words.
    var ml = a
    var mh = xhi
    var kt = k
    if (k > 38) {
        p0 = pow10_128_dw0(k - 38)
        p1 = pow10_128_dw1(k - 38)
        ml = a * p0
        mh = umulHi_64_64x64(a, p0) + a * p1 + xhi * p0
        kt = 38
    }
    val t0 = pow10_128_dw0(kt)
    val t1 = pow10_128_dw1(kt)
    var n0 = ml * t0
    val h00 = umulHi_64_64x64(ml, t0)
    val l01 = ml * t1
    val h01 = umulHi_64_64x64(ml, t1)
    val l10 = mh * t0
    val h10 = umulHi_64_64x64(mh, t0)
    val l11 = mh * t1
    val h11 = umulHi_64_64x64(mh, t1)
    var t = h00 + l01
    var c1 = carry(t, h00)
    var n1 = t + l10
    var c2 = carry(n1, t)
    t = h01 + h10
    val c1b = carry(t, h01)
    var n2 = t + c1
    c1 = c1b or carry(n2, t)
    t = n2 + l11
    val c2b = carry(t, n2)
    n2 = t + c2
    c2 = c2b or carry(n2, t)
    var n3 = h11 + c1 + c2

    // Biased by half the divisor.
    val hl = (b ushr 1) or (yhi shl 63)
    val hh = yhi ushr 1
    t = n0 + hl
    var c = carry(t, n0)
    n0 = t
    t = n1 + hh
    val cb = carry(t, n1)
    n1 = t + c
    c = cb or carry(n1, t)
    t = n2 + c
    c = carry(t, n2)
    n2 = t
    n3 += c

    // Normalized: the divisor's top bit set (s >= 15, since yhi < 2^49), the dividend
    // shifted with it. The quotient is below 2^113, so the first step's quotient word is
    // below 2^49 and its precondition (n2:n1) < (v1:v0) holds.
    val s = yhi.countLeadingZeroBits()
    val rs = 64 - s
    val v1 = (yhi shl s) or (b ushr rs)
    val v0 = b shl s
    val vv = vReciprocal_64_128_mgNewton(v1, v0)
    var st = divRem_q64r128_192x128x64_v_mg((n3 shl s) or (n2 ushr rs), (n2 shl s) or (n1 ushr rs),
        (n1 shl s) or (n0 ushr rs), v1, v0, vv)
    var q1 = st.quotDw0
    st = divRem_q64r128_192x128x64_v_mg(st.remDw1, st.remDw0, n0 shl s, v1, v0, vv)
    var q0 = st.quotDw0
    val r0 = st.remDw0
    val r1 = st.remDw1
    val remLo = (r0 ushr s) or (r1 shl rs)
    val remHi = r1 ushr s
    var e2 = exp - k
    if (remLo == hl && remHi == hh) {
        // Exact: q * y = x * 10^k, so q has k - j trailing zeros to strip, j the least power
        // for which y divides x * 10^j.
        var ty = b.countTrailingZeroBits()
        if (b == 0L) {
            ty = 64 + yhi.countTrailingZeroBits()
        }
        var tx = a.countTrailingZeroBits()
        if (a == 0L) {
            tx = 64 + xhi.countTrailingZeroBits()
        }
        var yol = (b ushr (ty and 63)) or shl64(yhi, 64 - (ty and 63))
        var yoh = yhi ushr (ty and 63)
        if (ty >= 64) {
            yol = yhi ushr (ty - 64)
            yoh = 0L
        }
        val fy = factorsOf5UpTo_128(yol, yoh, 64)
        val j = maxOf(maxOf(ty - tx, fy - factorsOf5UpTo_128(a, xhi, fy)), 0)
        // divExactPow10_128, written in.
        val sd = k - j
        val lo = shr64(q0, sd) or shl64(q1, 64 - sd)
        val hi = shr64(q1, sd)
        val i0 = inv5pow_128((sd shl 1) and 127)
        val i1 = inv5pow_128(((sd shl 1) or 1) and 127)
        q0 = lo * i0
        q1 = umulHi_64_64x64(lo, i0) + lo * i1 + hi * i0
        e2 = exp - j
    } else if ((remLo or remHi) == 0L && (b and 1L) == 0L) {
        q0 = q0 and 1L.inv() // a tie: the even neighbour
    }
    if ((q1 == pow10_128_dw1(34) && q0 == pow10_128_dw0(34)) || e2 < -6176 || e2 > 6111) {
        return d128_divide_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    }
    return Decimal128(q0, (e2.toLong() shl 50) or signBit or q1)
}

// digitLen_word is the number of decimal digits of c (0 for 0): the estimate from the bit
// length is the count or one short, and it is short exactly when c - 10^t does not borrow.
internal fun digitLen_word(c: Long): Int {
    val t = (bitLen_u64(c) * 1233) shr 12
    return t + 1 - borrow(c, pow10_128_dw0(t)).toInt()
}

// factorsOf5_64 returns how many times 5 divides n (n != 0). n is a multiple of 5 exactly when n
// times the inverse of 5 modulo 2^64 is at most floor((2^64 - 1) / 5), and that product is
// then n / 5. (Kotlin returns one value: d128_divide_tte writes the loop in where it also
// needs n without its fives.)
internal fun factorsOf5_64(nIn: Long): Int {
    var n = nIn
    var c = 0
    while (true) {
        val m = n * -3689348814741910323L // 0xCCCCCCCCCCCCCCCD
        if (unsignedLT(0x3333333333333333L, m)) {
            return c
        }
        n = m
        c = c + 1
    }
}

// factorsOf5UpTo_128 returns how many times 5 divides (hi:lo), which is not zero, up to limit:
// the 128-bit form of factorsOf5_64's test.
internal fun factorsOf5UpTo_128(loIn: Long, hiIn: Long, limit: Int): Int {
    var lo = loIn
    var hi = hiIn
    var c = 0
    while (c < limit) {
        // m = (hi:lo) * (2^128 inverse of 5), modulo 2^128.
        val ml = lo * -3689348814741910323L
        val mh = umulHi_64_64x64(lo, -3689348814741910323L) + lo * -3689348814741910324L + hi * -3689348814741910323L
        if (unsignedLT(0x3333333333333333L, mh) || (mh == 0x3333333333333333L && unsignedLT(0x3333333333333333L, ml))) {
            return c
        }
        lo = ml
        hi = mh
        c = c + 1
    }
    return c
}

// A caller whose rounding direction is a variable: ties to even takes
// d128_divide_tte's word paths, every other direction the general body.
internal fun d128_divide_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    if (rnd == ROUND_TIES_TO_EVEN) {
        return d128_divide_tte(x, y)
    }
    return d128_divide_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_divide_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_divide_rnd_ctxnull(x, y, ctx.round, ctx)
}

// ----- divideInteger (never rounds: trunc(x/y) is exact or NaN/Inf) -----

// divideInteger never rounds -- `trunc(x/y)` is exact (or NaN/Inf), so there
// is no `_rnd`/`_tte` rung. `_ctxnull` is the general body; `_ctx` forwards
// with a flag sink, and the bare form forwards with none. Mirrors remainder.
internal fun d128_divideInteger(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_divideInteger_ctxnull(x, y, null)
}

internal fun d128_divideInteger_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_divideInteger_ctxnull(x, y, ctx)
}

internal fun d128_divide_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_divide_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    val resultSign = d128_signFlag(x) != d128_signFlag(y)
    if (d128_bothFinite(x, y)) {
        if (d128_isNotZero(x) && d128_isNotZero(y)) {
            return divFnzFnz_rnd_ctx(x, y, resultSign, rounding, ctxnull)
        }
        if (d128_isZero(x) && d128_isZero(y)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_ZERO_BY_ZERO)
        }
        if (d128_isZero(x)) {
            return d128_zero(resultSign, d128_qExp(x) - d128_qExp(y))
        }
        return ctxSignalDivByZero_ctxnull(ctxnull, resultSign)
    }
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    verify("") { d128_isInfinite(x) || d128_isInfinite(y) }
    if (d128_isInfinite(x) && d128_isInfinite(y)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_INF_BY_INF)
    }
    if (d128_isInfinite(y)) {
        return d128_zero(resultSign, -6176)
    }
    return d128_infinity(resultSign)
}

// ----- remainderTrunc / remainderNear -----

internal fun d128_remainderTrunc(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_remainderTrunc_ctxnull(x, y, null)
}

internal fun d128_remainderTrunc_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_remainderTrunc_ctxnull(x, y, ctx)
}

internal fun d128_remainderTrunc_ctxnull(x: Decimal128, y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_bothFinite(x, y)) {
        if (d128_isNotZero(x) && d128_isNotZero(y)) {
            return remainderTruncFnzFnz(x, y)
        }
        if (d128_isZero(x) && d128_isNotZero(y)) {
            return d128_zero(d128_signFlag(x), minOf(d128_qExp(x), d128_qExp(y)))
        }
        return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_BY_ZERO_IN_REMAINDER_OP)
    }
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    if (d128_isInfinite(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, INF_NUMERATOR_IN_REMAINDER_OP)
    }
    return x // x finite, y INF -> remainder is x
}

internal fun d128_remainderNear(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_remainderNear_ctxnull(x, y, null)
}

internal fun d128_remainderNear_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_remainderNear_ctxnull(x, y, ctx)
}

internal fun d128_remainderNear_ctxnull(x: Decimal128, y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_bothFinite(x, y)) {
        if (d128_isNotZero(x) && d128_isNotZero(y)) {
            return remainderNearFnzFnz(x, y)
        }
        if (d128_isZero(x) && d128_isNotZero(y)) {
            return d128_zero(d128_signFlag(x), minOf(d128_qExp(x), d128_qExp(y)))
        }
        return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_BY_ZERO_IN_REMAINDER_OP)
    }
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    if (d128_isInfinite(x)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, INF_NUMERATOR_IN_REMAINDER_OP)
    }
    return x
}

internal fun d128_divideInteger_ctxnull(x: Decimal128, y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_bothFinite(x, y)) {
        if (d128_isNotZero(x) && d128_isNotZero(y)) {
            return divIntFnzFnz_rnd_ctx(x, y, ctxnull)
        }
        val resultSign = d128_signFlag(x) != d128_signFlag(y)
        if (d128_isZero(x) && d128_isZero(y)) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_ZERO_BY_ZERO)
        }
        if (d128_isZero(x)) {
            return d128_zero(resultSign, 0) // 0 / y -> 0 (canonical integer)
        }
        return ctxSignalDivByZero_ctxnull(ctxnull, resultSign)
    }
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    val resultSign = d128_signFlag(x) != d128_signFlag(y)
    verify("") { d128_isInfinite(x) || d128_isInfinite(y) }
    if (d128_isInfinite(x) && d128_isInfinite(y)) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_INF_BY_INF)
    }
    if (d128_isInfinite(x)) {
        return d128_infinity(resultSign)
    }
    return d128_zero(resultSign, 0) // finite / INF -> 0
}

private fun divFnzFnz_rnd_ctx(x: Decimal128, y: Decimal128, resultSign: Boolean, rounding: Int, ctxnull: Context?): Decimal128 {
    // Power-of-ten divisor fast path (PT). When y is a power of ten,
    // x / y = Cx * 10^(qExp(x) - qExp(y) - m) is exact and coefficient-preserving
    // (m = digitLen(y) - 1), so skip the dividend scale + 256/128 divide and reuse
    // the exact trailing-zero strip + finalize. "Divisor coefficient is a power of ten"
    // is cohort-invariant, so one dword compare detects every representation of y.
    val m = d128_digitLen(y) - 1
    val yCoeff = d128_u128(y)
    val qPreferred = d128_qExp(x) - d128_qExp(y)
    if (yCoeff.dw0 == pow10_128_dw0(m) && yCoeff.dw1 == pow10_128_dw1(m)) {
        return divPow10Divisor_rnd_ctx(x, resultSign, qPreferred, m, rounding, ctxnull)
    }

    // CD-width divisor (digitLen(y) <= 4, so m <= 3). Two sub-paths:
    //   (a) integer-exact: xCoeff / yCoeff has remainder 0, so qI already sits at the preferred
    //       exponent as the canonical cohort member -- return it directly, no scale and
    //       no trailing-zero strip. This is the ET band: one 128/64 divide.
    //   (b) inexact: the scaled dividend is exactly 34 + digitLen(y) <= 38 digits, so it
    //       fits 128 bits, and the divisor fits 64 bits -- the whole correctly-rounded
    //       result is a single 128/64 on the scaled numerator. This is the WD/XD
    //       scaled-numerator path (below) narrowed to 128-bit width; it stays 128 bits
    //       throughout rather than widening the dividend to 256 for a full-width divide.
    if (m <= 3) {
        val xCoeff = d128_u128(x)
        val qint = divRem_q128r64_128x64(xCoeff.dw0, xCoeff.dw1, yCoeff.dw0)
        if (qint.remDw0 == 0L && !isZero_bool_128(qint.quotDw0, qint.quotDw1)) {
            return finalize_128_ctxnull(
                resultSign, qPreferred,
                fromLoHi_128_64x64(qint.quotDw0, qint.quotDw1),
                RESIDUE_EXACT, rounding, ctxnull
            )
        }
        val digitLenDeltaCD = d128_digitLen(x) - (m + 1)
        val numeratorScaleCD = 34 - digitLenDeltaCD
        verify("") { numeratorScaleCD > 0 }
        val scaledNumCD = mulPow10_128_128(x.ubdLo64, d128_hi49(x), numeratorScaleCD)
        val qr = divRem_q128r64_128x64(scaledNumCD.dw0, scaledNumCD.dw1, yCoeff.dw0)
        val residueCD = residueFromRemainderDivisor_64(qr.remDw0, yCoeff.dw0)
        var qZcd = qPreferred - numeratorScaleCD
        var coefficientCD = fromLoHi_128_64x64(qr.quotDw0, qr.quotDw1)
        if (residueCD == RESIDUE_EXACT && qZcd < qPreferred) {
            val ss = strip_s128sc_128(coefficientCD.dw0, coefficientCD.dw1, qPreferred - qZcd)
            coefficientCD = U128(ss.strippedDw0, ss.strippedDw1)
            qZcd += ss.stripCount
        }
        return finalize_128_ctxnull(
            resultSign, qZcd, coefficientCD, residueCD, rounding, ctxnull
        )
    }

    val digitLenDelta = d128_digitLen(x) - (m + 1)
    val numeratorScale = 34 - digitLenDelta
    verify("") { numeratorScale > 0 }

    val scaledNumerator = mulPow10_256_128(x.ubdLo64, d128_hi49(x), numeratorScale)
    val qr = u256DivResidue_128(scaledNumerator, yCoeff)
    val quot = fromLoHi_128_64x64(qr.quotDw0, qr.quotDw1)
    val residue = qr.residue

    var qZ = qPreferred - numeratorScale
    var coefficient = quot

    if (residue == RESIDUE_EXACT && qZ < qPreferred) {
        val ss = strip_s128sc_128(coefficient.dw0, coefficient.dw1, qPreferred - qZ)
        coefficient = U128(ss.strippedDw0, ss.strippedDw1)
        qZ += ss.stripCount
    }

    return finalize_128_ctxnull(resultSign, qZ, coefficient, residue, rounding, ctxnull)
}

// PT fast path: divide by a power of ten (value 10^(m + qExp(y))).
// The result is exact and keeps the dividend's coefficient: `Cx * 10^(qPreferred - m)`,
// where `qPreferred = qExp(x) - qExp(y)`. As in the general exact case, the natural
// exponent sits `m` below the preferred exponent, so strip up to `m` trailing zeros
// from `Cx` back toward it (no-op when `Cx` has none), then let `finalize` apply the
// usual range/clamp/subnormal handling. Never rounds.
private fun divPow10Divisor_rnd_ctx(x: Decimal128, resultSign: Boolean, qPreferred: Int, m: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    var qZ = qPreferred - m
    var coefficient = d128_u128(x)
    if (m > 0) {
        val ss = strip_s128sc_128(coefficient.dw0, coefficient.dw1, m)
        coefficient = U128(ss.strippedDw0, ss.strippedDw1)
        qZ += ss.stripCount
    }
    return finalize_128_ctxnull(resultSign, qZ, coefficient, RESIDUE_EXACT, rounding, ctxnull)
}

private fun divIntFnzFnz_rnd_ctx(x: Decimal128, y: Decimal128, ctxnull: Context?): Decimal128 {
    val q1 = d128_divide_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, null) // quiet
    verify("") { d128_isFinite(q1) }
    // Round to integral toward zero (drop the fractional part).
    val q2 = d128_roundToIntegralTowardZeroSignalInexact_ctxnull(q1, null)
    verify("") { d128_isFinite(q2) }
    val q2Q = d128_qExp(q2)
    verify("") { q2Q >= 0 }
    if (q2Q == 0) {
        return q2
    }
    if (d128_isZero(q2)) {
        return d128_zero(d128_signFlag(q2), 0)
    }
    val zQ = q2Q
    val digitLen = d128_digitLen(q2)
    val headroom = 34 - digitLen
    if (headroom < zQ) {
        return ctxSignalInvalidOperation_ctxnull(ctxnull, DIV_INT_OVERFLOWS_COEFFICIENT)
    }
    return decimalFNZ_128(d128_signFlag(q2), 0, mulPow10_128_128(q2.ubdLo64, d128_hi49(q2), zQ))
}

// RemainderExactWorkOrder.md §2. Both remainders are exact for every finite
// non-zero x and y, however large the quotient x/y (IEEE 754-2019 §5.3.1).
// Everything happens on coefficients at the common exponent
// e = min(qExp(x), qExp(y)):
//
//   X = |x|'s coefficient at e,  h = |y|'s coefficient at e,  r2 = X mod 2h
//
// r2 gives both the truncated remainder (r2 or r2 - h) and the parity of the
// truncated quotient (odd iff r2 >= h), which remainderNear needs for ties.
// When qExp(x) > qExp(y), X = xCoeff * 10^k is never formed: r2 = xCoeff * (10^k mod 2h)
// mod 2h. No quotient is ever formed, and the result's coefficient is below h
// (or below xCoeff when qExp(x) < qExp(y)), so it always fits 34 digits at e.
// Signs are applied last: the result takes the sign of x, or its negation
// when remainderNear rounds the quotient away from zero.

// Whether qExp(x) < qExp(y) and the digit lengths alone show |y| > 2|x|:
// both quotients are 0 and both remainders are x itself.
private fun remQuotientIsZero(x: Decimal128, y: Decimal128): Boolean {
    val d = d128_qExp(y) - d128_qExp(x)
    return (d > 0) && (d128_digitLen(y) + d > d128_digitLen(x) + 1)
}

// h: |y|'s coefficient at e = min(qExp(x), qExp(y)). Below 10^35 once
// remQuotientIsZero has been ruled out.
private fun remDivisorAtMinExp(x: Decimal128, y: Decimal128): U128 {
    val d = d128_qExp(y) - d128_qExp(x)
    if (d <= 0) {
        return d128_u128(y)
    }
    verify("") { d <= 34 }
    return mulPow10_128_128(y.ubdLo64, d128_hi49(y), d)
}

// a mod m.
private fun remMod(a: U128, m: U128): U128 {
    val qr = u256DivRem_128(U256(a.dw0, a.dw1, 0L, 0L), m)
    return fromLoHi_128_64x64(qr.remDw0, qr.remDw1)
}

// (a * b) mod m. The caller guarantees a * b / m < 2^128 (the u256DivRem_128
// contract): here always a < 2^128 and b < m, or a, b < m.
private fun remMulMod(a: U128, b: U128, m: U128): U128 {
    val p = mul_256_128x128(a.dw0, a.dw1, b.dw0, b.dw1)
    val qr = u256DivRem_128(p, m)
    return fromLoHi_128_64x64(qr.remDw0, qr.remDw1)
}

// 10^k mod m, k in 1...12287, m >= 2. k <= 38 reads the table; larger k
// runs left-to-right over 5-bit windows of k: acc <- acc^32 * 10^w mod m.
// Each squaring has acc < m, and each window multiply has 10^w < 2^103, so
// every quotient stays below 2^128.
private fun remPow10Mod(k: Int, m: U128): U128 {
    if (k <= 38) {
        return remMod(pow10U128(k), m)
    }
    var shift = 0
    while ((k shr shift) > 31) {
        shift += 5
    }
    var acc = remMod(pow10U128(k shr shift), m)
    while (shift > 0) {
        shift -= 5
        var i = 0
        while (i < 5) {
            acc = remMulMod(acc, acc, m)
            i += 1
        }
        val w = (k shr shift) and 31
        if (w != 0) {
            acc = remMulMod(pow10U128(w), acc, m)
        }
    }
    return acc
}

// r2 = X mod 2h, X = |x|'s coefficient at e = min(qExp(x), qExp(y)).
private fun remCoeffMod2H(x: Decimal128, y: Decimal128, h: U128): U128 {
    val m = shl_128_128(h.dw0, h.dw1, 1)
    val k = d128_qExp(x) - d128_qExp(y)
    if (k <= 0) {
        return remMod(d128_u128(x), m)
    }
    return remMulMod(d128_u128(x), remPow10Mod(k, m), m)
}

// The finite result sign * r * 10^e; a zero r gives a zero of that sign.
private fun remResult(sign: Boolean, e: Int, r: U128): Decimal128 {
    if (isZero_bool_128(r.dw0, r.dw1)) {
        return d128_zero(sign, e)
    }
    return decimalFNZ_128(sign, e, r)
}

// x - trunc(x/y) * y, exact.
private fun remainderTruncFnzFnz(x: Decimal128, y: Decimal128): Decimal128 {
    if (remQuotientIsZero(x, y)) {
        return x
    }
    val h = remDivisorAtMinExp(x, y)
    val r2 = remCoeffMod2H(x, y, h)
    val e = minOf(d128_qExp(x), d128_qExp(y))
    if (cmp_int_128x128(r2.dw0, r2.dw1, h.dw0, h.dw1) >= 0) {
        return remResult(d128_signFlag(x), e, sub_128_128x128(r2.dw0, r2.dw1, h.dw0, h.dw1))
    }
    return remResult(d128_signFlag(x), e, r2)
}

// x - n * y, n = x/y rounded to the nearest integer, ties to even; exact.
private fun remainderNearFnzFnz(x: Decimal128, y: Decimal128): Decimal128 {
    if (remQuotientIsZero(x, y)) {
        return x
    }
    val h = remDivisorAtMinExp(x, y)
    val r2 = remCoeffMod2H(x, y, h)
    val e = minOf(d128_qExp(x), d128_qExp(y))
    val truncIsOdd = (cmp_int_128x128(r2.dw0, r2.dw1, h.dw0, h.dw1) >= 0)
    val r = if (truncIsOdd) sub_128_128x128(r2.dw0, r2.dw1, h.dw0, h.dw1) else r2
    // Round the quotient away from zero when r > h/2, or r == h/2 and the
    // truncated quotient is odd: the remainder becomes -(h - r), 0 < h - r < h.
    val twoR = shl_128_128(r.dw0, r.dw1, 1)
    val cmp = cmp_int_128x128(twoR.dw0, twoR.dw1, h.dw0, h.dw1)
    if ((cmp > 0) || ((cmp == 0) && truncIsOdd)) {
        return decimalFNZ_128(!d128_signFlag(x), e, sub_128_128x128(h.dw0, h.dw1, r.dw0, r.dw1))
    }
    return remResult(d128_signFlag(x), e, r)
}
