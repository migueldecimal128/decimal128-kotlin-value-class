// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.MAGNITUDE_SUBTRACTION_OF_INFINITIES
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.isLt_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.subAbs_d128swap_128x128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.Diff128Swap
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.recip10_128_m
import com.decimal128.kotlin.internal.primitive.recip10_128_s

// IEEE 754 add. `d128_add_rnd_ctxnull` is the general body; the `_tte` (bare), `_rnd`,
// and `_ctx` forms are thin specializations of it (rounding/ctx folded in). Its fast
// entry returns directly, with no rounding and no flags, for the same sign, the same
// exponent and a coefficient sum that fits in 112 bits; every other case tail-calls
// the out-of-line `d128_add_slow_rnd_ctxnull`. Subtract reaches the shared
// `addFnzFnz_rnd_ctxnull` for its aligned magnitude-add subcase.

// The ties-to-even add without a context. One exponent and one sign, coefficients of one
// word: the sum and its carry into x's high word, small enough for HotSpot to inline into
// the caller as Kotlin's other fast entries are. Everything else goes to d128_add_slow_tte.
// Go writes both into one frame (GoUbdKernelGapWorkOrder.md L4, L5).
internal fun d128_add_tte(x: Decimal128, y: Decimal128): Decimal128 {
    val xHi = x.ubdHi64
    if (((xHi xor y.ubdHi64) or (xHi shl 15)) == 0L) {
        val xLo = x.ubdLo64
        val lo = xLo + y.ubdLo64
        return Decimal128(lo, xHi + carry(lo, xLo))
    }
    return d128_add_slow_tte(x, y)
}

// The ties-to-even add past its first path: the shared body addSub_slow_tte.
internal fun d128_add_slow_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return addSub_slow_tte(x, y, false)
}

private const val ADDSUB_SIGN: Long = 1L shl 49
private const val ADDSUB_HI49: Long = (1L shl 49) - 1L
private const val ADDSUB_EXP_MASK: Long = ((1L shl 50) - 1L).inv() // the qExp field of a high word

// The ties-to-even add and subtract without a context past their inline first path
// (GoUbdKernelGapWorkOrder.md L4, L5): one body for d128_add_slow_tte and
// d128_subtract_slow_tte. Go writes the body twice (its inliner stops at cost 80); Kotlin
// shares it. isSub flips y's sign (x - y = x + (-y)) and picks the subtract slow entry.
//
// The word paths take two finite operands with one-word coefficients (their high words
// hold no coefficient bits, which also excludes the specials): one exponent (a sum, or a
// difference chosen by a select), or exponents at most 19 apart. There the operand with
// the larger exponent is scaled by 10^gap, one 64x64 multiply, and the other added or
// subtracted: no magnitude comparison and no digit count. The result is at the smaller
// exponent, the preferred one, so it is exact; one that needs 35 digits or more (it would
// round) goes on. An exact cancellation is +0, as rounding ties to even gives. Then
// coefficients of up to two words at one exponent: the two-word sum, or the two-word
// difference chosen by selects, which cannot reach 10^34. Then those whose exponents are
// close enough that the scaled operand still has at most 34 digits: the same arithmetic in
// two words, also exact. Then the rounding case (L5). Everything else goes to the general slow entry, which gets y itself:
// a NaN y never reaches the paths here (its high word holds coefficient bits), so
// subtract's flip never changes which NaN is returned.
internal fun addSub_slow_tte(x: Decimal128, y: Decimal128, isSub: Boolean): Decimal128 {
    val xh = x.ubdHi64
    val yh = if (isSub) (y.ubdHi64 xor ADDSUB_SIGN) else y.ubdHi64
    val xl = x.ubdLo64
    val yl = y.ubdLo64
    // One exponent and one sign with one-word coefficients (the sum and its carry) is
    // taken by the inline entry (d128_add_tte, d128_subtract_tte) before this.
    if (((xh or yh) shl 15) == 0L) {
        // Both coefficients one word (which excludes the specials).
        if (((xh xor yh) ushr 50) == 0L) {
            // One exponent, opposite signs: the difference that did not borrow, chosen by a
            // select (either way about half the time). An exact zero is +0.
            val bw = borrow(xl, yl)
            val dv = if (bw != 0L) yl - xl else xl - yl
            var sgn = (xh xor (bw shl 49)) and ADDSUB_SIGN
            if (dv == 0L) {
                sgn = 0L
            }
            return Decimal128(dv, (xh and ADDSUB_SIGN.inv()) or sgn)
        }
        // a has the larger exponent (the high words order by it), b the other, whose
        // exponent is the result's. Which one it is goes with the kind of data, so it is a
        // branch.
        val swap = xh < yh
        val al = if (swap) yl else xl
        val bl = if (swap) xl else yl
        val ah = if (swap) yh else xh
        val bh = if (swap) xh else yh
        // A zero a with b not zero: the exact sum is b as it is, whose exponent is the
        // smaller, the preferred one (a zero line plus an amount, as in the tax
        // application). Tested here, where only the gap path pays for it, and not on
        // entry, where every slow add and subtract would. Two zeros go on below: the
        // difference gives +0 for opposite signs, and the sum keeps a shared sign.
        if (al == 0L && bl != 0L) {
            return Decimal128(bl, bh)
        }
        val gap = (ah shr 50) - (bh shr 50)
        if (gap <= 19L) {
            val p10 = pow10_128_dw0(gap.toInt())
            var lo = al * p10
            var hi = umulHi_64_64x64(al, p10)
            var sign = ah and ADDSUB_SIGN
            if (((ah xor bh) and ADDSUB_SIGN) == 0L) {
                val t = lo + bl
                hi += carry(t, lo)
                lo = t
            } else {
                // a * 10^gap - b is negative only when a * 10^gap is below 2^64: then b's
                // magnitude, the larger, less it, by a select.
                val b0 = borrow(lo, bl)
                val d = lo - bl
                val bw = borrow(hi, b0)
                hi = hi - b0
                lo = d
                if (bw != 0L) {
                    lo = -d
                    hi = 0L
                    sign = sign xor ADDSUB_SIGN
                }
                if ((hi or lo) == 0L) {
                    sign = 0L // an exact cancellation: +0
                }
            }
            // Below 10^34: the borrow of the subtraction.
            if (borrow128(lo, hi, pow10_128_dw0(34), pow10_128_dw1(34)) != 0L) {
                return Decimal128(lo, (bh and ADDSUB_EXP_MASK) or sign or hi)
            }
        }
    }
    if (d128_bothFinite(x, y)) {
        // Coefficients of up to two words, exponents close enough that the one with the
        // larger exponent, scaled to the other's, still has at most 34 digits: the sum or
        // difference is exact at the smaller exponent, the preferred one, unless it reaches
        // 10^34.
        if (((xh xor yh) ushr 49) == 0L) {
            // One exponent and one sign: the two-word sum, exact below 10^34.
            val lo = xl + yl
            val hi = (xh and ADDSUB_HI49) + (yh and ADDSUB_HI49) + carry(lo, xl)
            if (borrow128(lo, hi, pow10_128_dw0(34), pow10_128_dw1(34)) != 0L) {
                return Decimal128(lo, (xh and ADDSUB_HI49.inv()) or hi)
            }
        } else if (((xh xor yh) ushr 50) == 0L) {
            // One exponent, opposite signs: the two-word difference that did not borrow,
            // chosen by selects. Its magnitude is at most the larger operand's, below 10^34,
            // so it is exact: no digit count and no 10^34 check. An exact zero is +0.
            val x1 = xh and ADDSUB_HI49
            val y1 = yh and ADDSUB_HI49
            val b0 = borrow(xl, yl)
            val l0 = xl - yl
            val hd = x1 - y1
            val b = borrow(x1, y1) or borrow(hd, b0) // y's magnitude was the larger
            val h0 = hd - b0
            val nl = -l0
            val nh = -h0 - (if (l0 != 0L) 1L else 0L)
            val lo = if (b != 0L) nl else l0
            val hi = if (b != 0L) nh else h0
            var sign = (xh xor (b shl 49)) and ADDSUB_SIGN
            if ((hi or lo) == 0L) {
                sign = 0L // an exact cancellation: +0
            }
            return Decimal128(lo, (xh and ADDSUB_EXP_MASK) or sign or hi)
        }
        val swap = xh < yh
        val al = if (swap) yl else xl
        val bl = if (swap) xl else yl
        val ah = if (swap) yh else xh
        val bh = if (swap) xh else yh
        val a1 = ah and ADDSUB_HI49
        val b1 = bh and ADDSUB_HI49
        val gap = ((ah shr 50) - (bh shr 50)).toInt()
        var da = 0 // a's digits; a gap of 0 always fits, so it is not counted then
        if (gap != 0) {
            da = digitLen_u128(al, a1)
        }
        if (gap <= 34 - da) {
            val t0 = pow10_128_dw0(gap)
            val t1 = pow10_128_dw1(gap)
            var lo = al * t0
            var hi = umulHi_64_64x64(al, t0) + al * t1 + a1 * t0
            var sign = ah and ADDSUB_SIGN
            if (((ah xor bh) and ADDSUB_SIGN) == 0L) {
                val t = lo + bl
                hi = hi + b1 + carry(t, lo)
                lo = t
            } else {
                val b0 = borrow(lo, bl)
                val l0 = lo - bl
                val hd = hi - b1
                val b = borrow(hi, b1) or borrow(hd, b0)
                val h0 = hd - b0
                // A borrow means b's magnitude was the larger: the negation and b's sign, by
                // selects (the borrow goes either way on aligned data).
                val nl = -l0
                val nh = -h0 - (if (l0 != 0L) 1L else 0L)
                lo = if (b != 0L) nl else l0
                hi = if (b != 0L) nh else h0
                sign = sign xor (b shl 49)
                if ((hi or lo) == 0L) {
                    sign = 0L // an exact cancellation: +0
                }
            }
            if (borrow128(lo, hi, pow10_128_dw0(34), pow10_128_dw1(34)) != 0L) {
                return Decimal128(lo, (bh and ADDSUB_EXP_MASK) or sign or hi)
            }
        } else if (da != 0) {
            // The result rounds (GoUbdKernelGapWorkOrder.md L5). a is scaled to 34 digits,
            // p = a * 10^m, and the result is p + or - b / 10^d at the exponent
            // exp = bExp + d. b / 10^d is rounded half up by adding half of 10^d first: q,
            // and the remainder rb of b + half, which is 0 exactly at a tie. Past d = 34, b is
            // below half a unit: q = 0 and it only says the result is inexact.
            val m = 34 - da
            val dd = gap - m
            var exp = (bh shr 50).toInt() + dd
            val t0 = pow10_128_dw0(m)
            val t1 = pow10_128_dw1(m)
            var sl = al * t0
            var sh = umulHi_64_64x64(al, t0) + al * t1 + a1 * t0
            var q0 = 0L
            var q1 = 0L
            var rb0 = 1L
            var rb1 = 0L
            var h0 = 0L
            var h1 = 0L
            if (dd <= 34) {
                val d0 = pow10_128_dw0(dd)
                val d1 = pow10_128_dw1(dd)
                h0 = (d0 ushr 1) or (d1 shl 63)
                h1 = d1 ushr 1
                val tl = bl + h0
                val th = b1 + h1 + carry(tl, bl)
                // (th:tl) / 10^d by the reciprocal (FinalizeTte), written in.
                val rsv = recip10_128_s(dd and 63)
                val rsh = rsv and 63
                var v0 = (tl ushr rsh) or shl64(th, 64 - rsh)
                var v1 = th ushr rsh
                if (rsv >= 64) {
                    v0 = th ushr rsh
                    v1 = 0L
                }
                val m0 = recip10_128_m((dd shl 1) and 127)
                val m1 = recip10_128_m(((dd shl 1) or 1) and 127)
                val g00 = umulHi_64_64x64(v0, m0)
                val f01 = v0 * m1
                val g01 = umulHi_64_64x64(v0, m1)
                val f10 = v1 * m0
                val g10 = umulHi_64_64x64(v1, m0)
                val f11 = v1 * m1
                val g11 = umulHi_64_64x64(v1, m1)
                val mid = g00 + f01
                val k1 = carry(mid, g00)
                val k2 = carry(mid + f10, mid)
                var t = g01 + g10
                var c1 = carry(t, g01)
                q0 = t + k1
                c1 = c1 or carry(q0, t)
                t = q0 + f11
                var c2 = carry(t, q0)
                q0 = t + k2
                c2 = c2 or carry(q0, t)
                q1 = g11 + c1 + c2
                val pl = q0 * d0
                val ph = umulHi_64_64x64(q0, d0) + q0 * d1 + q1 * d0
                rb0 = tl - pl
                rb1 = th - ph - borrow(tl, pl)
                val ge = 1L xor borrow128(rb0, rb1, d0, d1) // 1 when the remainder reaches 10^d
                t = q0 + ge
                q1 += carry(t, q0)
                q0 = t
                val s0 = d0 and -ge
                val s1 = d1 and -ge
                val nr0 = rb0 - s0
                rb1 = rb1 - s1 - borrow(rb0, s0)
                rb0 = nr0
            }
            val tie = (rb0 or rb1) == 0L
            val sign = ah and ADDSUB_SIGN // p is the larger magnitude
            if (((ah xor bh) and ADDSUB_SIGN) == 0L) {
                var t = sl + q0
                sh = sh + q1 + carry(t, sl)
                sl = t
                if (borrow128(sl, sh, pow10_128_dw0(34), pow10_128_dw1(34)) == 0L) {
                    // 35 digits: round once more, at exp + 1, from the truncated sum (less
                    // the unit q's rounding added) and whether anything below it is nonzero.
                    val lt = borrow128(rb0, rb1, h0, h1)
                    if (dd <= 34 && lt != 0L) {
                        sh -= borrow(sl, 1L)
                        sl = sl - 1L
                    }
                    val sticky = dd > 34 || rb0 != h0 || rb1 != h1
                    val w = divRemPow10_recip128(sl, sh, 1)
                    sl = w.q0
                    sh = w.q1
                    val u = w.r0
                    if (u > 5L || (u == 5L && (sticky || (sl and 1L) != 0L))) {
                        t = sl + 1L
                        sh += carry(t, sl)
                        sl = t
                    }
                    exp = exp + 1
                } else if (tie) {
                    sl = sl and 1L.inv() // a tie: the even neighbour
                }
            } else {
                var t = sl - q0
                sh = sh - q1 - borrow(sl, q0)
                sl = t
                if (tie) {
                    // p - b / 10^d lies halfway between s and s + 1: the even one.
                    t = sl + (sl and 1L)
                    sh += carry(t, sl)
                    sl = t
                }
                if (borrow128(pow10_128_dw0(33), pow10_128_dw1(33), sl, sh) == 0L) {
                    // At most 10^33: a digit was lost to the scale. For d up to 4 the exact
                    // difference at bExp still fits two words; it is rounded to 34 digits
                    // from there.
                    if (dd > 4) {
                        return slowAddSub(x, y, isSub)
                    }
                    val g0 = pow10_128_dw0(gap)
                    val g1 = pow10_128_dw1(gap)
                    val gl = al * g0
                    val gh = umulHi_64_64x64(al, g0) + al * g1 + a1 * g0
                    sl = gl - bl
                    sh = gh - b1 - borrow(gl, bl)
                    exp = (bh shr 50).toInt()
                    val j = digitLen_u128(sl, sh) - 34
                    if (j > 0) {
                        val j0 = pow10_128_dw0(j)
                        val j1 = pow10_128_dw1(j)
                        val hj = (j0 ushr 1) or (j1 shl 63)
                        t = sl + hj
                        sh = sh + (j1 ushr 1) + carry(t, sl)
                        sl = t
                        val w = divRemPow10_recip128(sl, sh, j)
                        sl = w.q0
                        sh = w.q1
                        if ((w.r0 or w.r1) == 0L) {
                            sl = sl and 1L.inv() // a tie: the even neighbour
                        }
                        exp = exp + j
                    }
                }
            }
            if (borrow128(sl, sh, pow10_128_dw0(34), pow10_128_dw1(34)) != 0L && exp <= 6111) {
                return Decimal128(sl, (exp.toLong() shl 50) or sign or sh)
            }
        }
    }
    return slowAddSub(x, y, isSub)
}

private fun slowAddSub(x: Decimal128, y: Decimal128, isSub: Boolean): Decimal128 {
    return if (isSub) d128_subtract_slow_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
    else d128_add_slow_rnd_ctxnull(x, d128_signFlag(y), y, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_add_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_add_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_add_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_add_rnd_ctxnull(x, y, ctx.round, ctx)
}

// Fast entry: same sign and exponent, and both coefficients below 2^64,
// returns directly (no rounding, no flags). Every other case tail-calls the
// out-of-line d128_add_slow_rnd_ctxnull.
internal fun d128_add_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // One test: (xHi ^ yHi) | xHi << 15 == 0 holds exactly when the high words
    // are equal (same qExp and sign) and hold no coefficient bits, which also
    // excludes the non-finite values (their coefficient bits are set).
    val xHi = x.ubdHi64
    if (((xHi xor y.ubdHi64) or (xHi shl 15)) == 0L) {
        // The sum is below 2^65, so canonical; its carry goes into x's high
        // word, whose qExp and sign carry through unchanged. One-word
        // arithmetic on longs: the low words carry exactly when the sum is
        // unsigned-below xLo (ULong compare: Long.compareUnsigned on the JVM).
        val xLo = x.ubdLo64
        val lo = xLo + y.ubdLo64
        val carry = if (lo.toULong() < xLo.toULong()) 1L else 0L
        return Decimal128(lo, xHi + carry)
    }
    if (rounding == ROUND_TIES_TO_EVEN && ctxnull == null) {
        // A caller whose rounding direction is a variable: ties to even without a
        // context takes d128_add_tte's word paths (its inline test is the one above).
        return d128_add_slow_tte(x, y)
    }
    if (rounding >= ROUND_05_UP) {
        // Checked here, not in the slow entry, so that entry stays as it was.
        return d128_addViaTowardZero_ctxnull(x, y, rounding, ctxnull)
    }
    return d128_add_slow_rnd_ctxnull(x, d128_signFlag(y), y, rounding, ctxnull)
}

// Slow entry: the non-finite, zero, and general finite-nonzero cases. Kept out
// of line so the fast entry stays small.
internal fun d128_add_slow_rnd_ctxnull(x: Decimal128, ySign: Boolean, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // ySign is y's addend sign as add sees it; subtract reaches here via a negated
    // sign (no alloc).
    // Aligned operands whose coefficients sum below 2^112, ahead of the cold
    // ladder. hi49Sum fitting in 48 bits proves BOTH operands finite (nonfinite
    // coefficients are >= 10^34, whose bit 48 is set). x's sign and the
    // threaded ySign decide: the same sign adds the two-word coefficients;
    // otherwise the magnitudes subtract. Both coefficients are canonical and
    // unscaled, so the difference is < 10^34 and packs raw; swapped means
    // |x| < |y|, and the result takes the larger magnitude's sign (x's UBD sign
    // is authentic; flip it on swap). Mirror of the subtract slow entry's first
    // test.
    val xHi49 = d128_hi49(x)
    val yHi49 = d128_hi49(y)
    val hi49Sum = xHi49 + yHi49
    if (ushr_64_64(hi49Sum, 48) == 0L && d128_qExp(x) == d128_qExp(y)) {
        if (d128_signFlag(x) == ySign) {
            // Same sign, coefficients of up to 112 bits: the two-word sum.
            // hi49Sum < 2^48, so the sum never carries into the qExp field and
            // x's qExp and sign carry through in its high word.
            val sum = add_128_128x128(x.ubdLo64, x.ubdHi64, y.ubdLo64, yHi49)
            return Decimal128(sum.dw0, sum.dw1)
        }
        val ds = subAbs_d128swap_128x128(x.ubdLo64, xHi49, y.ubdLo64, yHi49)
        if (isZero_bool_128(ds.diffDw0, ds.diffDw1)) {
            return d128_zero(rounding == ROUND_TOWARD_NEGATIVE, d128_qExp(x))
        }
        val resultQExpAndSignBit = d128_qExpAndSignBit(x) xor (if (ds.swap) 1L else 0L)
        return Decimal128(resultQExpAndSignBit, U128(ds.diffDw0, ds.diffDw1))
    }
    if (d128_isNotFinite(x) || d128_isNotFinite(y)) {
        return addNonFinite_rnd_ctx_internal_ctxnull(x, ySign, y, ctxnull)
    }
    if (d128_isZero(x)) {
        if (d128_isZero(y)) {
            val resultSign =
                (d128_signFlag(x) && ySign)
                || (d128_signFlag(x) != ySign && rounding == ROUND_TOWARD_NEGATIVE)
            return d128_zero(resultSign, minOf(d128_qExp(x), d128_qExp(y)))
        }
        return preferMinimumQExp_exact_internal(ySign, y, d128_qExp(x))
    }
    if (d128_isZero(y)) {
        return preferMinimumQExp_exact_internal(d128_signFlag(x), x, d128_qExp(y))
    }
    return addFnzFnz_rnd_ctxnull(x, ySign, y, rounding, ctxnull)
}

// Finite-nonzero + finite-nonzero add core: nearly aligned operands are
// aligned exactly, the rest go to the unaligned kernels. Subtract delegates
// here through subtract(x, y) = add(x, negate(y)), so it is module-internal
// rather than file-private.
internal fun addFnzFnz_rnd_ctxnull(x: Decimal128, ySign: Boolean, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val qAligned = minOf(d128_qExp(x), d128_qExp(y))
    val absXShift = d128_qExp(x) - qAligned // one of these is zero
    val absYShift = d128_qExp(y) - qAligned // one of these is zero
    if (absXShift + absYShift <= 4) {
        // exponents nearly aligned: align without overflowing 128 bits.
        val xCoeffAligned = if (absXShift == 0) {
            U128(x.ubdLo64, d128_hi49(x))
        } else {
            mulPow10_128_128(x.ubdLo64, d128_hi49(x), absXShift)
        }
        val yCoeffAligned = if (absYShift == 0) {
            U128(y.ubdLo64, d128_hi49(y))
        } else {
            mulPow10_128_128(y.ubdLo64, d128_hi49(y), absYShift)
        }

        val resultSign: Boolean
        val resultCoeff: U128
        if (d128_signFlag(x) == ySign) {
            resultSign = d128_signFlag(x)
            resultCoeff = add_128_128x128(xCoeffAligned.dw0, xCoeffAligned.dw1, yCoeffAligned.dw0, yCoeffAligned.dw1)
        } else {
            // aligned but signs differ: absolute difference; swapped means |x| < |y|.
            val ds = subAbs_d128swap_128x128(xCoeffAligned.dw0, xCoeffAligned.dw1, yCoeffAligned.dw0, yCoeffAligned.dw1)
            if (isZero_bool_128(ds.diffDw0, ds.diffDw1)) {
                return d128_zero(rounding == ROUND_TOWARD_NEGATIVE, qAligned)
            }
            resultSign = d128_signFlag(x) != ds.swap
            resultCoeff = U128(ds.diffDw0, ds.diffDw1)
        }
        if (isLt_pow10_34_bool_128(resultCoeff.dw0, resultCoeff.dw1)) {
            return Decimal128(resultSign, qAligned, resultCoeff)
        }
        return finalize_128_ctxnull(resultSign, qAligned, resultCoeff, RESIDUE_EXACT, rounding, ctxnull)
    }
    // unaligned
    if (d128_signFlag(x) == ySign) {
        return addFnzFnzUnalignedLikeSign_rnd_ctxnull(x, ySign, y, rounding, ctxnull)
    } else {
        return addFnzFnzUnalignedUnlikeSign_rnd_ctxnull(x, ySign, y, rounding, ctxnull)
    }
}

private fun addFnzFnzUnalignedLikeSign_rnd_ctxnull(x: Decimal128, ySign: Boolean, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val xQ = d128_qExp(x)
    val yQ = d128_qExp(y)
    verify("") { xQ != yQ }
    verify("") { d128_signFlag(x) == ySign }

    val m: Decimal128
    val n: Decimal128
    val mQ: Int
    val nQ: Int
    if (xQ > yQ) {
        m = x
        n = y
        mQ = xQ
        nQ = yQ
    } else {
        m = y
        n = x
        mQ = yQ
        nQ = xQ
    }
    val mDigitLen = d128_digitLen(m)
    val qDelta = mQ - nQ
    verify("") { qDelta > 0 }
    val headroom = 34 - mDigitLen
    val shiftLeft = minOf(maxOf(headroom, 0), qDelta)
    var zCoeff = if (shiftLeft == 0) d128_u128(m) else mulPow10_128_128(m.ubdLo64, d128_hi49(m), shiftLeft)
    val qAlign = mQ - shiftLeft
    val shiftRight = qAlign - nQ
    // MQ FAST TAIL: gap fully absorbed into m's headroom (shiftRight == 0), so n
    // already sits at the result scale and, being the same sign, its coefficient
    // simply adds. The sum is EXACT: skip the div-by-zero and residue finalize.
    if (shiftRight == 0) {
        val nCoeff = d128_u128(n)
        val sum = add_128_128x128(zCoeff.dw0, zCoeff.dw1, nCoeff.dw0, nCoeff.dw1)
        if (isLt_pow10_34_bool_128(sum.dw0, sum.dw1)) {
            return Decimal128(d128_signFlag(x), qAlign, sum)     // pack: sign, qExp, coeff
        }
        return finalize_128_ctxnull(d128_signFlag(x), qAlign, sum, RESIDUE_EXACT, rounding, ctxnull)
    }
    // Fully Swamped fast path: n lies strictly below the result's least-
    // significant digit (shiftRight > digitLen(n)), so its whole value is a
    // strictly-less-than-half sticky residue and adds nothing to the coefficient.
    // This is the dominant (~95%) far case; skip the wide divide and the add.
    // Output is identical to the divide path, which returns quot=0 / RESIDUE_LT_HALF.
    // (Borderline Swamped — shiftRight == digitLen(n) — is NOT taken here: its
    // residue is leading-digit-derived, so it falls through to the divide path.)
    if (shiftRight >= 35 || shiftRight > d128_digitLen(n)) {
        // zCoeff is m filled to <= 34 digits (< 10^34, nonzero); take the
        // specialized no-trim Fully Swamped entry. The discarded n is strictly
        // less than half a ULP, so the residue is LT_HALF.
        return finalizeSwampedFnz_128_ctxnull(d128_signFlag(x), qAlign, zCoeff, RESIDUE_LT_HALF, rounding, ctxnull)
    }
    val qr = div_128_pow10_checked_q128res(d128_u128(n), shiftRight)
    val q = fromLoHi_128_64x64(qr.quotDw0, qr.quotDw1)
    val residue = qr.residue
    zCoeff = add_128_128x128(zCoeff.dw0, zCoeff.dw1, q.dw0, q.dw1)
    return finalizeAddSubFnz_128_ctxnull(d128_signFlag(x), qAlign, zCoeff, residue, rounding, ctxnull)
}

private fun addFnzFnzUnalignedUnlikeSign_rnd_ctxnull(x: Decimal128, ySign: Boolean, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    verify("") { d128_qExp(x) != d128_qExp(y) }
    verify("") { d128_signFlag(x) != ySign }
    val cmp = cmpMagFnzFnz(x, y)
    if (cmp > 0) {
        return subMagUnalignedFnzFnz_rnd_ctxnull(d128_signFlag(x), x, y, rounding, ctxnull)
    } else if (cmp < 0) {
        return subMagUnalignedFnzFnz_rnd_ctxnull(ySign, y, x, rounding, ctxnull)
    } else {
        return d128_zero(rounding == ROUND_TOWARD_NEGATIVE, minOf(d128_qExp(x), d128_qExp(y)))
    }
}

private fun addNonFinite_rnd_ctxnull(x: Decimal128, y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    // at least one is Infinite
    verify("") { d128_isInfinite(x) || d128_isInfinite(y) }
    if (d128_isFinite(x)) {
        return y
    }
    if (d128_isFinite(y)) {
        return x
    }
    if (d128_signFlag(x) == d128_signFlag(y)) {
        return x
    }
    return ctxSignalInvalidOperation_ctxnull(ctxnull, MAGNITUDE_SUBTRACTION_OF_INFINITIES)
}

private fun addNonFinite_rnd_ctx_internal_ctxnull(x: Decimal128, ySign: Boolean, y: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    // at least one is Infinite
    verify("") { d128_isInfinite(x) || d128_isInfinite(y) }
    if (d128_isFinite(x)) {
        if (ySign == d128_signFlag(y)) {
            return y
        } else {
            return d128_negate(y)
        }
    }
    if (d128_isFinite(y)) {
        return x
    }
    if (d128_signFlag(x) == ySign) {
        return x
    }
    return ctxSignalInvalidOperation_ctxnull(ctxnull, MAGNITUDE_SUBTRACTION_OF_INFINITIES)
}

internal fun preferMinimumQExp_exact_internal(xSign: Boolean, x: Decimal128, otherExp: Int): Decimal128 {
    val xQ = d128_qExp(x)
    val xCoeff = d128_u128(x)
    val delta = xQ - otherExp
    if (delta <= 0) {
        if (xSign == d128_signFlag(x)) {
            return x
        } else {
            return Decimal128(xSign, xQ, xCoeff)
        }
    }
    val headroom = maxOf(0, 34 - d128_digitLen(x))
    if (headroom == 0) {
        if (xSign == d128_signFlag(x)) {
            return x
        } else {
            return Decimal128(xSign, xQ, xCoeff)
        }
    }
    val expRoom = xQ + 6176
    val shiftLeft = minOf(minOf(headroom, delta), expRoom)
    val zCoeff = if (shiftLeft == 0) xCoeff else mulPow10_128_128(xCoeff.dw0, xCoeff.dw1, shiftLeft)
    val zQ = xQ - shiftLeft
    verify("") { isCanonical34_128(zQ, zCoeff) }
    return Decimal128(xSign, zQ, zCoeff)
}

// ----- Shared helpers -----

// Lowers x's exponent toward otherExp by scaling its coefficient up into the
// free digits, exactly (the value is unchanged). Returns x unchanged when
// there is no headroom or otherExp >= qExp(x). Shared with fma.
internal fun preferMinimumQExp_exact(x: Decimal128, otherExp: Int): Decimal128 {
    val xSign = d128_signFlag(x)
    val xQ = d128_qExp(x)
    val xCoeff = d128_u128(x)
    val delta = xQ - otherExp
    if (delta <= 0) {
        return x
    }
    val headroom = maxOf(0, 34 - d128_digitLen(x))
    if (headroom == 0) {
        return x
    }
    val expRoom = xQ + 6176
    val shiftLeft = minOf(minOf(headroom, delta), expRoom)
    val zCoeff = if (shiftLeft == 0) xCoeff else mulPow10_128_128(xCoeff.dw0, xCoeff.dw1, shiftLeft)
    val zQ = xQ - shiftLeft
    verify("") { isCanonical34_128(zQ, zCoeff) }
    return Decimal128(xSign, zQ, zCoeff)
}

// The cold route for add under round-05up and unnecessary (RoundViaTowardZero.kt):
// toward zero with a local flag sink, then finish.
internal fun d128_addViaTowardZero_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val tz = Context(ROUND_TOWARD_ZERO)
    val t = d128_add_slow_rnd_ctxnull(x, d128_signFlag(y), y, ROUND_TOWARD_ZERO, tz)
    return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
}
