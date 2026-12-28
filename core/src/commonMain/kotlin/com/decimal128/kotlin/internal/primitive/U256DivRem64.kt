// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The simple-division unit (PrimitiveLayer.md D3, Section 4.4): the full 256/64
// quotient and 64-bit remainder, divisor nonzero. It calls only downward, so the whole
// ladder ships behind the single uniform entry point divRem_q256r64_256x64; the
// dispatcher specializes by divisor width (power-of-two, 16-bit, 32-bit, 33-64-bit),
// and everything below it is platform-local decomposition (PrimitiveLayer.md Section
// 3.4). In every port but Zig, the 33-64-bit case uses Moller-Granlund Algorithm 4
// (DIV2BY1): one single-word reciprocal build, then four reciprocal-multiply steps
// with <= 2 corrections each -- no per-limb hardware divide.

private const val MASK16L: Long = 0x0000_0000_0000_FFFFL
private const val MASK32L: Long = 0x0000_0000_FFFF_FFFFL
private const val MASK48L: Long = 0x0000_FFFF_FFFF_FFFFL

/**
 * Returns `(x / y0, x % y0)` -- the simple-division unit
 * (PrimitiveLayer.md D3, Section 4.4), full 256/64 quotient and 64-bit
 * remainder, divisor nonzero.
 */
fun divRem_q256r64_256x64(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, y0: Long): Quot256Rem64 {
    if (y0 == 0L || y0 == 1L) {
        if (y0 == 0L) {
            impossible("division by zero")
        }
        return Quot256Rem64(xDw0, xDw1, xDw2, xDw3, 0L)
    }

    if (bitLen_int_256(xDw0, xDw1, xDw2, xDw3) <= 64) {
        val q0 = udiv_64_64x64(xDw0, y0)
        return Quot256Rem64(q0, 0L, 0L, 0L, xDw0 - q0 * y0) // xDw0 % y0 via mul-back; reuses q0
    }

    if ((y0 and (y0 - 1L)) == 0L) { // power of two
        val ntz = y0.countTrailingZeroBits()
        val mask = (1L shl ntz) - 1L
        val r = xDw0 and mask
        val q = shr_256_256(xDw0, xDw1, xDw2, xDw3, ntz)
        return Quot256Rem64(q, r)
    }

    if ((y0 ushr 32) == 0L) {
        if ((y0 ushr 16) == 0L) {
            return divRem16(xDw0, xDw1, xDw2, xDw3, y0)
        }
        return divRem32(xDw0, xDw1, xDw2, xDw3, y0)
    }

    return divRem256by64(xDw0, xDw1, xDw2, xDw3, y0)
}

// Moller-Granlund Algorithm 4 division: U256 / ULong, base 2^64, for the
// 33-64-bit-divisor strategy of `divRem_q256r64_256x64`. One reciprocal build
// (`vReciprocal_64_64_mg`) + four DIV2BY1 steps replace the four serial
// hardware divides -- no per-limb hardware divide, no Knuth machinery.
// Module-internal (not Core-facing), so Core reaches 256/64 only through the
// canonical dispatcher. Precondition: 33-64-bit divisor (`y >> 32 != 0`), so
// the normalization shift <= 31 and the top normalized limb `u4 < dn`.
private fun divRem256by64(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, y: Long): Quot256Rem64 {
    verify("") { (y ushr 32) != 0L } // 33-64-bit divisor: shift <= 31

    val shift = y.countLeadingZeroBits() // 0..31
    val dn = if (shift == 0) y else (y shl shift) // normalized, top bit set
    val v = vReciprocal_64_64_mg(dn)

    val u0 = if (shift == 0) xDw0 else (xDw0 shl shift)
    val u1 = if (shift == 0) xDw1 else (xDw1 shl shift) or (xDw0 ushr (64 - shift))
    val u2 = if (shift == 0) xDw2 else (xDw2 shl shift) or (xDw1 ushr (64 - shift))
    val u3 = if (shift == 0) xDw3 else (xDw3 shl shift) or (xDw2 ushr (64 - shift))
    val u4 = if (shift == 0) 0L else (xDw3 ushr (64 - shift))

    // One DIV2BY1 per quotient limb, high to low; running remainder starts at the
    // top normalized limb (< dn) and stays < dn after each step.
    var step = divRem_q64r64_128x64x64_v_mg(u4, u3, dn, v)
    val q3 = step.quotDw0
    var r = step.remDw0
    step = divRem_q64r64_128x64x64_v_mg(r, u2, dn, v)
    val q2 = step.quotDw0
    r = step.remDw0
    step = divRem_q64r64_128x64x64_v_mg(r, u1, dn, v)
    val q1 = step.quotDw0
    r = step.remDw0
    step = divRem_q64r64_128x64x64_v_mg(r, u0, dn, v)
    val q0 = step.quotDw0
    r = step.remDw0

    val remainder = if (shift == 0) r else (r ushr shift)
    return Quot256Rem64(q0, q1, q2, q3, remainder)
}

private fun divRem32(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, y0: Long): Quot256Rem64 {
    if ((y0 ushr 16) == 0L) {
        return divRem16(xDw0, xDw1, xDw2, xDw3, y0)
    }
    verify("") { (y0 ushr 32) == 0L }
    val bitLen = bitLen_int_256(xDw0, xDw1, xDw2, xDw3)
    if (bitLen <= 64) {
        return divMod64x32(xDw0, y0)
    }
    if (bitLen <= 128) {
        return divMod128x32(xDw1, xDw0, y0)
    }
    if (bitLen <= 192) {
        return divMod192x32(xDw2, xDw1, xDw0, y0)
    }
    return divMod256x32(xDw3, xDw2, xDw1, xDw0, y0)
}

private fun divRem16(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, y0: Long): Quot256Rem64 {
    demand("", y0 > 1L && (y0 ushr 16) == 0L)
    val bitLen = bitLen_int_256(xDw0, xDw1, xDw2, xDw3)
    if (bitLen <= 64) {  // intentionally x32
        return divMod64x32(xDw0, y0)
    }
    if (bitLen <= 128) {
        return divMod128x16(xDw1, xDw0, y0)
    }
    if (bitLen <= 192) {
        return divMod192x16(xDw2, xDw1, xDw0, y0)
    }
    return divMod256x16(xDw3, xDw2, xDw1, xDw0, y0)
}

// MARK: - x32 kernels

private fun divMod64x32(x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 32) == 0L }
    val q0 = udiv_64_64x64(x0, y0)
    val r = x0 - q0 * y0
    return Quot256Rem64(q0, 0L, 0L, 0L, r)
}

private fun divMod128x32(x1: Long, x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 32) == 0L }
    val q1 = udiv_64_64x64(x1, y0)
    var rem = x1 - q1 * y0
    val d1 = (rem shl 32) or (x0 ushr 32)
    val w1 = udiv_64_64x64(d1, y0); rem = d1 - w1 * y0
    val d0 = (rem shl 32) or (x0 and MASK32L)
    val w0 = udiv_64_64x64(d0, y0); rem = d0 - w0 * y0
    val q0 = (w1 shl 32) or w0
    return Quot256Rem64(q0, q1, 0L, 0L, rem)
}

private fun divMod192x32(x2: Long, x1: Long, x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 32) == 0L }
    val q2 = udiv_64_64x64(x2, y0)
    var rem = x2 - q2 * y0
    val d3 = (rem shl 32) or (x1 ushr 32)
    val w3 = udiv_64_64x64(d3, y0); rem = d3 - w3 * y0
    val d2 = (rem shl 32) or (x1 and MASK32L)
    val w2 = udiv_64_64x64(d2, y0); rem = d2 - w2 * y0
    val d1 = (rem shl 32) or (x0 ushr 32)
    val w1 = udiv_64_64x64(d1, y0); rem = d1 - w1 * y0
    val d0 = (rem shl 32) or (x0 and MASK32L)
    val w0 = udiv_64_64x64(d0, y0); rem = d0 - w0 * y0
    val q1 = (w3 shl 32) or w2
    val q0 = (w1 shl 32) or w0
    return Quot256Rem64(q0, q1, q2, 0L, rem)
}

private fun divMod256x32(x3: Long, x2: Long, x1: Long, x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 32) == 0L }
    val q3 = udiv_64_64x64(x3, y0)
    var rem = x3 - q3 * y0
    val d5 = (rem shl 32) or (x2 ushr 32)
    val w5 = udiv_64_64x64(d5, y0); rem = d5 - w5 * y0
    val d4 = (rem shl 32) or (x2 and MASK32L)
    val w4 = udiv_64_64x64(d4, y0); rem = d4 - w4 * y0
    val d3 = (rem shl 32) or (x1 ushr 32)
    val w3 = udiv_64_64x64(d3, y0); rem = d3 - w3 * y0
    val d2 = (rem shl 32) or (x1 and MASK32L)
    val w2 = udiv_64_64x64(d2, y0); rem = d2 - w2 * y0
    val d1 = (rem shl 32) or (x0 ushr 32)
    val w1 = udiv_64_64x64(d1, y0); rem = d1 - w1 * y0
    val d0 = (rem shl 32) or (x0 and MASK32L)
    val w0 = udiv_64_64x64(d0, y0); rem = d0 - w0 * y0
    val q2 = (w5 shl 32) or w4
    val q1 = (w3 shl 32) or w2
    val q0 = (w1 shl 32) or w0
    return Quot256Rem64(q0, q1, q2, q3, rem)
}

// MARK: - x16 kernels (48-bit chunking)

private fun divMod128x16(x1: Long, x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 16) == 0L }
    val q1 = udiv_64_64x64(x1, y0)
    var rem = x1 - q1 * y0
    val d1 = (rem shl 32) or (x0 ushr 32)
    val w1 = udiv_64_64x64(d1, y0); rem = d1 - w1 * y0
    val d0 = (rem shl 32) or (x0 and MASK32L)
    val w0 = udiv_64_64x64(d0, y0); rem = d0 - w0 * y0
    val q0 = (w1 shl 32) or w0
    return Quot256Rem64(q0, q1, 0L, 0L, rem)
}

private fun divMod192x16(x2: Long, x1: Long, x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 16) == 0L }
    val q2 = udiv_64_64x64(x2, y0)
    var rem = x2 - q2 * y0
    val d2 = (rem shl 48) or (x1 ushr 16)
    val w2 = udiv_64_64x64(d2, y0); rem = d2 - w2 * y0
    val d1 = (rem shl 48) or ((x1 and MASK16L) shl 32) or (x0 ushr 32)
    val w1 = udiv_64_64x64(d1, y0); rem = d1 - w1 * y0
    val d0 = (rem shl 32) or (x0 and MASK32L)
    val w0 = udiv_64_64x64(d0, y0); rem = d0 - w0 * y0
    val q1 = (w2 shl 16) or (w1 ushr 32)
    val q0 = (w1 shl 32) or w0
    return Quot256Rem64(q0, q1, q2, 0L, rem)
}

private fun divMod256x16(x3: Long, x2: Long, x1: Long, x0: Long, y0: Long): Quot256Rem64 {
    verify("") { (y0 ushr 16) == 0L }
    val q3 = udiv_64_64x64(x3, y0)
    var rem = x3 - q3 * y0
    val d3 = (rem shl 48) or (x2 ushr 16)
    val w3 = udiv_64_64x64(d3, y0); rem = d3 - w3 * y0
    val d2 = (rem shl 48) or ((x2 and MASK16L) shl 32) or (x1 ushr 32)
    val w2 = udiv_64_64x64(d2, y0); rem = d2 - w2 * y0
    val d1 = (rem shl 48) or ((x1 and MASK32L) shl 16) or (x0 ushr 48)
    val w1 = udiv_64_64x64(d1, y0); rem = d1 - w1 * y0
    val d0 = (rem shl 48) or (x0 and MASK48L)
    val w0 = udiv_64_64x64(d0, y0); rem = d0 - w0 * y0
    val q2 = (w3 shl 16) or (w2 ushr 32)
    val q1 = (w2 shl 32) or (w1 ushr 16)
    val q0 = (w1 shl 48) or w0
    return Quot256Rem64(q0, q1, q2, q3, rem)
}
