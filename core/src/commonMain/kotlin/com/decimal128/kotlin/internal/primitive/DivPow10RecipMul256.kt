// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// 256-bit-dividend recipmul divPow10 kernel (PrimitiveLayer.md D47), pow10 1..77,
// returning the 128-bit quotient and a classified residue: divPow10_q128res_128_recipmul
// (D45) one tier up. Strip k-1 low bits (the 2^(k-1) factor of 10^k), multiply the U256
// dividend by the 5^k reciprocal M (<= 256 bits) into a 512-bit product, shift right by
// S = s256 + 256, classify the residue. M = ceil(2^S / 5^k); stripping one bit short of
// 2^k keeps the half-ulp bit as the product LSB. Backs the Core div_256_pow10_q128res
// dispatch for coefficients wider than 128 bits; the tables are in
// DivPow10RecipMul256Tables.
//
// In Kotlin: the JVM and Native targets have no 128-bit type, so M is the single
// interleaved LongArray form (four dwords per k ascending at RMP10_256_M[(k<<2)+0..3],
// D50), and the 512-bit product is synthesized from longs via a comba. The comba
// accumulator and the strip/shift are carried as scalar Longs, so a call allocates only
// its Quot128Residue result (PrimitiveLayer.md Section 6.4, D46).

// Word w (0..3) of the 256-bit value (d3:d2:d1:d0); 0 beyond range.
private fun wordAt(d0: Long, d1: Long, d2: Long, d3: Long, w: Int): Long {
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
private fun shrLimb256(d0: Long, d1: Long, d2: Long, d3: Long, n: Int, i: Int): Long {
    val b = n + (i shl 6)
    if (b >= 256) {
        return 0L
    }
    val s = b and 63
    val loW = wordAt(d0, d1, d2, d3, b ushr 6)
    if (s == 0) {
        return loW
    }
    val hiW = wordAt(d0, d1, d2, d3, (b ushr 6) + 1)
    return (loW ushr s) or (hiW shl (64 - s))
}

// Dword accessors over the single interleaved RMP10_256_M table (D50); dw0..dw3
// are the four 64-bit dwords of M in ascending significance. Mirrors
// pow10_256_dw*.
private fun rmp10_256_dw0(k: Int): Long {
    return RMP10_256_M[k shl 2]
}

private fun rmp10_256_dw1(k: Int): Long {
    return RMP10_256_M[(k shl 2) or 1]
}

private fun rmp10_256_dw2(k: Int): Long {
    return RMP10_256_M[(k shl 2) or 2]
}

private fun rmp10_256_dw3(k: Int): Long {
    return RMP10_256_M[(k shl 2) or 3]
}

// True iff any of the low `n` bits (0 <= n < 256) of x are set.
private fun lowBitsNonZero_256(d0: Long, d1: Long, d2: Long, d3: Long, n: Int): Boolean {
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

// Single reciprocal-multiply kernel for x / 10^pow10 (256-bit dividend,
// coefficient above 128 bits), pow10 1..77, returning the 128-bit quotient and
// the classified residue. One 256*256->512 multiply plus a shift, uniform
// across the whole range (PrimitiveLayer.md D47). Backs Core's
// div_256_pow10_q128res dispatch when the high half is nonzero.
fun divPow10_q128res_256_recipmul(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, pow10: Int): Quot128Residue {
    if (pow10 > 0 && pow10 <= 77) {
        val k = pow10
        val m0 = rmp10_256_dw0(k)
        val m1 = rmp10_256_dw1(k)
        val m2 = rmp10_256_dw2(k)
        val m3 = rmp10_256_dw3(k)
        val s256 = RMP10_256_S256[k] // = S - 256, in 0..127
        val sh = k - 1 // 0..76

        // Strip k-1 low bits (the 2^(k-1) factor of 10^k); track as sticky.
        // k-1 <= 76 spans the limb boundary, so this is a full 256-bit shift.
        val a0 = shrLimb256(xDw0, xDw1, xDw2, xDw3, sh, 0)
        val a1 = shrLimb256(xDw0, xDw1, xDw2, xDw3, sh, 1)
        val a2 = shrLimb256(xDw0, xDw1, xDw2, xDw3, sh, 2)
        val a3 = shrLimb256(xDw0, xDw1, xDw2, xDw3, sh, 3)
        val stickyAlfa = lowBitsNonZero_256(xDw0, xDw1, xDw2, xDw3, sh)

        // P = A * M  (512-bit comba), A = (a0..a3), M = (m0..m3). The 192-bit
        // running sum is the three scalar longs acc0:acc1:acc2 (low->high); each
        // mac adds one 64x64->128 product, rippling carry into acc2; each emit
        // takes the finished low limb and shifts the accumulator down 64 bits.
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
        lo = a3 * m0; hi = umulHi_64_64x64(a3, m0)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a2 * m1; hi = umulHi_64_64x64(a2, m1)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a1 * m2; hi = umulHi_64_64x64(a1, m2)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a0 * m3; hi = umulHi_64_64x64(a0, m3)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r3 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 4
        lo = a3 * m1; hi = umulHi_64_64x64(a3, m1)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a2 * m2; hi = umulHi_64_64x64(a2, m2)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a1 * m3; hi = umulHi_64_64x64(a1, m3)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r4 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 5
        lo = a3 * m2; hi = umulHi_64_64x64(a3, m2)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        lo = a2 * m3; hi = umulHi_64_64x64(a2, m3)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r5 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 6
        lo = a3 * m3; hi = umulHi_64_64x64(a3, m3)
        n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
        acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
        val r6 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
        // column 7
        val r7 = acc0
        // pLo = (r0,r1,r2,r3), pHi = (r4,r5,r6,r7).

        // quotPlusRound = P >> S = pHi >> s256  (= 2q + roundBit, < 2^129).
        val qpr0 = shrLimb256(r4, r5, r6, r7, s256, 0)
        val qpr1 = shrLimb256(r4, r5, r6, r7, s256, 1)
        val qpr2 = shrLimb256(r4, r5, r6, r7, s256, 2) // its bit 0 is qpr bit 128
        val roundBit = (qpr0 and 1L) != 0L
        val q0 = (qpr0 ushr 1) or (qpr1 shl 63)
        val q1 = (qpr1 ushr 1) or (qpr2 shl 63)

        // stickyBeta = (P mod 2^S) >= M, without a 512-bit compare:
        //   low s256 bits of pHi nonzero  ->  fraction >= 2^256 > M
        //   else compare the low 256 bits (pLo) against M (= m3:m2:m1:m0).
        val highFrac = lowBitsNonZero_256(r4, r5, r6, r7, s256)
        val pLoGeM = cmp_int_256x256(r0, r1, r2, r3, m0, m1, m2, m3) >= 0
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
    impossible("divPow10_q128res_256_recipmul: pow10 out of range")
}
