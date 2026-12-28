// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive


// The U256 add/sub/subAbs family (PrimitiveLayer.md Section 4.2), in the D9 full
// segment grammar op_result_operands. The limb forms (operand-major, ascending per D23)
// are the uniform-API implementations. Unlike the wrapping U128 vocabulary, the add/sub
// forms trap where the result must fit: overflow on add, underflow on sub.
//
// In Kotlin: 4-limb ripple carry/borrow chains over signed Long, detecting carry with
// the unsignedLT idiom of PrimitiveLayer.md Section 6.2; the traps route through
// impossible.

/**
 * Returns `x + y` as a U256; cannot overflow.
 */
fun add_256_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U256 {
    val r0 = xDw0 + yDw0
    val c = carryBitOf(r0, xDw0)
    val s1 = xDw1 + yDw1
    val c1 = carryBitOf(s1, xDw1)
    val r1 = s1 + c
    val r2 = c1 or carryBitOf(r1, s1) // 129th-bit carry into dw2
    return U256(r0, r1, r2, 0L)
}

/**
 * Returns `x + y`, trapping on 256-bit overflow.
 */
fun add_256_256x64(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, y: Long): U256 {
    val r0 = xDw0 + y
    var c = carryBitOf(r0, xDw0)
    val r1 = xDw1 + c
    c = carryBitOf(r1, xDw1)
    val r2 = xDw2 + c
    c = carryBitOf(r2, xDw2)
    val r3 = xDw3 + c
    c = carryBitOf(r3, xDw3)
    if (c != 0L) {
        impossible("add_256_256x64 overflow")
    }
    return U256(r0, r1, r2, r3)
}

/**
 * Returns `x + y`, trapping on 256-bit overflow.
 */
fun add_256_256x128(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, yDw0: Long, yDw1: Long
): U256 {
    val r0 = xDw0 + yDw0
    var c = carryBitOf(r0, xDw0)
    val s1 = xDw1 + yDw1
    val c1 = carryBitOf(s1, xDw1)
    val r1 = s1 + c
    c = c1 or carryBitOf(r1, s1)
    val r2 = xDw2 + c
    c = carryBitOf(r2, xDw2)
    val r3 = xDw3 + c
    c = carryBitOf(r3, xDw3)
    if (c != 0L) {
        impossible("add_256_256x128 overflow")
    }
    return U256(r0, r1, r2, r3)
}

/**
 * Returns `x + y`, trapping on 256-bit overflow.
 */
fun add_256_256x256(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long,
    yDw0: Long, yDw1: Long, yDw2: Long, yDw3: Long
): U256 {
    val r0 = xDw0 + yDw0
    var c = carryBitOf(r0, xDw0)
    val s1 = xDw1 + yDw1
    val c1 = carryBitOf(s1, xDw1)
    val r1 = s1 + c
    c = c1 or carryBitOf(r1, s1)
    val s2 = xDw2 + yDw2
    val c2 = carryBitOf(s2, xDw2)
    val r2 = s2 + c
    c = c2 or carryBitOf(r2, s2)
    val s3 = xDw3 + yDw3
    val c3 = carryBitOf(s3, xDw3)
    val r3 = s3 + c
    c = c3 or carryBitOf(r3, s3)
    if (c != 0L) {
        impossible("add_256_256x256 overflow")
    }
    return U256(r0, r1, r2, r3)
}

/**
 * Returns `x - y`, trapping on underflow.
 */
fun sub_256_256x256(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long,
    yDw0: Long, yDw1: Long, yDw2: Long, yDw3: Long
): U256 {
    val r0 = xDw0 - yDw0
    var b = carryBitOf(xDw0, yDw0)
    val d1 = xDw1 - yDw1
    val b1 = carryBitOf(xDw1, yDw1)
    val r1 = d1 - b
    b = b1 or carryBitOf(d1, b)
    val d2 = xDw2 - yDw2
    val b2 = carryBitOf(xDw2, yDw2)
    val r2 = d2 - b
    b = b2 or carryBitOf(d2, b)
    val d3 = xDw3 - yDw3
    val b3 = carryBitOf(xDw3, yDw3)
    val r3 = d3 - b
    b = b3 or carryBitOf(d3, b)
    if (b != 0L) {
        impossible("sub_256_256x256 underflow")
    }
    return U256(r0, r1, r2, r3)
}

// Returns `|x - y|` and whether the operands were swapped (y > x).
// Branch-free conditional negate; the borrow flag is the swap flag (D14).
fun subAbs_d128swap_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): Diff128Swap {
    val borrow0 = carryBitOf(xDw0, yDw0)
    val lo = xDw0 - yDw0
    val hi = xDw1 - yDw1 - borrow0
    val swap = unsignedLT(xDw1, yDw1) || (xDw1 == yDw1 && borrow0 != 0L)
    val mask = if (swap) -1L else 0L
    val mlo = lo xor mask
    val mhi = hi xor mask
    val rlo = mlo - mask
    val rhi = mhi - mask - carryBitOf(mlo, mask)
    return Diff128Swap(rlo, rhi, swap)
}

// -1/0/+1 unsigned 256-bit compare, high limb first (the cross-platform
// sweep's cmp_int_256x256).
fun cmp_int_256x256(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long,
    yDw0: Long, yDw1: Long, yDw2: Long, yDw3: Long
): Int {
    var c = ucmp_int_64x64(xDw3, yDw3)
    if (c != 0) {
        return c
    }
    c = ucmp_int_64x64(xDw2, yDw2)
    if (c != 0) {
        return c
    }
    c = ucmp_int_64x64(xDw1, yDw1)
    if (c != 0) {
        return c
    }
    return ucmp_int_64x64(xDw0, yDw0)
}

/**
 * Returns `|x - y|` and whether the operands were swapped (y > x).
 * Single-pass borrow chain + branch-free conditional negate (D2).
 */
fun subAbs_d256swap_256x128(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, yDw0: Long, yDw1: Long
): Diff256Swap {
    return subAbs_d256swap_256x256(xDw0, xDw1, xDw2, xDw3, yDw0, yDw1, 0L, 0L)
}

/**
 * Returns `|x - y|` and whether the operands were swapped (y > x).
 * Single-pass borrow chain + branch-free conditional negate (D2).
 */
fun subAbs_d256swap_256x256(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long,
    yDw0: Long, yDw1: Long, yDw2: Long, yDw3: Long
): Diff256Swap {
    // diff = x - y (mod 2^256), swap = borrow-out (x < y); then
    // (diff ^ mask) + (mask and 1) negates the diff when swap.
    val d0 = xDw0 - yDw0
    var b = carryBitOf(xDw0, yDw0)
    val t1 = xDw1 - yDw1
    val b1 = carryBitOf(xDw1, yDw1)
    val d1 = t1 - b
    b = b1 or carryBitOf(t1, b)
    val t2 = xDw2 - yDw2
    val b2 = carryBitOf(xDw2, yDw2)
    val d2 = t2 - b
    b = b2 or carryBitOf(t2, b)
    val t3 = xDw3 - yDw3
    val b3 = carryBitOf(xDw3, yDw3)
    val d3 = t3 - b
    b = b3 or carryBitOf(t3, b)

    val swap = b != 0L
    val mask = if (swap) -1L else 0L
    val n0 = d0 xor mask
    val n1 = d1 xor mask
    val n2 = d2 xor mask
    val n3 = d3 xor mask
    val add = mask and 1L
    val r0 = n0 + add
    var c = carryBitOf(r0, n0)
    val r1 = n1 + c
    c = carryBitOf(r1, n1)
    val r2 = n2 + c
    c = carryBitOf(r2, n2)
    val r3 = n3 + c
    return Diff256Swap(r0, r1, r2, r3, swap)
}
