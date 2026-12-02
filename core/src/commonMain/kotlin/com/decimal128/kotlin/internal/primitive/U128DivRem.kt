// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The 128-bit divRem family (PrimitiveLayer.md Section 4.2, D15).
//
// In Kotlin: the 128/64 quotient-fits step is divlu (Knuth Algorithm D, two corrected
// 32-bit digits); the 128/128 is one clz-normalized single quotient digit plus
// multiply-back. divlu is an internal helper the simple-division unit uses too.

/**
 * Returns `(x / y, x % y)` for a 64-bit divisor; `y` nonzero.
 */
fun divRem_q128r64_128x64(xDw0: Long, xDw1: Long, y: Long): Quot128Rem64 {
    demand("division by zero", y != 0L)
    val q1 = udiv_64_64x64(xDw1, y)
    val r1 = xDw1 - q1 * y // xDw1 % y via mul-back; reuses q1 (HotSpot does not fuse udiv/urem)
    val lo = Quot128Rem64()
    divlu(lo, r1, xDw0, y) // r1 < y, quotient fits 64
    // divlu filled lo with (quotDw0, 0, remDw0); promote it to the 128-bit
    // result in place by setting the high quotient limb -- reuse the buffer.
    lo.quotDw1 = q1
    return lo
}

/**
 * Returns `(x / y, x % y)` for a 192-bit dividend `(xDw2:xDw1:xDw0)` and a 64-bit
 * divisor, when the quotient fits 128 bits (PrimitiveLayer.md D54). Precondition:
 * `xDw2 <u y`, which is exactly that bound and also excludes `y == 0`. Two quotient
 * words, high first: one M&G reciprocal build + two DIV2BY1 steps.
 */
fun divRem_q128r64_192x64(xDw0: Long, xDw1: Long, xDw2: Long, y: Long): Quot128Rem64 {
    verify("quotient exceeds 128 bits") { xDw2.toULong() < y.toULong() }
    val out = Quot128Rem64()
    val shift = y.countLeadingZeroBits()
    val dn = y shl shift
    val v = vReciprocal_64_64_mg(dn)
    var u2 = xDw2
    var u1 = xDw1
    var u0 = xDw0
    if (shift != 0) {
        u2 = (xDw2 shl shift) or (xDw1 ushr (64 - shift))
        u1 = (xDw1 shl shift) or (xDw0 ushr (64 - shift))
        u0 = xDw0 shl shift
    }
    divRem_q64r64_128x64x64_v_mg(out, u2, u1, dn, v)
    val q1 = out.quotDw0
    divRem_q64r64_128x64x64_v_mg(out, out.remDw0, u0, dn, v)
    out.quotDw1 = q1
    out.remDw0 = out.remDw0 ushr shift
    return out
}

/**
 * Returns `(x / y, x % y)`; `y` nonzero (D15).
 */
fun divRem_q128r128_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): Quot128Rem128 {
    demand("division by zero", (yDw0 or yDw1) != 0L)

    if (yDw1 == 0L) {
        val qr = divRem_q128r64_128x64(xDw0, xDw1, yDw0)
        return Quot128Rem128(qr.quotDw0, qr.quotDw1, qr.remDw0, 0L)
    }
    if (cmp_int_128x128(xDw0, xDw1, yDw0, yDw1) < 0) {
        return Quot128Rem128(0L, 0L, xDw0, xDw1) // x < y
    }
    return divHiDivisor(xDw0, xDw1, yDw0, yDw1)
}

// x >= y, y >= 2^64. One normalized Knuth quotient digit (q < 2^64) with
// multiply-back correction.
private fun divHiDivisor(x0: Long, x1: Long, y0: Long, y1: Long): Quot128Rem128 {
    val s = clz_int_64(y1)
    val yN0 = y0 shl s
    val yN1: Long
    val xN2: Long
    val xN1: Long
    val xN0 = x0 shl s
    if (s == 0) {
        yN1 = y1
        xN2 = 0L
        xN1 = x1
    } else {
        yN1 = (y1 shl s) or (y0 ushr (64 - s))
        xN2 = x1 ushr (64 - s)
        xN1 = (x1 shl s) or (x0 ushr (64 - s))
    }

    val est = Quot128Rem64()
    divlu(est, xN2, xN1, yN1)
    var qhat = est.quotDw0

    val h0 = umulHi_64_64x64(qhat, yN0)
    val pr0 = qhat * yN0
    val h1 = umulHi_64_64x64(qhat, yN1)
    val pr1 = h0 + qhat * yN1
    val pr2 = h1 + carryBitOf(pr1, h0)

    var r0 = xN0 - pr0
    val bA = carryBitOf(xN0, pr0)
    val t1 = xN1 - pr1
    val bB = carryBitOf(xN1, pr1)
    var r1 = t1 - bA
    val b = bB or carryBitOf(t1, bA)
    var r2 = xN2 - pr2 - b

    while (r2 != 0L) {
        qhat -= 1L
        val nr0 = r0 + yN0
        val c0 = carryBitOf(nr0, r0)
        val s1 = r1 + yN1
        val c1a = carryBitOf(s1, r1)
        val nr1 = s1 + c0
        val c1 = c1a or carryBitOf(nr1, s1)
        r0 = nr0
        r1 = nr1
        r2 += c1
    }

    val remLo = if (s == 0) r0 else (r0 ushr s) or (r1 shl (64 - s))
    val remHi = r1 ushr s
    return Quot128Rem128(qhat, 0L, remLo, remHi)
}

// (u1:u0) / v with u1 < v (quotient fits 64). Knuth Algorithm D, two 32-bit
// digits (Hacker's Delight divlu). Shared interior helper (Section 3.4).
internal fun divlu(out: Quot128Rem64, u1: Long, u0: Long, v: Long) {
    verify("") { out.quotDw1 == 0L }
    val b = 1L shl 32
    val s = clz_int_64(v)
    val vN = v shl s
    val vn1 = vN ushr 32
    val vn0 = vN and 0xFFFF_FFFFL
    val un32 = if (s == 0) u1 else (u1 shl s) or (u0 ushr (64 - s))
    val un10 = u0 shl s
    val un1 = un10 ushr 32
    val un0 = un10 and 0xFFFF_FFFFL

    var q1 = udiv_64_64x64(un32, vn1)
    var rhat = un32 - q1 * vn1
    while (!unsignedLT(q1, b) || unsignedLT(b * rhat + un1, q1 * vn0)) {
        q1 -= 1L
        rhat += vn1
        if (!unsignedLT(rhat, b)) {
            break
        }
    }

    val un21 = un32 * b + un1 - q1 * vN
    var q0 = udiv_64_64x64(un21, vn1)
    rhat = un21 - q0 * vn1
    while (!unsignedLT(q0, b) || unsignedLT(b * rhat + un0, q0 * vn0)) {
        q0 -= 1L
        rhat += vn1
        if (!unsignedLT(rhat, b)) {
            break
        }
    }

    val rem = (un21 * b + un0 - q0 * vN) ushr s
    val q = q1 * b + q0
    out.quotDw0 = q
    out.remDw0 = rem
}
