// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The U256 mul family (PrimitiveLayer.md Section 4.2), in the D9 full segment grammar.
// The limb forms (operand-major, ascending per D23) are the uniform-API
// implementations; ops trap where the result must fit. mul_256_128x64 has no core
// consumer (the D21 test), so it is Primitive-interior only (PrimitiveLayer.md Section
// 3.4), consumed by mulPow10_256_256.
//
// In Kotlin: schoolbook 64x64 partial products via umulHi, summed with explicit carry
// columns (the JVM-honest body for Swift's native multipliedFullWidth on UInt128).

// Returns `x * y`; the result fits in 192 bits by construction.
//
// Primitive-interior helper (Section 3.4, D21 test): no core consumes it, so it
// has no limb form and is `internal` -- invisible outside the module.
internal fun mul_256_128x64(xDw0: Long, xDw1: Long, y: Long): U256 {
    val p0lo = xDw0 * y
    val p0hi = umulHi_64_64x64(xDw0, y)
    val p1lo = xDw1 * y
    val p1hi = umulHi_64_64x64(xDw1, y)
    val mid = p0hi + p1lo
    val carry = carryBitOf(mid, p0hi)
    val hi = p1hi + carry
    return U256(p0lo, mid, hi, 0L)
}

/**
 * Returns the full-width 128*128->256 product.
 */
fun mul_256_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U256 {
    val p00lo = xDw0 * yDw0
    val p00hi = umulHi_64_64x64(xDw0, yDw0)
    val p01lo = xDw0 * yDw1
    val p01hi = umulHi_64_64x64(xDw0, yDw1)
    val p10lo = xDw1 * yDw0
    val p10hi = umulHi_64_64x64(xDw1, yDw0)
    val p11lo = xDw1 * yDw1
    val p11hi = umulHi_64_64x64(xDw1, yDw1)

    val r0 = p00lo

    val s1 = p00hi + p01lo
    val c1a = carryBitOf(s1, p00hi)
    val r1 = s1 + p10lo
    val c1b = carryBitOf(r1, s1)
    val carry1 = c1a + c1b

    val s2 = p01hi + p10hi
    val c2a = carryBitOf(s2, p01hi)
    val s2b = s2 + p11lo
    val c2b = carryBitOf(s2b, s2)
    val r2 = s2b + carry1
    val c2c = carryBitOf(r2, s2b)
    val carry2 = c2a + c2b + c2c

    val r3 = p11hi + carry2
    return U256(r0, r1, r2, r3)
}

/**
 * Returns `x * y`, trapping if the result exceeds 2^256.
 */
fun mul_256_256x64(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, y: Long): U256 {
    val p0lo = xDw0 * y
    val p0hi = umulHi_64_64x64(xDw0, y)
    val r0 = p0lo

    val p1lo = xDw1 * y
    val p1hi = umulHi_64_64x64(xDw1, y)
    val r1 = p1lo + p0hi
    val p1HiC = p1hi + carryBitOf(r1, p1lo)

    val p2lo = xDw2 * y
    val p2hi = umulHi_64_64x64(xDw2, y)
    val r2 = p2lo + p1HiC
    val p2HiC = p2hi + carryBitOf(r2, p2lo)

    val p3lo = xDw3 * y
    val p3hi = umulHi_64_64x64(xDw3, y)
    val r3 = p3lo + p2HiC
    val c3 = carryBitOf(r3, p3lo)

    if (p3hi != 0L || c3 != 0L) {
        impossible("mul_256_256x64 overflow")
    }
    return U256(r0, r1, r2, r3)
}

/**
 * Returns `x * y`, trapping if the result exceeds 2^256.
 */
fun mul_256_256x128(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, yDw0: Long, yDw1: Long
): U256 {
    // Built from two exact 128x128 subproducts: lo = (x0,x1)*y, hi = (x2,x3)*y; the
    // result is lo + (hi << 128).
    val lo = mul_256_128x128(xDw0, xDw1, yDw0, yDw1)
    val hi = mul_256_128x128(xDw2, xDw3, yDw0, yDw1)
    if ((hi.dw2 or hi.dw3) != 0L) {
        impossible("mul_256_256x128 overflow")
    }
    val r2 = lo.dw2 + hi.dw0
    val c = carryBitOf(r2, lo.dw2)
    val s3 = lo.dw3 + hi.dw1
    val c3a = carryBitOf(s3, lo.dw3)
    val r3 = s3 + c
    val c3 = c3a or carryBitOf(r3, s3)
    if (c3 != 0L) {
        impossible("mul_256_256x128 overflow")
    }
    return U256(lo.dw0, lo.dw1, r2, r3)
}

/**
 * Returns `x * y`, trapping if the result exceeds 2^256.
 */
fun mul_256_256x256(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long,
    yDw0: Long, yDw1: Long, yDw2: Long, yDw3: Long
): U256 {
    // Column accumulator over a 128-bit running sum (acc[0]=lo, acc[1]=hi,
    // acc[2]=overflow flag). NB the LongArray(3) acc is NOT a JVM heap cost: HotSpot
    // escape analysis scalar-replaces this straight-line, constant-indexed,
    // non-escaping array (measured 2026-07-03 on the Java twin -- byte-identical to
    // a hand-scalarized cLo/cHi/ov form, 48 B/op = the U256 result alone).
    // Scalarizing was evaluated and reverted (Punchlist).
    val acc = LongArray(3)

    acc[0] = xDw0 * yDw0
    acc[1] = umulHi_64_64x64(xDw0, yDw0)
    val r0 = acc[0]
    shift64(acc)

    addProduct(acc, xDw1, yDw0)
    addProduct(acc, xDw0, yDw1)
    val r1 = acc[0]
    shift64(acc)

    addProduct(acc, xDw2, yDw0)
    addProduct(acc, xDw1, yDw1)
    addProduct(acc, xDw0, yDw2)
    val r2 = acc[0]
    shift64(acc)

    addProduct(acc, xDw3, yDw0)
    addProduct(acc, xDw2, yDw1)
    addProduct(acc, xDw1, yDw2)
    addProduct(acc, xDw0, yDw3)
    val r3 = acc[0]
    shift64(acc)

    addProduct(acc, xDw3, yDw1)
    addProduct(acc, xDw2, yDw2)
    addProduct(acc, xDw1, yDw3)
    addProduct(acc, xDw3, yDw2)
    addProduct(acc, xDw2, yDw3)
    addProduct(acc, xDw3, yDw3)

    if (acc[2] != 0L || acc[0] != 0L || acc[1] != 0L) {
        impossible("mul_256_256x256 overflow")
    }
    return U256(r0, r1, r2, r3)
}

// acc += a*b in a 128-bit running column; didOverflow records a carry out of
// the column.
private fun addProduct(acc: LongArray, a: Long, b: Long) {
    val plo = a * b
    val phi = umulHi_64_64x64(a, b)
    val nlo = acc[0] + plo
    val c0 = carryBitOf(nlo, acc[0])
    val nhi = acc[1] + phi
    val c1 = carryBitOf(nhi, acc[1])
    val nhi2 = nhi + c0
    val c2 = carryBitOf(nhi2, nhi)
    acc[2] = acc[2] or (c1 or c2)
    acc[0] = nlo
    acc[1] = nhi2
}

private fun shift64(acc: LongArray) {
    acc[0] = acc[1]
    acc[1] = 0L
}
