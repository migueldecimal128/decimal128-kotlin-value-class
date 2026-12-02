// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The mulPow10 family (PrimitiveLayer.md D4): multiply by 10^pow10, table-driven over
// the POW10 store (10^0..10^38 as two-dword entries, 10^39..10^77 as four-dword
// entries read through pow10_256_dw0..3), dispatching by result width and operand
// magnitude, and trapping where the result must fit. The Int exponent operand is
// implied by the op name.
//
// In Kotlin: the D4 fused forms are omitted (D25).

// Returns the low 128 bits of `x * 10^pow10` (wrapping).
fun mulPow10_128_128(out: U128, xDw0: Long, xDw1: Long, pow10: Int) {
    mul_128_128x128(out, xDw0, xDw1, pow10_128_dw0(pow10), pow10_128_dw1(pow10))
}

fun mulPow10_128_128(xDw0: Long, xDw1: Long, pow10: Int): U128 {
    val out = U128()
    mulPow10_128_128(out, xDw0, xDw1, pow10)
    return out
}

/**
 * Returns `x * 10^pow10` as a U256, trapping where the result must fit.
 */
fun mulPow10_256_128(xDw0: Long, xDw1: Long, pow10: Int): U256 {
    if (pow10 <= 38) {
        return mul_256_128x128(xDw0, xDw1, pow10_128_dw0(pow10), pow10_128_dw1(pow10))
    }
    if (pow10 <= 77) {
        val b = pow10 - 39
        return mul_256_256x128(
            pow10_256_dw0(b), pow10_256_dw1(b), pow10_256_dw2(b), pow10_256_dw3(b), xDw0, xDw1
        )
    }
    impossible("mulPow10: pow10 exceeds maximum of 77")
}

/**
 * Returns `x * 10^pow10`, trapping where the result must fit.
 */
fun mulPow10_256_256(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, pow10: Int): U256 {
    // Dispatches to the narrowest exact multiply; only a wide x with a high power
    // reaches the conservative mul_256_256x256.
    val hiZero = (xDw2 or xDw3) == 0L

    if (pow10 <= 0) {
        demand("", pow10 >= 0)
        return U256(xDw0, xDw1, xDw2, xDw3)
    }
    if (pow10 <= 19) {
        val p64 = pow10_128_dw0(pow10) // 10^0..10^19 fit 64 bits
        if (hiZero) {
            return mul_256_128x64(xDw0, xDw1, p64)
        }
        return mul_256_256x64(xDw0, xDw1, xDw2, xDw3, p64)
    }
    if (pow10 <= 38) {
        val p0 = pow10_128_dw0(pow10)
        val p1 = pow10_128_dw1(pow10)
        if (hiZero) {
            return mul_256_128x128(xDw0, xDw1, p0, p1)
        }
        return mul_256_256x128(xDw0, xDw1, xDw2, xDw3, p0, p1)
    }
    if (pow10 <= 77) {
        val b = pow10 - 39
        val q0 = pow10_256_dw0(b)
        val q1 = pow10_256_dw1(b)
        val q2 = pow10_256_dw2(b)
        val q3 = pow10_256_dw3(b)
        if (hiZero) {
            if (xDw1 == 0L) {
                return mul_256_256x64(q0, q1, q2, q3, xDw0)
            }
            return mul_256_256x128(q0, q1, q2, q3, xDw0, xDw1)
        }
        return mul_256_256x256(xDw0, xDw1, xDw2, xDw3, q0, q1, q2, q3)
    }
    impossible("mulPow10: pow10 exceeds maximum of 77")
}

// Returns `x * 10^pow10 + addend`, interleaving the limb products with
// the addend's carry chain. Preconditions: pow10 in [0, 19], result
// fits 77 digits.
internal fun fusedMulPow10Add_256_256x64(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, pow10: Int, addend: Long
): U256 {
    // The D25 survivor (internal, Section 3.4) -- consumed by U256.from's
    // 19-digit-chunk accumulation.
    demand("fusedMulPow10Add: pow10 outside [0, 19]", pow10 >= 0 && pow10 <= 19)
    demand("overflows 77 digits", digitLen_int_256(xDw0, xDw1, xDw2, xDw3) + pow10 <= 77)
    val y = pow10_128_dw0(pow10) // 10^pow10 < 2^64

    val l0 = xDw0 * y
    val h0 = umulHi_64_64x64(xDw0, y)
    val l1 = xDw1 * y
    val h1 = umulHi_64_64x64(xDw1, y)
    val l2 = xDw2 * y
    val h2 = umulHi_64_64x64(xDw2, y)
    val l3 = xDw3 * y
    val h3 = umulHi_64_64x64(xDw3, y)
    verify("") { h3 == 0L } // no high limb by the no-overflow precondition

    val r0 = l0 + addend
    val c0 = carryBitOf(r0, l0)

    val r1t = h0 + l1
    val c1a = carryBitOf(r1t, h0)
    val r1 = r1t + c0
    val c1 = c1a + carryBitOf(r1, r1t)

    val r2t = h1 + l2
    val c2a = carryBitOf(r2t, h1)
    val r2 = r2t + c1
    val c2 = c2a + carryBitOf(r2, r2t)

    val r3t = h2 + l3
    val c3a = carryBitOf(r3t, h2)
    val r3 = r3t + c2
    val c3b = carryBitOf(r3, r3t)
    verify("") { c3a == 0L && c3b == 0L }

    return U256(r0, r1, r2, r3)
}
