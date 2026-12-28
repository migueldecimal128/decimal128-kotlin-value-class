// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.pow10_256_dw0
import com.decimal128.kotlin.internal.primitive.pow10_256_dw1
import com.decimal128.kotlin.internal.primitive.pow10_256_dw2
import com.decimal128.kotlin.internal.primitive.pow10_256_dw3
import com.decimal128.kotlin.internal.primitive.recip10_128_m
import com.decimal128.kotlin.internal.primitive.recip10_128_s
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64

// The reciprocals of 10^j, j in [1, 76] (recip10_128_m / recip10_128_s, in
// PrimitiveTables), for the ties-to-even roundings that divide a wide value by a power of
// ten in one multiply (d128_multiply_tte, d128_add_tte, d128_fma_tte;
// GoUbdKernelGapWorkOrder.md L1, L5, FMA).
//
// The division by d = 10^j (1 <= j <= 76) is by a reciprocal. With l = bitLen(d) - 1,
// s = max(l - 6, 0) and m = floor(2^(128+s) / d), for a dividend p < d * 2^120 and
// a = floor(p / 2^s), the estimate qe = floor(a * m / 2^128) is q = floor(p / d) or
// q - 1:
//   - a < 2^127: for s = l - 6, a < d * 2^(120-s) < 2^(l+1+120-l+6); for s = 0,
//     d <= 100 < 2^7 and a = p < 2^127.
//   - m < 2^125, since m <= 2^(128+s) / 2^l.
//   - qe <= p / d, since a <= p / 2^s and m <= 2^(128+s) / d.
//   - p / d - a * m / 2^128 < (a + m + 1) / 2^128 < 1, so q < qe + 2.
// For j <= 34 the remainder p - qe * d is in [0, 2d), below 2^128 (2 * 10^34 < 2^115),
// so it is exact from the low 128 bits alone, and one comparison with d corrects qe.
// Past j = 34 (divRemPow10_256) the divisor and the remainder take four words; the
// bound on m and the proof are unchanged. The quotients here are below
// 10^34 + 1 < 2^120, inside the bound.
//
// mul64/add64/sub64 are Go's bits.Mul64/Add64/Sub64, so the ties-to-even kernels read
// as the Go reference does.
//
// In Kotlin: a function returns one value, so there is no mul64 / add64 / sub64 /
// pow10_4. The kernels write the product out (umulHi_64_64x64 for the high word);
// carry / borrow / borrow128 are the carry of a + b (or a + b + 1) and the borrow of
// a - b or of a 128-bit subtraction; pow10w(t, i) is word i of pow10_4(t); and
// divRemPow10_recip128 / divRemPow10_256 return a TteWords (a value class in this repo).
// shl64 / shr64 give 0 for a shift by 64, as Go's shifts do (Kotlin's mask the count).

/** The quotient and remainder words of a division by 10^j (a value class: 6 slots). */
internal value class TteWords(
    val q0: Long,
    val q1: Long,
    val r0: Long,
    val r1: Long,
    val r2: Long,
    val r3: Long,
)

/** 1 when a sum s = a + b (mod 2^64) carried out of a. */
internal fun carry(s: Long, a: Long): Long {
    return if ((s xor Long.MIN_VALUE) < (a xor Long.MIN_VALUE)) 1L else 0L
}

/** 1 when a - b borrows. */
internal fun borrow(a: Long, b: Long): Long {
    return if ((a xor Long.MIN_VALUE) < (b xor Long.MIN_VALUE)) 1L else 0L
}

/** The borrow of the 128-bit (ah:al) - (bh:bl). */
internal fun borrow128(al: Long, ah: Long, bl: Long, bh: Long): Long {
    val b = borrow(al, bl)
    val h = ah - bh
    return borrow(ah, bh) or borrow(h, b)
}

/** The number of significant bits of w (0 for 0): Go's bits.Len64. */
internal fun bitLen_u64(w: Long): Int {
    return 64 - w.countLeadingZeroBits()
}

internal fun shl64(x: Long, n: Int): Long {
    return if (n >= 64) 0L else (x shl n)
}

internal fun shr64(x: Long, n: Int): Long {
    return if (n >= 64) 0L else (x ushr n)
}

internal fun p10lo(p: Int): Long {
    return pow10_128_dw0(p)
}

internal fun p10hi(p: Int): Long {
    return pow10_128_dw1(p)
}

/** The word i (0..3) of 10^t, t in [0, 77]. */
internal fun pow10w(t: Int, i: Int): Long {
    if (t <= 38) {
        return if (i == 0) p10lo(t) else if (i == 1) p10hi(t) else 0L
    }
    return if (i == 0) pow10_256_dw0(t - 39) else if (i == 1) pow10_256_dw1(t - 39)
        else if (i == 2) pow10_256_dw2(t - 39) else pow10_256_dw3(t - 39)
}

/** digitLen_u128 is the number of decimal digits of (hi:lo) (0 for 0): the estimate from
 *  the bit length is the count or one short, and it is short exactly when the value less
 *  10^t does not borrow. No data-dependent branch. */
internal fun digitLen_u128(lo: Long, hi: Long): Int {
    val n = if (hi != 0L) 64 + bitLen_u64(hi) else bitLen_u64(lo)
    val t = (n * 1233) shr 12
    return t + 1 - borrow128(lo, hi, p10lo(t), p10hi(t)).toInt()
}

/** digitLen_u256 is the number of decimal digits of (p3:p2:p1:p0), at most 77 (0 for 0):
 *  the estimate from the bit length is the count or one short, and it is short exactly
 *  when the value less 10^t does not borrow. The bit length is taken by selects: the
 *  values of one band vary in which word is the top one. */
internal fun digitLen_u256(p0: Long, p1: Long, p2: Long, p3: Long): Int {
    var n = bitLen_u64(p0)
    n = if (p1 != 0L) 64 + bitLen_u64(p1) else n
    n = if (p2 != 0L) 128 + bitLen_u64(p2) else n
    n = if (p3 != 0L) 192 + bitLen_u64(p3) else n
    val t = (n * 1233) shr 12
    var b = borrow(p0, pow10w(t, 0))
    b = borrow(p1, pow10w(t, 1)) or borrow(p1 - pow10w(t, 1), b)
    b = borrow(p2, pow10w(t, 2)) or borrow(p2 - pow10w(t, 2), b)
    b = borrow(p3, pow10w(t, 3)) or borrow(p3 - pow10w(t, 3), b)
    return t + 1 - b.toInt()
}

/** divRemPow10_recip128 returns (hi:lo) / 10^j and its remainder, for j in [1, 34] and a
 *  quotient below 2^120, by the reciprocal above and one correction. */
internal fun divRemPow10_recip128(lo: Long, hi: Long, j: Int): TteWords {
    val d0 = p10lo(j)
    val d1 = p10hi(j)
    val s = recip10_128_s(j and 63)
    val sh = s and 63
    var a0 = (lo ushr sh) or shl64(hi, 64 - sh)
    var a1 = hi ushr sh
    if (s >= 64) {
        a0 = hi ushr sh
        a1 = 0L
    }
    val m0 = recip10_128_m((j shl 1) and 127)
    val m1 = recip10_128_m(((j shl 1) or 1) and 127)
    // q = floor(a * m / 2^128).
    val h00 = umulHi_64_64x64(a0, m0)
    val l01 = a0 * m1
    val h01 = umulHi_64_64x64(a0, m1)
    val l10 = a1 * m0
    val h10 = umulHi_64_64x64(a1, m0)
    val l11 = a1 * m1
    val h11 = umulHi_64_64x64(a1, m1)
    val mid = h00 + l01
    val c1 = carry(mid, h00)
    val c2 = carry(mid + l10, mid)
    var t = h01 + h10
    var k1 = carry(t, h01)
    var q0 = t + c1
    k1 = k1 or carry(q0, t)
    t = q0 + l11
    var k2 = carry(t, q0)
    q0 = t + c2
    k2 = k2 or carry(q0, t)
    var q1 = h11 + k1 + k2
    // r = (hi:lo) - q * d, exact in 128 bits; one correction when r >= d.
    val rl = q0 * d0
    val rh = umulHi_64_64x64(q0, d0) + q0 * d1 + q1 * d0
    val r0 = lo - rl
    val r1 = hi - rh - borrow(lo, rl)
    val ge = 1L xor borrow128(r0, r1, d0, d1) // 1 when the remainder reaches d
    t = q0 + ge
    q1 += carry(t, q0)
    q0 = t
    val s0 = d0 and -ge
    val s1 = d1 and -ge
    // Two-word remainder: r2 and r3 are 0.
    return TteWords(q0, q1, r0 - s0, r1 - s1 - borrow(r0, s0), 0L, 0L)
}

/** divRemPow10_256 returns (p3:p2:p1:p0) / 10^j and the remainder, for j in [1, 76] and a
 *  quotient below 2^120: the reciprocal above, with the divisor and the remainder in four
 *  words, and one correction. */
internal fun divRemPow10_256(p0: Long, p1: Long, p2: Long, p3: Long, j: Int): TteWords {
    val d0 = pow10w(j, 0)
    val d1 = pow10w(j, 1)
    val d2 = pow10w(j, 2)
    val d3 = pow10w(j, 3)
    // a = p >> s, below 2^127: words w and w + 1 of p shifted by sh (s < 248, so w <= 3;
    // the words past p3 are zero).
    val s = recip10_128_s(j and 127)
    val w = s ushr 6
    val sh = s and 63
    val uw0 = if (w == 0) p0 else if (w == 1) p1 else if (w == 2) p2 else p3
    val uw1 = if (w == 0) p1 else if (w == 1) p2 else if (w == 2) p3 else 0L
    val uw2 = if (w == 0) p2 else if (w == 1) p3 else 0L
    val a0 = (uw0 ushr sh) or shl64(uw1, 64 - sh)
    val a1 = (uw1 ushr sh) or shl64(uw2, 64 - sh)
    val m0 = recip10_128_m((j shl 1) and 255)
    val m1 = recip10_128_m(((j shl 1) or 1) and 255)
    val h00 = umulHi_64_64x64(a0, m0)
    val l01 = a0 * m1
    val h01 = umulHi_64_64x64(a0, m1)
    val l10 = a1 * m0
    val h10 = umulHi_64_64x64(a1, m0)
    val l11 = a1 * m1
    val h11 = umulHi_64_64x64(a1, m1)
    val mid = h00 + l01
    val c1 = carry(mid, h00)
    val c2 = carry(mid + l10, mid)
    var t = h01 + h10
    var k1 = carry(t, h01)
    var q0 = t + c1
    k1 = k1 or carry(q0, t)
    t = q0 + l11
    var k2 = carry(t, q0)
    q0 = t + c2
    k2 = k2 or carry(q0, t)
    var q1 = h11 + k1 + k2
    // r = p - q * d, modulo 2^256.
    val t0 = q0 * d0
    val t1 = umulHi_64_64x64(q0, d0)
    val f1 = q0 * d1
    val g1 = umulHi_64_64x64(q0, d1)
    val f2 = q0 * d2
    val g2 = umulHi_64_64x64(q0, d2)
    val k1w = q1 * d0
    val e1 = umulHi_64_64x64(q1, d0)
    val k2w = q1 * d1
    val e2 = umulHi_64_64x64(q1, d1)
    var x1 = t1 + f1
    var c = carry(x1, t1)
    val x2a = g1 + f2
    var c3 = carry(x2a, g1)
    var x2 = x2a + c
    c3 = c3 or carry(x2, x2a)
    var x3 = g2 + q0 * d3 + c3
    val x1b = x1 + k1w
    c = carry(x1b, x1)
    x1 = x1b
    val x2b = x2 + e1
    c3 = carry(x2b, x2)
    val x2c = x2b + c
    c3 = c3 or carry(x2c, x2b)
    x2 = x2c
    x3 += c3
    val x2d = x2 + k2w
    c = carry(x2d, x2)
    x2 = x2d
    x3 += e2 + q1 * d2 + c
    // p - (x3:x2:x1:t0), four words.
    val r0 = p0 - t0
    var b = borrow(p0, t0)
    val r1 = p1 - x1 - b
    b = borrow(p1, x1) or borrow(p1 - x1, b)
    val r2 = p2 - x2 - b
    b = borrow(p2, x2) or borrow(p2 - x2, b)
    val r3 = p3 - x3 - b
    // r >= d: the borrow of r - d.
    var lt = borrow(r0, d0)
    lt = borrow(r1, d1) or borrow(r1 - d1, lt)
    lt = borrow(r2, d2) or borrow(r2 - d2, lt)
    lt = borrow(r3, d3) or borrow(r3 - d3, lt)
    val ge = lt xor 1L // 1 when the remainder reaches d
    t = q0 + ge
    q1 += carry(t, q0)
    q0 = t
    val mask = -ge
    val s0 = d0 and mask
    val s1 = d1 and mask
    val s2 = d2 and mask
    val s3 = d3 and mask
    b = borrow(r0, s0)
    val n0 = r0 - s0
    val n1 = r1 - s1 - b
    b = borrow(r1, s1) or borrow(r1 - s1, b)
    val n2 = r2 - s2 - b
    b = borrow(r2, s2) or borrow(r2 - s2, b)
    val n3 = r3 - s3 - b
    return TteWords(q0, q1, n0, n1, n2, n3)
}
