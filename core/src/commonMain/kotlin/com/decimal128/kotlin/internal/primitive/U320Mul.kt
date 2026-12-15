// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// U320 multiplies (nothing in the library uses them now). In every port but Zig, each
// product is written out as 64x64 -> 128 limb products in comba (column) order into an
// accumulator wide enough that a column sum never loses a carry -- the shape of
// mul512_256x256 (DivPow10RecipMul256).
//
// In Kotlin: the products are x * y and umulHi_64_64x64 (the Math.unsignedMultiplyHigh
// intrinsic on the JVM, umulHiPortable on native / wasm) into a scalar three-Long
// column accumulator acc0:acc1:acc2, carries by carryBitOf, so a call allocates only
// its result. The comba text is emitted by gen_recipmul320.py's kotlin_comba.

// x * y for two 48-digit coefficients (each < 2^160, so the product is < 2^320):
// the 3x3 comba, nine limb products.
fun mul_320_192x192(a0: Long, a1: Long, a2: Long, b0: Long, b1: Long, b2: Long): U320 {
    var acc0 = 0L
    var acc1 = 0L
    var acc2 = 0L
    var lo: Long
    var hi: Long
    var n0: Long
    var n1: Long
    var n1b: Long
    // column 0
    lo = a0 * b0; hi = umulHi_64_64x64(a0, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r0 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 1
    lo = a0 * b1; hi = umulHi_64_64x64(a0, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * b0; hi = umulHi_64_64x64(a1, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r1 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 2
    lo = a0 * b2; hi = umulHi_64_64x64(a0, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * b1; hi = umulHi_64_64x64(a1, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * b0; hi = umulHi_64_64x64(a2, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r2 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 3
    lo = a1 * b2; hi = umulHi_64_64x64(a1, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * b1; hi = umulHi_64_64x64(a2, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r3 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 4
    lo = a2 * b2; hi = umulHi_64_64x64(a2, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r4 = acc0
    val r5 = acc1
    verify("mul_320_192x192 overflow") { r5 == 0L }
    return U320(r0, r1, r2, r3, r4)
}

// The full 640-bit product x * y as (lo, hi) halves: the 5x5 comba, 25 limb
// products. The recipmul divPow10 kernel's reciprocal multiply.
fun mulWide_640_320x320(
    a0: Long, a1: Long, a2: Long, a3: Long, a4: Long,
    b0: Long, b1: Long, b2: Long, b3: Long, b4: Long
): U640 {
    var acc0 = 0L
    var acc1 = 0L
    var acc2 = 0L
    var lo: Long
    var hi: Long
    var n0: Long
    var n1: Long
    var n1b: Long
    // column 0
    lo = a0 * b0; hi = umulHi_64_64x64(a0, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r0 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 1
    lo = a0 * b1; hi = umulHi_64_64x64(a0, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * b0; hi = umulHi_64_64x64(a1, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r1 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 2
    lo = a0 * b2; hi = umulHi_64_64x64(a0, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * b1; hi = umulHi_64_64x64(a1, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * b0; hi = umulHi_64_64x64(a2, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r2 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 3
    lo = a0 * b3; hi = umulHi_64_64x64(a0, b3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * b2; hi = umulHi_64_64x64(a1, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * b1; hi = umulHi_64_64x64(a2, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * b0; hi = umulHi_64_64x64(a3, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r3 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 4
    lo = a0 * b4; hi = umulHi_64_64x64(a0, b4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * b3; hi = umulHi_64_64x64(a1, b3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * b2; hi = umulHi_64_64x64(a2, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * b1; hi = umulHi_64_64x64(a3, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * b0; hi = umulHi_64_64x64(a4, b0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r4 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 5
    lo = a1 * b4; hi = umulHi_64_64x64(a1, b4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * b3; hi = umulHi_64_64x64(a2, b3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * b2; hi = umulHi_64_64x64(a3, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * b1; hi = umulHi_64_64x64(a4, b1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r5 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 6
    lo = a2 * b4; hi = umulHi_64_64x64(a2, b4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * b3; hi = umulHi_64_64x64(a3, b3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * b2; hi = umulHi_64_64x64(a4, b2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r6 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 7
    lo = a3 * b4; hi = umulHi_64_64x64(a3, b4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * b3; hi = umulHi_64_64x64(a4, b3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r7 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 8
    lo = a4 * b4; hi = umulHi_64_64x64(a4, b4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r8 = acc0
    val r9 = acc1
    return U640(U320(r0, r1, r2, r3, r4), U320(r5, r6, r7, r8, r9))
}

// ----- Width-aware multiply by 10^k (Swift D-4) -----

// x * 10^k, 0 <= k <= 96; the product must fit 320 bits.
//
// 10^k is read at its own width, never built as a five-limb value: 1 limb for
// k <= 19 (10^19 < 2^64), 2 for k <= 38 (region A), 3 for k <= 57 (10^57 <
// 2^192; region B's top dword is zero), 4 for k <= 77 (region B), 5 for
// 78..96 (region C). Only x's nonzero limbs take part, so a three-limb 48-digit
// coefficient times 10^k (k <= 19) costs three limb products, not fifteen.
// Region B's zero low dword for k >= 64 is part of the value (2^64 divides
// 10^k), not padding, and is not special-cased.
fun mulPow10_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, k: Int): U320 {
    verify("") { (k >= 0) && (k <= 96) }
    if (k == 0) {
        return U320(x0, x1, x2, x3, x4)
    }
    // A three-limb x (every 48-digit coefficient) times a three-limb 10^k (k <= 57):
    // the straight-line 3x3 product (K-6; Go's Phase 5 option A).
    if (((x3 or x4) == 0L) && (k <= 57)) {
        if (k <= 38) {
            return mul_320_192x192(x0, x1, x2, pow10_128_dw0(k), pow10_128_dw1(k), 0L)
        }
        val i = k - 39
        return mul_320_192x192(x0, x1, x2, pow10_256_dw0(i), pow10_256_dw1(i), pow10_256_dw2(i))
    }
    if (k <= 38) {
        return mulTrunc_320(
            x0, x1, x2, x3, x4, pow10_128_dw0(k), pow10_128_dw1(k), 0L, 0L, 0L,
            if (k <= 19) 1 else 2
        )
    }
    if (k <= 77) {
        val i = k - 39
        return mulTrunc_320(
            x0, x1, x2, x3, x4, pow10_256_dw0(i), pow10_256_dw1(i), pow10_256_dw2(i),
            pow10_256_dw3(i), 0L, if (k <= 57) 3 else 4
        )
    }
    val i = k - 78
    return mulTrunc_320(
        x0, x1, x2, x3, x4, pow10_320_dw0(i), pow10_320_dw1(i), pow10_320_dw2(i),
        pow10_320_dw3(i), pow10_320_dw4(i), 5
    )
}

// x * m for an mLen-limb m, the product known to fit 320 bits: operand-scanning
// schoolbook over x's nonzero limbs and m's limbs only.
private fun mulTrunc_320(
    x0: Long, x1: Long, x2: Long, x3: Long, x4: Long,
    m0: Long, m1: Long, m2: Long, m3: Long, m4: Long, mLen: Int
): U320 {
    val a = longArrayOf(x0, x1, x2, x3, x4)
    val m = longArrayOf(m0, m1, m2, m3, m4)
    val xLen = limbLen_320(x0, x1, x2, x3, x4)
    verify("mulPow10_320 overflow") { (xLen == 0) || (xLen + mLen <= 6) }
    val r = LongArray(5)
    var i = 0
    while (i < xLen) {
        var carry = 0L
        var j = 0
        while ((j < mLen) && (i + j < 5)) {
            val lo = a[i] * m[j]
            val hi = umulHi_64_64x64(a[i], m[j])
            val s1 = lo + r[i + j]
            val s2 = s1 + carry
            r[i + j] = s2
            carry = hi + carryBitOf(s1, lo) + carryBitOf(s2, s1)
            j += 1
        }
        if (i + mLen < 5) {
            r[i + mLen] = carry
        } else {
            val c = carry
            verify("mulPow10_320 overflow") { c == 0L }
        }
        i += 1
    }
    return U320(r[0], r[1], r[2], r[3], r[4])
}

// x * y for a one-limb y; the product must fit 320 bits (exp's range
// reduction n * ln10).
fun mul_320_320x64(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, y: Long): U320 {
    return mulTrunc_320(x0, x1, x2, x3, x4, y, 0L, 0L, 0L, 0L, if (y == 0L) 0 else 1)
}
