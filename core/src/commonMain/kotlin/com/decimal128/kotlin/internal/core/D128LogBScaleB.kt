// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT

import com.decimal128.kotlin.internal.core.InvalidCause.QUANTIZE_EXACTLY_ONE_OPERAND_IS_INFINITE
import com.decimal128.kotlin.internal.core.InvalidCause.QUANTIZE_RESULT_WOULD_EXCEED_PRECISION
import com.decimal128.kotlin.internal.core.InvalidCause.QUANTUM_OF_NON_FINITE
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.carryBitOf
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.recip5_64_m
import com.decimal128.kotlin.internal.primitive.recip5_64_s
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT

// IEEE 754-2019 Section 5.3.3 logB and scaleB, Section 5.7.3 sameQuantum, the
// quantum-exponent query, and Section 5.3.2 quantize. logB(x) returns the adjusted
// (scientific) exponent of x as a D128 and signals divisionByZero on a zero; scaleB(x,
// n) returns x * 10^n. quantize is the one operation here with the _tte / _rnd / _ctx
// / _rnd_ctxnull ladder.

// Returns `logB(x)` -- the adjusted (scientific) exponent as a `Decimal128`,
// following IEEE 754-2019 Section 5.3.3.
//
// | Input           | Result                                    |
// |-----------------|-------------------------------------------|
// | finite non-zero | `Decimal128.from(sciExp)`                 |
// | +/-0              | -inf, signals `divisionByZero`              |
// | +/-inf              | +inf                                        |
// | qNaN            | NaN (propagates, no flag)                 |
// | sNaN            | NaN, signals `invalidOperation`           |
internal fun d128_logB_ctxnull(x: Decimal128, ctxnull: Context?): Decimal128 {
    if (d128_isZero(x)) {
        return ctxSignalDivByZero_ctxnull(ctxnull, true)
    }
    if (d128_isFiniteNonzero(x)) {
        return d128_fromInt64(d128_sciExp(x).toLong())
    }
    if (d128_isInfinite(x)) {
        return D128_POS_INFINITY
    }
    // NaN: qNaN propagates, sNaN signals invalid_operation
    return ctxNanOperand1_ctxnull(ctxnull, x)
}

// Returns `n * 10^qExp`: n is the signed coefficient and qExp the quantum
// exponent, as a Parquet or SQL DECIMAL(p, s) value gives them with qExp = -s.
// Every Long fits in the 34-digit coefficient, so a qExp in -6176..6111 packs
// the two fields exactly, keeping qExp as the quantum, and signals nothing. A
// qExp outside that range gives `scaleB(n, qExp)`: the value rounded in ctx's
// rounding direction (ties to even when ctxnull is null), with overflow,
// underflow and inexact signaled as scaleB signals them. A zero n gives +0,
// never -0.
internal fun d128_fromInt64QExp_ctxnull(n: Long, qExp: Int, ctxnull: Context?): Decimal128 {
    // Two's-complement wraparound, so Long.MIN_VALUE gives the unsigned magnitude 2^63.
    val mask = n shr 63
    val magnitude = (n xor mask) - mask
    val signBit = mask and (1L shl 49)
    if (qExp >= -6176 && qExp <= 6111) {
        return Decimal128(magnitude, (qExp.toLong() shl 50) or signBit)
    }
    return d128_scaleB_ctxnull(Decimal128(magnitude, signBit), qExp, ctxnull)
}

// Returns `x * 10^pow10Delta`, rounded as needed within `ctx`.
//
// Equivalent to IEEE 754-2019 Section 5.3.3 `scaleB`.
//
// Infinities pass through unchanged; sNaNs signal `invalid_operation`.
internal fun d128_scaleB_ctxnull(x: Decimal128, pow10Delta: Int, ctxnull: Context?): Decimal128 {
    if (d128_isFinite(x)) {
        val pow10DeltaCapped = maxOf(minOf(pow10Delta, 100_000), -100_000)
        val qNew = d128_qExp(x) + pow10DeltaCapped
        val rounding = if (ctxnull != null) ctxnull.round else ROUND_TIES_TO_EVEN
        val coeff = d128_u128(x)
        if (rounding >= ROUND_05_UP) {
            // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
            val tz = Context(ROUND_TOWARD_ZERO)
            val t = finalize_128_ctxnull(d128_signFlag(x), qNew, coeff, RESIDUE_EXACT, ROUND_TOWARD_ZERO, tz)
            return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
        }
        return finalize_128_ctxnull(d128_signFlag(x), qNew, coeff, RESIDUE_EXACT, rounding, ctxnull)
    }
    if (d128_isInfinite(x)) {
        return x
    }
    return ctxNanOperand1_ctxnull(ctxnull, x)
}

// Returns `true` if `x` and `other` share the same *quantum* (same
// encoded exponent `qExp`), per IEEE 754-2019 Section 5.7.3.
//
// Two values have the same quantum when their exponents are identical
// after encoding, regardless of whether their numerical values are
// equal. For non-finite values: two infinities share a quantum; a NaN
// shares a quantum only with another NaN.
internal fun d128_isSameQuantum(x: Decimal128, other: Decimal128): Boolean {
    if (d128_isFinite(x)) {
        return d128_isFinite(other) && d128_qExp(x) == d128_qExp(other)
    }
    if (d128_isInfinite(x)) {
        return d128_isInfinite(other)
    }
    return d128_isNaN(other)
}

// The quantum (encoded exponent) of a finite x. A non-finite x signals
// invalidOperation and returns the minimum integer as a sentinel.
internal fun d128_quantumInt_ctxnull(x: Decimal128, ctxnull: Context?): Int {
    if (d128_isFinite(x)) {
        return d128_qExp(x)
    }
    ctxSignalInvalidOperation_ctxnull(ctxnull, QUANTUM_OF_NON_FINITE, x)
    return Int.MIN_VALUE
}

// Returns `x` rescaled to the quantum (encoded exponent) of `y`, per
// IEEE 754-2019 Section 5.3.2 `quantize`.
//
// The numerical value of `x` is rounded -- under `ctx`'s rounding -- to the
// exponent of `y`, keeping the sign of `x`. Moving to a *finer* quantum
// (`qExp(y) < qExp(x)`) appends zeros and is always exact; moving to
// a *coarser* quantum rounds and may signal `inexact`.
//
// | Inputs                          | Result                              |
// |---------------------------------|-------------------------------------|
// | both finite, fits in 34 digits  | value of `x` at `qExp(y)`           |
// | both finite, needs > 34 digits  | NaN, signals `invalidOperation`     |
// | both +/-inf                         | +/-inf with the sign of `x`             |
// | exactly one +/-inf                  | NaN, signals `invalidOperation`     |
// | any NaN                         | propagated NaN (sNaN => invalid)     |
//
// `quantize` never signals `overflow` or `underflow`: the target exponent
// comes from a valid operand, and the coefficient either shrinks (coarser)
// or is checked against precision up front (finer).
//
// `_rnd_ctxnull` is the one-word entry (rounding as a value, sink optional);
// the `_tte` / `_rnd` / `_ctx` rungs below forward into it, and it goes to
// `d128_quantize_slow_rnd_ctxnull` for every other case -- the same factoring
// as the add and multiply entries. `quantize` is the sole rounding op with a
// `_rnd` form; the non-rounding neighbours (scaleB/logB/...) keep bare `_ctxnull`.
internal fun d128_quantize_tte(x: Decimal128, y: Decimal128): Decimal128 {
    return d128_quantize_rnd_ctxnull(x, y, ROUND_TIES_TO_EVEN, null)
}

internal fun d128_quantize_rnd(x: Decimal128, y: Decimal128, rnd: Int): Decimal128 {
    return d128_quantize_rnd_ctxnull(x, y, rnd, null)
}

internal fun d128_quantize_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    return d128_quantize_rnd_ctxnull(x, y, ctx.round, ctx)
}

// quantize(x, y), its one-word entry, small enough for HotSpot to inline into the
// caller as the add and multiply entries are. It takes x finite with a coefficient
// below 2^64 (which excludes the non-finite values, whose coefficient bits are set),
// y finite at a quantum of -6143 or more (so the result cannot be subnormal), and a
// change of quantum of at most 19 digits. To a coarser quantum the coefficient is
// divided by 10^k with one reciprocal multiply (c ushr k times the reciprocal of
// 5^k, RECIP5_64_M / RECIP5_64_S) and rounded in the direction given, inexact
// signaled when digits are dropped; to a finer one it is multiplied by 10^k when
// the product stays below 2^112, so below 10^34. Round-05up, unnecessary and every
// other case go to d128_quantize_slow_rnd_ctxnull.
internal fun d128_quantize_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    val qTarget = d128_qExp(y)
    val delta = d128_qExp(x) - qTarget
    if (d128_hi49(x) == 0L && qTarget >= -6143 && (delta + 19).toUInt() <= 38u) {
        val c = x.ubdLo64
        val hi = (qTarget.toLong() shl 50) or (x.ubdHi64 and (1L shl 49))
        if (delta < 0) {
            return quantizeWordCoarser_ctxnull(x, y, c, hi, -delta, rounding, ctxnull)
        }
        val p = pow10_128_dw0(delta)
        val ph = umulHi_64_64x64(c, p)
        if ((ph ushr 48) == 0L) {
            return Decimal128(c * p, hi or ph)
        }
    }
    return d128_quantize_slow_rnd_ctxnull(x, y, rounding, ctxnull)
}

// The one-word entry's coarser quantum, out of the entry's body so that both stay
// under the JVM's inlining limit (FreqInlineSize, 325 bytecode bytes): c divided by
// 10^k, 1 <= k <= 19, with c ushr k times the reciprocal of 5^k, rounded in the
// direction, packed over hi (y's exponent and x's sign), inexact set when digits are
// dropped. Round05Up goes to the slow function.
private fun quantizeWordCoarser_ctxnull(
    x: Decimal128, y: Decimal128, c: Long, hi: Long, k: Int, rounding: Int, ctxnull: Context?,
): Decimal128 {
    val d = pow10_128_dw0(k)
    var q = umulHi_64_64x64(c ushr k, recip5_64_m(k)) ushr recip5_64_s(k)
    val r = c - q * d
    val half = d ushr 1
    val sign = (hi and (1L shl 49)) != 0L
    val up = when (rounding) {
        ROUND_TIES_TO_EVEN -> unsignedLT(half, r) || (r == half && (q and 1L) != 0L)
        ROUND_TIES_TO_AWAY -> !unsignedLT(r, half) && r != 0L
        ROUND_TOWARD_ZERO -> false
        ROUND_TOWARD_POSITIVE -> r != 0L && !sign
        ROUND_TOWARD_NEGATIVE -> r != 0L && sign
        ROUND_AWAY_FROM_ZERO -> r != 0L
        else -> return d128_quantize_slow_rnd_ctxnull(x, y, rounding, ctxnull)
    }
    if (up) {
        q++ // q <= (2^64 - 1) / 10 + 1: no carry out of the word
    }
    if (r != 0L && ctxnull != null) {
        ctxnull.flags.set(EXC754_INEXACT)
    }
    return Decimal128(q, hi)
}

// quantize(x, y): x rescaled to the quantum (encoded exponent) of y, keeping
// x's sign (IEEE 754-2019 Section 5.3.2), out of line: every case the one-word
// entry above does not take. Both operands finite and y's exponent 1 to 34
// places above x's -- rounding a computed value to its unit -- is decided by an
// exact division by 10^d (quantizeCoarser_ctxnull); the rest is the general
// body's.
internal fun d128_quantize_slow_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding < ROUND_05_UP && d128_isFinite(x) && d128_isFinite(y)) {
        val qTarget = d128_qExp(y)
        val d = qTarget - d128_qExp(x)
        if ((d - 1).toUInt() < 34u) {
            return quantizeCoarser_ctxnull(x, qTarget, d, rounding, ctxnull)
        }
    }
    return d128_quantize_general_rnd_ctxnull(x, y, rounding, ctxnull)
}

// The general body of quantize, with no coarser-quantum path: what
// d128_quantize_slow_rnd_ctxnull falls back on, and what tests compare it with.
internal fun d128_quantize_general_rnd_ctxnull(x: Decimal128, y: Decimal128, rounding: Int, ctxnull: Context?): Decimal128 {
    if (rounding >= ROUND_05_UP) {
        // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
        val tz = Context(ROUND_TOWARD_ZERO)
        val t = d128_quantize_general_rnd_ctxnull(x, y, ROUND_TOWARD_ZERO, tz)
        return roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull)
    }
    if (d128_isNaN(x) || d128_isNaN(y)) {
        return ctxNanOperand2_ctxnull(ctxnull, x, y)
    }
    val xInf = d128_isInfinite(x)
    val yInf = d128_isInfinite(y)
    if (xInf || yInf) {
        if (xInf && yInf) {
            return d128_infinity(d128_signFlag(x))
        }
        return ctxSignalInvalidOperation_ctxnull(ctxnull, QUANTIZE_EXACTLY_ONE_OPERAND_IS_INFINITE)
    }

    // Both finite. Result takes its sign from x, exponent from y.
    val sign = d128_signFlag(x)
    val qTarget = d128_qExp(y)
    val coeff = d128_u128(x)

    if (isZero_bool_128(coeff.dw0, coeff.dw1)) {
        return d128_zero(sign, qTarget)
    }

    val delta = d128_qExp(x) - qTarget
    if (delta == 0) {
        return x
    }
    if (delta > 0) {
        // Finer quantum: append delta zeros; invalid if it would exceed 34 digits.
        if (digitLen_int_128(coeff.dw0, coeff.dw1) + delta > 34) {
            return ctxSignalInvalidOperation_ctxnull(ctxnull, QUANTIZE_RESULT_WOULD_EXCEED_PRECISION)
        }
        val scaled = mulPow10_128_128(coeff.dw0, coeff.dw1, delta)
        return finalize_128_ctxnull(sign, qTarget, scaled, RESIDUE_EXACT, rounding, ctxnull)
    }
    // Coarser quantum: drop -delta low digits, rounding via finalize.
    val qr = div_128_pow10_checked_q128res(coeff, -delta)
    val reduced = fromLoHi_128_64x64(qr.quotDw0, qr.quotDw1)
    return finalize_128_ctxnull(sign, qTarget, reduced, qr.residue, rounding, ctxnull)
}

// q = floor(c / 10^k) and r = c mod 10^k, exactly, for a 128-bit c (words c0
// low, c1 high) and 0 <= k <= 38, handed to result as (q0, q1, r0, r1): an
// inline function, so the four words stay in the caller's locals.
//
// With m_k = floor((2^128 - 1) / 10^k) (RECIP10_128) the estimate
// floor(c * m_k / 2^128) is q or q - 1, so one comparison of the candidate
// remainder with 10^k corrects it. For k >= 20, m_k fits one word and so does
// the quotient (below 2^128/10^20 < 2^62); for k <= 19, 10^k fits one word and
// so does the remainder.
internal inline fun divPow10Recip_128(c0: Long, c1: Long, k: Int, result: (q0: Long, q1: Long, r0: Long, r1: Long) -> Unit) {
    val m0 = RECIP10_128[2 * k]
    val m1 = RECIP10_128[2 * k + 1]
    val d0 = pow10_128_dw0(k)
    val d1 = pow10_128_dw1(k)
    val q0: Long
    val q1: Long
    var rl: Long
    var rh: Long
    if (m1 == 0L) {
        val h0 = umulHi_64_64x64(c0, m0)
        val p1lo = c1 * m0
        val p1hi = umulHi_64_64x64(c1, m0)
        val l1 = p1lo + h0
        var q = p1hi + carryBitOf(l1, h0)
        val pl = q * d0
        val ph = umulHi_64_64x64(q, d0) + q * d1
        rl = c0 - pl
        rh = c1 - ph - carryBitOf(c0, pl)
        if (unsignedLT(d1, rh) || (rh == d1 && !unsignedLT(rl, d0))) {
            q++
            val b = carryBitOf(rl, d0)
            rl -= d0
            rh -= d1 + b
        }
        q0 = q
        q1 = 0L
    } else {
        val p00hi = umulHi_64_64x64(c0, m0)
        val p01lo = c0 * m1
        val p01hi = umulHi_64_64x64(c0, m1)
        val p10lo = c1 * m0
        val p10hi = umulHi_64_64x64(c1, m0)
        val p11lo = c1 * m1
        val p11hi = umulHi_64_64x64(c1, m1)
        // The middle column only for its carries, then the upper two.
        val t = p00hi + p01lo
        val k1 = carryBitOf(t, p00hi)
        val t2 = t + p10lo
        val k2 = carryBitOf(t2, t)
        val lo = p11lo + p01hi
        var hi = p11hi + carryBitOf(lo, p01hi)
        val lo2 = lo + k1
        hi += carryBitOf(lo2, lo)
        val lo3 = lo2 + p10hi
        hi += carryBitOf(lo3, lo2)
        var lo4 = lo3 + k2
        hi += carryBitOf(lo4, lo3)
        val pl = lo4 * d0
        val ph = umulHi_64_64x64(lo4, d0) + hi * d0
        rl = c0 - pl
        rh = c1 - ph - carryBitOf(c0, pl)
        if (rh != 0L || !unsignedLT(rl, d0)) {
            lo4++
            if (lo4 == 0L) {
                hi++
            }
            rl -= d0
        }
        q0 = lo4
        q1 = hi
        rh = 0L
    }
    result(q0, q1, rl, rh)
}

// quantize(x, y) for a finite x and a finite y whose exponent qTarget is d
// places above x's, 1 <= d <= 34, in any direction but round-05up and
// unnecessary: the coefficient loses its d lowest digits, rounded in the
// direction, and the result takes y's exponent and x's sign. The quotient is
// below 10^33, so the rounded coefficient is below 10^34, and qTarget is a
// valid operand's exponent, so nothing overflows or underflows: no digit count
// and no finalize. A zero x gives the zero of x's sign at qTarget, as the
// general body does. The remainder is exact, so half of 10^d (10^d is even)
// decides the nearest directions with one comparison. Inexact is signaled on
// ctxnull when the discarded digits are not zero.
private fun quantizeCoarser_ctxnull(x: Decimal128, qTarget: Int, d: Int, rounding: Int, ctxnull: Context?): Decimal128 {
    val sign = d128_signFlag(x)
    val c0 = x.ubdLo64
    val c1 = d128_hi49(x)
    var q0: Long
    var q1 = 0L
    var r0: Long
    var r1 = 0L
    val h0: Long
    val h1: Long
    if (c1 == 0L && d <= 19) {
        // One word: the entry's reciprocal multiply (c0 ushr d times the
        // reciprocal of 5^d), exact for every word up to 2^64 - 1.
        val p = pow10_128_dw0(d)
        q0 = umulHi_64_64x64(c0 ushr d, recip5_64_m(d)) ushr recip5_64_s(d)
        r0 = c0 - q0 * p
        h0 = p ushr 1
        h1 = 0L
    } else {
        var t0 = 0L
        var t1 = 0L
        var t2 = 0L
        var t3 = 0L
        divPow10Recip_128(c0, c1, d) { a0, a1, b0, b1 -> t0 = a0; t1 = a1; t2 = b0; t3 = b1 }
        q0 = t0
        q1 = t1
        r0 = t2
        r1 = t3
        val p0 = pow10_128_dw0(d)
        val p1 = pow10_128_dw1(d)
        h0 = (p0 ushr 1) or (p1 shl 63)
        h1 = p1 ushr 1
    }
    val nonzero = (r0 or r1) != 0L
    val above = unsignedLT(h1, r1) || (r1 == h1 && unsignedLT(h0, r0))
    val half = r1 == h1 && r0 == h0
    val up = when (rounding) {
        ROUND_TIES_TO_EVEN -> above || (half && (q0 and 1L) != 0L)
        ROUND_TIES_TO_AWAY -> above || half
        ROUND_TOWARD_ZERO -> false
        ROUND_TOWARD_POSITIVE -> nonzero && !sign
        ROUND_TOWARD_NEGATIVE -> nonzero && sign
        else -> nonzero // ROUND_AWAY_FROM_ZERO
    }
    val upBit = if (up) 1L else 0L
    q0 += upBit
    q1 += carryBitOf(q0, upBit)
    val z = Decimal128(q0, (qTarget.toLong() shl 50) or (x.ubdHi64 and (1L shl 49)) or q1)
    if (nonzero && ctxnull != null) {
        return ctxSignalInexact_ctxnull(ctxnull, z)
    }
    return z
}

// RECIP10_128[2k], [2k+1]: the low and high words of floor((2^128 - 1) / 10^k),
// 0 <= k <= 38, generated as literals (TestQuantizeCoarser.recip10Table
// recomputes them).
internal val RECIP10_128: LongArray = longArrayOf(
    0xFFFFFFFFFFFFFFFFuL.toLong(), 0xFFFFFFFFFFFFFFFFuL.toLong(), // k = 0
    0x9999999999999999uL.toLong(), 0x1999999999999999uL.toLong(), // k = 1
    0x28F5C28F5C28F5C2uL.toLong(), 0x028F5C28F5C28F5CuL.toLong(), // k = 2
    0x9DB22D0E56041893uL.toLong(), 0x004189374BC6A7EFuL.toLong(), // k = 3
    0x295E9E1B089A0275uL.toLong(), 0x00068DB8BAC710CBuL.toLong(), // k = 4
    0x84230FCF80DC3372uL.toLong(), 0x0000A7C5AC471B47uL.toLong(), // k = 5
    0x8D36B4C7F3493858uL.toLong(), 0x000010C6F7A0B5EDuL.toLong(), // k = 6
    0xF485787A6520EC08uL.toLong(), 0x000001AD7F29ABCAuL.toLong(), // k = 7
    0x1873BF3F70834ACDuL.toLong(), 0x0000002AF31DC461uL.toLong(), // k = 8
    0xB5A52CB98B405447uL.toLong(), 0x000000044B82FA09uL.toLong(), // k = 9
    0x5EF6EADF5AB9A207uL.toLong(), 0x000000006DF37F67uL.toLong(), // k = 10
    0xBCB24AAFEF78F69AuL.toLong(), 0x000000000AFEBFF0uL.toLong(), // k = 11
    0x12DEA11197F27F0FuL.toLong(), 0x0000000001197998uL.toLong(), // k = 12
    0x68497681C2650CB4uL.toLong(), 0x00000000001C25C2uL.toLong(), // k = 13
    0x70D42573603D4E12uL.toLong(), 0x000000000002D093uL.toLong(), // k = 14
    0xBE7B9D58566C87CEuL.toLong(), 0x000000000000480EuL.toLong(), // k = 15
    0xACA5F6226F0ADA61uL.toLong(), 0x0000000000000734uL.toLong(), // k = 16
    0x77AA3236A4B44909uL.toLong(), 0x00000000000000B8uL.toLong(), // k = 17
    0x725DD1D243ABA0E7uL.toLong(), 0x0000000000000012uL.toLong(), // k = 18
    0xD83C94FB6D2AC34AuL.toLong(), 0x0000000000000001uL.toLong(), // k = 19
    0x2F394219248446BAuL.toLong(), 0x0000000000000000uL.toLong(), // k = 20
    0x04B8ED0283A6D3DFuL.toLong(), 0x0000000000000000uL.toLong(), // k = 21
    0x0078E480405D7B96uL.toLong(), 0x0000000000000000uL.toLong(), // k = 22
    0x000C16D9A0095928uL.toLong(), 0x0000000000000000uL.toLong(), // k = 23
    0x0001357C299A88EAuL.toLong(), 0x0000000000000000uL.toLong(), // k = 24
    0x00001EF2D0F5DA7DuL.toLong(), 0x0000000000000000uL.toLong(), // k = 25
    0x00000318481895D9uL.toLong(), 0x0000000000000000uL.toLong(), // k = 26
    0x0000004F3A68DBC8uL.toLong(), 0x0000000000000000uL.toLong(), // k = 27
    0x00000007EC3DAF94uL.toLong(), 0x0000000000000000uL.toLong(), // k = 28
    0x00000000CAD2F7F5uL.toLong(), 0x0000000000000000uL.toLong(), // k = 29
    0x0000000014484BFEuL.toLong(), 0x0000000000000000uL.toLong(), // k = 30
    0x0000000002073ACCuL.toLong(), 0x0000000000000000uL.toLong(), // k = 31
    0x000000000033EC47uL.toLong(), 0x0000000000000000uL.toLong(), // k = 32
    0x000000000005313AuL.toLong(), 0x0000000000000000uL.toLong(), // k = 33
    0x00000000000084ECuL.toLong(), 0x0000000000000000uL.toLong(), // k = 34
    0x0000000000000D4AuL.toLong(), 0x0000000000000000uL.toLong(), // k = 35
    0x0000000000000154uL.toLong(), 0x0000000000000000uL.toLong(), // k = 36
    0x0000000000000022uL.toLong(), 0x0000000000000000uL.toLong(), // k = 37
    0x0000000000000003uL.toLong(), 0x0000000000000000uL.toLong(), // k = 38
)
