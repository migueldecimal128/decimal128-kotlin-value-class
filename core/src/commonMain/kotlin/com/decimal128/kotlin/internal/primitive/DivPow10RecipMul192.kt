// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// 192-bit-dividend (3x3) recipmul divPow10 kernel (DivPow10RecipMul192WorkOrder.md),
// pow10 1..77: divPow10_q128res_256_recipmul (D47) one tier down. When the stripped
// dividend A = x >> (pow10-1) fits 3 limbs (A < 2^191), the reciprocal M also fits 3
// limbs (m3 == 0, by the N=191 gate), so the recip multiply is a 192x192->384 comba --
// 9 64x64 macs instead of the 4x4's 16. Everything else (strip, shift, residue
// classification) is the 256 kernel's tail. Backs the Core div_256_pow10_q128res
// dispatch when bitLen(x) <= 190 + pow10; the tables are in DivPow10RecipMul192Tables.
//
// In Kotlin: M is the flat table RMP10_192_M[k*3 + 0..2]. The comba is scalar-Long, so
// only the Quot128Residue result is allocated (PrimitiveLayer.md Section 6.4, D46).

// Word w (0..3) of the 256-bit value (d3:d2:d1:d0); 0 beyond range.
private fun wordAt192(d0: Long, d1: Long, d2: Long, d3: Long, w: Int): Long {
    if (w == 0) {
        return d0
    } else if (w == 1) {
        return d1
    } else if (w == 2) {
        return d2
    } else if (w == 3) {
        return d3
    } else {
        return 0L
    }
}

// The i-th 64-bit limb (i in 0..3) of ((d3:d2:d1:d0) ushr n), n in 0..255 -- the
// scalar replacement for shr_256_256 with no U256 allocation.
private fun shrLimb192(d0: Long, d1: Long, d2: Long, d3: Long, n: Int, i: Int): Long {
    val b = n + (i shl 6)
    if (b >= 256) {
        return 0L
    }
    val s = b and 63
    val loW = wordAt192(d0, d1, d2, d3, b ushr 6)
    if (s == 0) {
        return loW
    }
    val hiW = wordAt192(d0, d1, d2, d3, (b ushr 6) + 1)
    return (loW ushr s) or (hiW shl (64 - s))
}

// Dword accessors over the flat RMP10_192_M table: the three dwords of M live at
// [k*3 + 0/1/2] in ascending significance (m3 is implicitly 0 by the N=191 gate).
private fun rmp10_192_dw0(k: Int): Long {
    return RMP10_192_M[k * 3]
}

private fun rmp10_192_dw1(k: Int): Long {
    return RMP10_192_M[k * 3 + 1]
}

private fun rmp10_192_dw2(k: Int): Long {
    return RMP10_192_M[k * 3 + 2]
}

// True iff any of the low `n` bits (0 <= n < 256) of x are set.
private fun lowBitsNonZero_192(d0: Long, d1: Long, d2: Long, d3: Long, n: Int): Boolean {
    if (n <= 0) {
        return false
    }
    if (n < 64) {
        return (d0 and ((1L shl n) - 1L)) != 0L
    }
    if (n == 64) {
        return d0 != 0L
    }
    if (n < 128) {
        return d0 != 0L || (d1 and ((1L shl (n - 64)) - 1L)) != 0L
    }
    if (n == 128) {
        return (d0 or d1) != 0L
    }
    if (n < 192) {
        return (d0 or d1) != 0L || (d2 and ((1L shl (n - 128)) - 1L)) != 0L
    }
    if (n == 192) {
        return (d0 or d1 or d2) != 0L
    }
    return (d0 or d1 or d2) != 0L || (d3 and ((1L shl (n - 192)) - 1L)) != 0L
}

// 3x3 recipmul kernel for x / 10^pow10 when the stripped dividend A = x >>
// (pow10 - 1) fits 3 limbs (A < 2^191), pow10 1..77. A narrowed sibling of the
// 4x4 divPow10_q128res_256_recipmul: the reciprocal M also fits 3 limbs, so
// the reciprocal multiply is a 192*192->384 comba, 9 64*64 macs against the
// 4x4's 16 (PrimitiveLayer.md D52). Same 128-bit quotient and classified
// residue. Backs Core's div_256_pow10_q128res dispatch when bitLen(x) <= 190 +
// pow10.
fun divPow10_q128res_192_recipmul(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, pow10: Int): Quot128Residue {
    if (pow10 > 0 && pow10 <= 77) {
        val k = pow10
        val m0 = rmp10_192_dw0(k)
        val m1 = rmp10_192_dw1(k)
        val m2 = rmp10_192_dw2(k)
        val s192 = RMP10_192_S192[k] // = S192 - 192, in 1..173
        val sh = k - 1 // 0..76

        // Strip k-1 low bits (the 2^(k-1) factor of 10^k); track as sticky.
        val a0 = shrLimb192(xDw0, xDw1, xDw2, xDw3, sh, 0)
        val a1 = shrLimb192(xDw0, xDw1, xDw2, xDw3, sh, 1)
        val a2 = shrLimb192(xDw0, xDw1, xDw2, xDw3, sh, 2)
        val stickyAlfa = lowBitsNonZero_192(xDw0, xDw1, xDw2, xDw3, sh)

        // P = A * M  (384-bit comba), A = (a0,a1,a2), M = (m0,m1,m2). The 192-bit
        // running sum is acc0:acc1:acc2 (low->high); each mac adds one 64x64->128
        // product, rippling carry into acc2; each emit takes the finished low
        // limb and shifts the accumulator down 64 bits. 9 macs.
        var acc0 = 0L
        var acc1 = 0L
        var acc2 = 0L
        var lo: Long
        var hi: Long
        var n0: Long
        var n1: Long
        var n1b: Long
        // column 0
        lo = a0 * m0; hi = umulHi_64_64x64(a0, m0)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r0 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 1
        lo = a1 * m0; hi = umulHi_64_64x64(a1, m0)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a0 * m1; hi = umulHi_64_64x64(a0, m1)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r1 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 2
        lo = a2 * m0; hi = umulHi_64_64x64(a2, m0)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a1 * m1; hi = umulHi_64_64x64(a1, m1)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a0 * m2; hi = umulHi_64_64x64(a0, m2)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r2 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 3
        lo = a2 * m1; hi = umulHi_64_64x64(a2, m1)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a1 * m2; hi = umulHi_64_64x64(a1, m2)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r3 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 4
        lo = a2 * m2; hi = umulHi_64_64x64(a2, m2)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r4 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 5
        val r5 = acc0
        // pLo = (r0,r1,r2,0), pHi = (r3,r4,r5,0).

        // quotPlusRound = P >> S192 = pHi >> s192  (= 2q + roundBit).
        val qpr0 = shrLimb192(r3, r4, r5, 0L, s192, 0)
        val qpr1 = shrLimb192(r3, r4, r5, 0L, s192, 1)
        val qpr2 = shrLimb192(r3, r4, r5, 0L, s192, 2) // its bit 0 is qpr bit 128
        val roundBit = (qpr0 and 1L) != 0L
        val q0 = (qpr0 ushr 1) or (qpr1 shl 63)
        val q1 = (qpr1 ushr 1) or (qpr2 shl 63)

        // stickyBeta = (P mod 2^S192) >= M: low s192 bits of pHi nonzero
        // (fraction >= 2^192 > M), else compare the low 192 bits (pLo) vs M.
        val highFrac = lowBitsNonZero_192(r3, r4, r5, 0L, s192)
        val pLoGeM = cmp_int_256x256(r0, r1, r2, 0L, m0, m1, m2, 0L) >= 0
        val sticky = stickyAlfa || highFrac || pLoGeM

        val residue = if (roundBit && sticky) {
            RESIDUE_GT_HALF
        } else if (roundBit) {
            RESIDUE_HALF
        } else if (sticky) {
            RESIDUE_LT_HALF
        } else {
            RESIDUE_EXACT
        }

        return Quot128Residue(q0, q1, residue)
    }
    impossible("divPow10_q128res_192_recipmul: pow10 out of range")
}
