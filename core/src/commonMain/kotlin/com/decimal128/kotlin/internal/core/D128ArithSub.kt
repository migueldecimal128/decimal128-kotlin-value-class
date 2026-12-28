// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128_pow10
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.subAbs_d128swap_128x128
import com.decimal128.kotlin.internal.primitive.sub_128_128x128
import com.decimal128.kotlin.internal.primitive.isLt_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.Diff128Swap
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.primitive.U128

// IEEE 754 subtract. Subtraction is add-with-negated-y after its own aligned fast
// path: `d128_subtract_rnd_ctxnull` is the general body under the `_tte`, `_rnd` and
// `_ctx` forms. The aligned magnitude-add subcase delegates to add's
// `addFnzFnz_rnd_ctxnull`; the unaligned magnitude-subtract kernel
// `subMagUnalignedFnzFnz_rnd_ctxnull` lives here, and add's unlike-sign path reaches it
// too.

// The ties-to-even subtract without a context: d128_add_tte with y's sign flipped
// (x - y = x + (-y)). One exponent, opposite signs, coefficients of one word: the sum of
// the magnitudes and its carry into x's high word, inline in the caller. Everything else
// goes to d128_subtract_slow_tte (GoUbdKernelGapWorkOrder.md L4, L5).
internal fun d128_subtract_tte(x: Decimal128, y: Decimal128): Decimal128 {
    val xHi = x.ubdHi64
    if (((xHi xor y.ubdHi64 xor (1L shl 49)) or (xHi shl 15)) == 0L) {
        val xLo = x.ubdLo64
        val lo = xLo + y.ubdLo64
        return Decimal128(lo, xHi + carry(lo, xLo))
    }
    return d128_subtract_slow_tte(x, y)
}

// The ties-to-even subtract past its first path: add's shared body addSub_slow_tte with
// y's sign flipped.
internal fun d128_subtract_slow_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return addSub_slow_tte(x, y, true)
}

internal fun d128_subtract_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_subtract_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_subtract_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_subtract_rnd_ctxnull(x, y, ctx.round, ctx)
}

// Fast entry: same sign and exponent, and both coefficients below 2^64 (an
// effective subtraction), returns directly unless the difference is zero. A
// zero difference, and every other case, tail-calls the out-of-line
// d128_subtract_slow_rnd_ctxnull.
internal fun d128_subtract_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // Add's one-test guard: same qExp, same sign, no coefficient bits in
    // either high word.
    val xHi = x.ubdHi64
    if (((xHi xor y.ubdHi64) or (xHi shl 15)) == 0L) {
        // One-word arithmetic on longs. The low words borrow exactly when xLo
        // is unsigned-below yLo (ULong compare: Long.compareUnsigned on the
        // JVM), that is, when |y| > |x|: the all-ones mask then negates the
        // difference and flips the sign. A zero difference goes to the slow
        // entry, since its sign depends on the rounding direction.
        val xLo = x.ubdLo64
        val yLo = y.ubdLo64
        val diff = xLo - yLo
        if (diff != 0L) {
            val borrowMask = if (xLo.toULong() < yLo.toULong()) -1L else 0L
            return Decimal128((diff xor borrowMask) - borrowMask, xHi xor (borrowMask and (1L shl 49)))
        }
    }
    if (rounding == ROUND_TIES_TO_EVEN && ctxnull == null) {
        // A caller whose rounding direction is a variable: ties to even without a
        // context takes d128_subtract_tte. Its inline test (one exponent, opposite
        // signs) is not the one above, and its word paths assume that test missed.
        return d128_subtract_tte(x, y)
    }
    if (rounding >= ROUND_05_UP) {
        // Checked here, not in the slow entry, so that entry stays as it was.
        return d128_subtractViaTowardZero_ctxnull(x, y, rounding, ctxnull)
    }
    return d128_subtract_slow_rnd_ctxnull(x, y, rounding, ctxnull)
}

// Slow entry: NaN operands, then everything else the fast entry did not
// resolve, through add's non-finite, zero and finite-nonzero paths with y
// negated (subtract(x, y) = add(x, negate(y))).
internal fun d128_subtract_slow_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    // Subtract is add-with-negated-y; yNegSign threads the negation without
    // allocating.
    // Aligned operands whose coefficients sum below 2^112, ahead of the cold
    // ladder. hi49Sum < 2^48 proves both operands finite (non-finite
    // coefficients are >= 10^34, whose bit 48 is set). Opposite signs add the
    // magnitudes; same signs subtract them unless the difference is zero.
    val xHi49 = d128_hi49(x)
    val yHi49 = d128_hi49(y)
    val hi49Sum = xHi49 + yHi49
    if (ushr_64_64(hi49Sum, 48) == 0L && d128_qExp(x) == d128_qExp(y)) {
        if (d128_qExpAndSignBit(x) != d128_qExpAndSignBit(y)) {
            // Opposite signs: magnitude addition; x's qExp and sign carry through.
            val sum = add_128_128x128(x.ubdLo64, x.ubdHi64, y.ubdLo64, yHi49)
            return Decimal128(sum.dw0, sum.dw1)
        }
        val ds = subAbs_d128swap_128x128(x.ubdLo64, xHi49, y.ubdLo64, yHi49)
        if (!isZero_bool_128(ds.diffDw0, ds.diffDw1)) {
            val resultQExpAndSignBit = d128_qExpAndSignBit(x) xor (if (ds.swap) 1L else 0L)
            return Decimal128(resultQExpAndSignBit, U128(ds.diffDw0, ds.diffDw1))
        }
    }
    // The NaN, non-finite, zero and general cases.
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    val yNegSign = !d128_signFlag(y)
    if (d128_isNotFinite(x) || d128_isNotFinite(y) || d128_isZero(x) || d128_isZero(y)) {
        return d128_add_slow_rnd_ctxnull(x, yNegSign, y, rounding, ctxnull)
    }
    return addFnzFnz_rnd_ctxnull(x, yNegSign, y, rounding, ctxnull)
}

internal fun subMagUnalignedFnzFnz_rnd_ctxnull(zSign: Boolean, m: Decimal128, s: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    verify("") { d128_isFiniteNonzero(m) && d128_isFiniteNonzero(s) }
    verify("") { d128_qExp(m) != d128_qExp(s) }
    verify("") { cmpMagFnzFnz(m, s) > 0 }
    val mQ = d128_qExp(m)
    val mCoeff = d128_u128(m)
    val mDigitLen = digitLen_int_128(mCoeff.dw0, mCoeff.dw1)
    val sQ = d128_qExp(s)
    val sCoeff = d128_u128(s)
    var sDigitLen = -1
    val gap = mQ - sQ
    if (gap < 0) {
        // |x| > |y| but qExp(x) < qExp(y): scale y up and subtract.
        val prod = mulPow10_128_128(sCoeff.dw0, sCoeff.dw1, -gap)
        val diff = sub_128_128x128(mCoeff.dw0, mCoeff.dw1, prod.dw0, prod.dw1)
        return finalize_128_ctxnull(zSign, mQ, diff, RESIDUE_EXACT, rounding, ctxnull)
    }
    verify("") { mDigitLen <= 34 }

    val headroom = 34 - mDigitLen
    // MQ FAST TAIL (magnitude subtraction): gap fully absorbed into m's headroom
    // (gap <= headroom), so s already sits at the result scale and m*10^gap - s is
    // EXACT — no guard digit, no divide, no residue. diff < 10^34 because |m| > |s|
    // and m*10^gap has <= 34 digits; result exponent sQ is the preferred (minimum)
    // exponent for an exact subtraction.
    if (gap <= headroom) {
        val mScaled = mulPow10_128_128(mCoeff.dw0, mCoeff.dw1, gap)
        val diff = sub_128_128x128(mScaled.dw0, mScaled.dw1, sCoeff.dw0, sCoeff.dw1)
        if (isLt_pow10_34_bool_128(diff.dw0, diff.dw1)) {
            return Decimal128(zSign, sQ, diff)                   // pack: sign, qExp, coeff
        }
        return finalize_128_ctxnull(zSign, sQ, diff, RESIDUE_EXACT, rounding, ctxnull)
    }

    // Fully + Borderline Swamped fast path, at 34-digit (headroom) scale. s lies at
    // or below the result's least-significant digit, contributing only a sub-ULP
    // residue (quot = 0): the result is m filled to 34 digits, minus a borrow for
    // the subtracted residue. No guard, no divide, no trim.
    //   - Fully Swamped (shiftS34 > sDigitLen): residue strictly LT_HALF.
    //   - Borderline    (shiftS34 == sDigitLen): residue is leading-digit-derived.
    // EXCEPTION: when m filled to 34 digits is exactly 10^33, the borrow drops a
    // digit and the exact result needs a finer exponent the 34-digit alignment
    // cannot represent (e.g. 1 - 77e-36 -> 34 nines one decade finer). That case
    // alone routes to the guard path below.
    val shiftM34 = minOf(gap, headroom)
    val qAlign34 = mQ - shiftM34
    val shiftS34 = qAlign34 - sQ
    var isSwamped = shiftS34 >= 35
    if (!isSwamped) {
        sDigitLen = digitLen_int_128(sCoeff.dw0, sCoeff.dw1)
        isSwamped = shiftS34 >= sDigitLen
    }
    if (isSwamped) {
        val mScaled = if (shiftM34 == 0) mCoeff else mulPow10_128_128(mCoeff.dw0, mCoeff.dw1, shiftM34)
        if (cmp_int_128x128_pow10(mScaled.dw0, mScaled.dw1, 33) != 0) { // not 10^33
            val raw = if (shiftS34 >= 35 || shiftS34 > sDigitLen) {
                RESIDUE_LT_HALF
            } else {
                residueFromDecadeWithDigitLen_128(sCoeff.dw0, sCoeff.dw1, sDigitLen)
            }
            val z = sub_128_128x128(mScaled.dw0, mScaled.dw1, 1L, 0L)
            return finalizeSwampedFnz_128_ctxnull(
                zSign, qAlign34, z, residueSubtractionInverse(raw), rounding, ctxnull
            )
        }
        // mScaled == 10^33: fall through to the guard path.
    }

    // Power-of-ten swamped (the 10^33 exception) and partial overlap: keep the
    // guard digit. Partial can cancel leading digits; the 10^33 case needs the
    // finer exponent the guard provides.
    val headroomWithGuard = 1 + headroom // Standard with guard
    val shiftMLeft = minOf(gap, headroomWithGuard)

    val qAlign = mQ - shiftMLeft
    val shiftSRight = qAlign - sQ
    verify("") { shiftSRight >= 0 }

    var zCoeff = mulPow10_128_128(mCoeff.dw0, mCoeff.dw1, shiftMLeft)
    // Fully Swamped fast path (at guard scale): s lies strictly below the result's
    // least-significant digit (shiftSRight > sDigitLen), so quot = 0 and the whole
    // of s is a strictly-less-than-half residue. The subtraction borrow inverts it
    // to strictly-greater-than-half with a -1 on the coefficient; finalizeAddSubFnz
    // trims the guard digit. (Borderline Swamped, ==, falls through to the divide.)
    if (sDigitLen == -1) {
        sDigitLen = digitLen_int_128(sCoeff.dw0, sCoeff.dw1)
    }
    if (shiftSRight > sDigitLen) {
        val z = sub_128_128x128(zCoeff.dw0, zCoeff.dw1, 1L, 0L)
        return finalizeAddSubFnz_128_ctxnull(
            zSign, qAlign, z, residueSubtractionInverse(RESIDUE_LT_HALF), rounding, ctxnull
        )
    }
    val qr = div_128_pow10_checked_q128res(sCoeff, shiftSRight)
    val t = fromLoHi_128_64x64(qr.quotDw0, qr.quotDw1)
    val rawResidue = qr.residue
    zCoeff = sub_128_128x128(zCoeff.dw0, zCoeff.dw1, t.dw0, t.dw1)
    val residue: Int
    if (rawResidue == RESIDUE_EXACT) {
        residue = RESIDUE_EXACT
    } else {
        residue = residueSubtractionInverse(rawResidue)
        zCoeff = sub_128_128x128(zCoeff.dw0, zCoeff.dw1, 1L, 0L)
    }
    return finalizeAddSubFnz_128_ctxnull(zSign, qAlign, zCoeff, residue, rounding, ctxnull)
}

// The cold route for subtract under round-05up and unnecessary (RoundViaTowardZero.kt):
// toward zero with a local flag sink, then finish.
internal fun d128_subtractViaTowardZero_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val tz = Context(ROUND_TOWARD_ZERO)
    val t = d128_subtract_slow_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
    return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
}
