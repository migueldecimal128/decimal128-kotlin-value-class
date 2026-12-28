// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Double bridges for the square-root seed (Core U256Sqrt). Both are decimal-agnostic
// bit math: render a 256-bit unsigned integer down to a Double (floor of its top 53
// bits) so the hardware sqrt can produce a ~15-digit seed, then widen that seed back
// into a 128-bit unsigned integer.

// `x * 2^n` built by constructing the power of two directly -- no libm
// dependency. `n` must keep `n + 1023` inside the Double exponent field
// (0 < n + 1023 < 2047), which holds for every bit index of a U256.
private fun scalb2(x: Double, n: Int): Double {
    return x * Double.fromBits((n + 1023).toLong() shl 52)
}

// Renders the top (at most) 53 bits of `x`, scaled by their bit position --
// i.e. `x` floored to Double precision. Used only to seed the Newton
// iteration, so discarding the low bits is immaterial.
fun u256ToFloorDouble(x: U256): Double {
    val bitLen = bitLen_int_256(x.dw0, x.dw1, x.dw2, x.dw3)
    if (bitLen == 0) {
        return 0.0
    }
    val hiBitLen = minOf(53, bitLen)
    val hiBitIndex = bitLen - hiBitLen
    // After dropping the low hiBitIndex bits, <=53 bits remain — all in dw0.
    val topBits = shr_256_256(x.dw0, x.dw1, x.dw2, x.dw3, hiBitIndex)
    val hiBits = topBits.dw0.toDouble() // <=53 bits, non-negative
    return scalb2(hiBits, hiBitIndex)
}

// Widens a finite, non-negative Double's integer value to a 128-bit
// unsigned integer, truncating any fraction. The seed value -- `sqrt` of a
// ~48-digit radicand -- is <= ~24 digits ~= 80 bits, so it always fits U128.
fun u128FromDouble(d: Double): U128 {
    val bits = d.toRawBits()
    val exp = ((bits shr 52) and 0x7FF).toInt() - 1023
    if (exp < 0) {
        return U128(0, 0)
    }
    val significand = (bits and ((1L shl 52) - 1)) or (1L shl 52)
    if (exp <= 52) {
        return U128(significand ushr (52 - exp), 0)
    }
    return shl_128_128(significand, 0, exp - 52)
}
