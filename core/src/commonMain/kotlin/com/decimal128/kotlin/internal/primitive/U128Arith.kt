// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The U128 core vocabulary (PrimitiveLayer.md Section 5, D5): the uniformly named
// operations through which core code expresses all 128-bit arithmetic. The limb forms
// (xDw0, xDw1, ... -- operand-major, ascending per D23) are the uniform-API
// implementations. Arithmetic is wrapping (bit-bucket semantics), matching the native
// &+ / &- / &* expressions these calls replace in core.
//
// In Kotlin: there is no native 128-bit type, so each body synthesizes the result from
// the two signed Long limbs with the unsigned idioms of PrimitiveLayer.md Section 6.2;
// Long +/-/* wrap.

fun add_128_128x128(out: U128, xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long) {
    val lo = xDw0 + yDw0
    val hi = xDw1 + yDw1 + carryBitOf(lo, xDw0)
    out.dw0 = lo
    out.dw1 = hi
}

fun add_128_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U128 {
    val out = U128()
    add_128_128x128(out, xDw0, xDw1, yDw0, yDw1)
    return out
}

fun sub_128_128x128(out: U128, xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long) {
    val lo = xDw0 - yDw0
    val hi = xDw1 - yDw1 - carryBitOf(xDw0, yDw0)
    out.dw0 = lo
    out.dw1 = hi
}

fun sub_128_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U128 {
    val out = U128()
    sub_128_128x128(out, xDw0, xDw1, yDw0, yDw1)
    return out
}

fun mul_128_128x128(out: U128, xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long) {
    val lo = xDw0 * yDw0
    val hi = umulHi_64_64x64(xDw0, yDw0) + xDw0 * yDw1 + xDw1 * yDw0
    out.dw0 = lo
    out.dw1 = hi
}

fun mul_128_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U128 {
    val out = U128()
    mul_128_128x128(out, xDw0, xDw1, yDw0, yDw1)
    return out
}

fun shl_128_128(xDw0: Long, xDw1: Long, n: Int): U128 {
    verify("") { n in 0..127 }
    if (n == 0) {
        return U128(xDw0, xDw1)
    }
    if (n < 64) {
        val hi = (xDw1 shl n) or (xDw0 ushr (64 - n))
        val lo = xDw0 shl n
        return U128(lo, hi)
    }
    // 64 <= n < 128: Kotlin shifts mask the count to 6 bits, so n-64 here.
    return U128(0L, xDw0 shl (n - 64))
}

fun shr_128_128(xDw0: Long, xDw1: Long, n: Int): U128 {
    verify("") { n in 0..127 }
    if (n == 0) {
        return U128(xDw0, xDw1)
    }
    if (n < 64) {
        val lo = (xDw0 ushr n) or (xDw1 shl (64 - n))
        val hi = xDw1 ushr n
        return U128(lo, hi)
    }
    // 64 <= n < 128
    return U128(xDw1 ushr (n - 64), 0L)
}

fun and_128_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U128 {
    return U128(xDw0 and yDw0, xDw1 and yDw1)
}

fun or_128_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): U128 {
    return U128(xDw0 or yDw0, xDw1 or yDw1)
}

fun not_128_128(xDw0: Long, xDw1: Long): U128 {
    return U128(xDw0.inv(), xDw1.inv())
}

// -1/0/+1 unsigned 128-bit compare: high limb first, the low limb to break a
// tie.
fun cmp_int_128x128(xDw0: Long, xDw1: Long, yDw0: Long, yDw1: Long): Int {
    val hiCmp = ucmp_int_64x64(xDw1, yDw1)
    return if (hiCmp != 0) hiCmp else ucmp_int_64x64(xDw0, yDw0)
}

fun isZero_bool_128(xDw0: Long, xDw1: Long): Boolean {
    return (xDw0 or xDw1) == 0L
}

// Composes a U128 from its low and high dwords (signed dwords, read as
// unsigned).
fun fromLoHi_128_64x64(dw0: Long, dw1: Long): U128 {
    return U128(dw0, dw1)
}

// Full-width 64*64->128 product (PrimitiveLayer.md Section 4.2).
fun mul_128_64x64(x: Long, y: Long): U128 {
    return U128(x * y, umulHi_64_64x64(x, y))
}
