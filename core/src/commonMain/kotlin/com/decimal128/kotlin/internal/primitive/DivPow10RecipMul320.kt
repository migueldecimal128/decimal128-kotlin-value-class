// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// 320-bit-dividend recipmul divPow10 kernel: the 256-bit kernel
// (D47) one tier up. Strip k-1 low bits (the 2^(k-1) factor of 10^k), multiply by the
// 5^k reciprocal M = ceil(2^S / 5^k) (<= 320 bits, five dwords) with the 5x5 comba,
// take P >> S = 2q + roundBit, and classify the residue from the product bits.
// Contract: 1 <= k <= 96, x < 10^96. The tables are in
// DivPow10RecipMul320Tables (generated). Nothing in the library uses it now (it was
// written for the D48 work, now removed); TestU320 still tests it.
//
// In Kotlin: the strip, the q shift, both low-bit tests and the round bit are
// straight-line limb moves, and the 5x5 comba is written out (scalar accumulator, as in
// DivPow10RecipMul256), so a call allocates only its Quot320Residue (K-6). The fixed-k
// entries call generated bodies with k, S and M folded in (DivPow10RecipMul320FixedK.kt):
// HotSpot does not inline this kernel, so a literal k passed to it is not folded.

// The 320-bit-dividend recipmul divPow10 kernel: x / 10^k
// with the residue of the discarded digits. Contract: 1 <= k <= 96, x < 10^96.
fun divPow10_q320res_320_recipmul(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, k: Int): Quot320Residue {
    return recipmul320(x0, x1, x2, x3, x4, k)
}

// Fixed-k entry points for the common drops of the removed D48 finalize: a 95-96-digit
// product loses 47 or 48 digits, a 49-digit quotient 1. With k a constant, the
// table reads, the shift amounts and the limb selection fold at compile time.
fun divPow10_q320res_320_recipmul_48(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long): Quot320Residue {
    return recipmul320_k48(x0, x1, x2, x3, x4)
}

fun divPow10_q320res_320_recipmul_47(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long): Quot320Residue {
    return recipmul320_k47(x0, x1, x2, x3, x4)
}

fun divPow10_q320res_320_recipmul_1(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long): Quot320Residue {
    return recipmul320_k1(x0, x1, x2, x3, x4)
}

private fun recipmul320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, k: Int): Quot320Residue {
    verify("") { (k >= 1) && (k <= 96) }
    verify("x >= 10^96") { cmp_int_320_pow10(x0, x1, x2, x3, x4, 96) < 0 }
    val kk = k and RMP10_320_BCE
    val b = kk * 5
    val m0 = RMP10_320_M[b]
    val m1 = RMP10_320_M[b + 1]
    val m2 = RMP10_320_M[b + 2]
    val m3 = RMP10_320_M[b + 3]
    val m4 = RMP10_320_M[b + 4]
    val s = RMP10_320_S[kk].toInt()
    verify("") { (s >= 322) && (s <= 447) }   // gen_recipmul320: S - 320 in 2..127

    // Strip k-1 low bits (the 2^(k-1) factor of 10^k); track them as sticky.
    // k-1 is 0..95, so the shift moves whole limbs by 0 or 1.
    val na = k - 1
    val sa = na and 63
    val ta = 63 - sa
    val maskA = (1L shl sa) - 1L
    val a0: Long
    val a1: Long
    val a2: Long
    val a3: Long
    val a4: Long
    val stickyAlfa: Boolean
    if (na < 64) {
        a0 = (x0 ushr sa) or ((x1 shl 1) shl ta)
        a1 = (x1 ushr sa) or ((x2 shl 1) shl ta)
        a2 = (x2 ushr sa) or ((x3 shl 1) shl ta)
        a3 = (x3 ushr sa) or ((x4 shl 1) shl ta)
        a4 = x4 ushr sa
        stickyAlfa = (x0 and maskA) != 0L
    } else {
        a0 = (x1 ushr sa) or ((x2 shl 1) shl ta)
        a1 = (x2 ushr sa) or ((x3 shl 1) shl ta)
        a2 = (x3 ushr sa) or ((x4 shl 1) shl ta)
        a3 = x4 ushr sa
        a4 = 0L
        stickyAlfa = (x0 or (x1 and maskA)) != 0L
    }

    // P = A * M (640-bit) with the 5x5 comba; pLo = (r0..r4), pHi = (r5..r9).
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
    lo = a0 * m1; hi = umulHi_64_64x64(a0, m1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * m0; hi = umulHi_64_64x64(a1, m0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r1 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 2
    lo = a0 * m2; hi = umulHi_64_64x64(a0, m2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * m1; hi = umulHi_64_64x64(a1, m1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * m0; hi = umulHi_64_64x64(a2, m0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r2 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 3
    lo = a0 * m3; hi = umulHi_64_64x64(a0, m3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * m2; hi = umulHi_64_64x64(a1, m2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * m1; hi = umulHi_64_64x64(a2, m1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * m0; hi = umulHi_64_64x64(a3, m0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r3 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 4
    lo = a0 * m4; hi = umulHi_64_64x64(a0, m4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a1 * m3; hi = umulHi_64_64x64(a1, m3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * m2; hi = umulHi_64_64x64(a2, m2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * m1; hi = umulHi_64_64x64(a3, m1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * m0; hi = umulHi_64_64x64(a4, m0)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r4 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 5
    lo = a1 * m4; hi = umulHi_64_64x64(a1, m4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a2 * m3; hi = umulHi_64_64x64(a2, m3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * m2; hi = umulHi_64_64x64(a3, m2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * m1; hi = umulHi_64_64x64(a4, m1)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r5 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 6
    lo = a2 * m4; hi = umulHi_64_64x64(a2, m4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a3 * m3; hi = umulHi_64_64x64(a3, m3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * m2; hi = umulHi_64_64x64(a4, m2)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r6 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 7
    lo = a3 * m4; hi = umulHi_64_64x64(a3, m4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    lo = a4 * m3; hi = umulHi_64_64x64(a4, m3)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r7 = acc0; acc0 = acc1; acc1 = acc2; acc2 = 0L
    // column 8
    lo = a4 * m4; hi = umulHi_64_64x64(a4, m4)
    n0 = acc0 + lo; n1 = acc1 + hi; n1b = n1 + carryBitOf(n0, acc0)
    acc2 += carryBitOf(n1, acc1) + carryBitOf(n1b, n1); acc0 = n0; acc1 = n1b
    val r8 = acc0
    val r9 = acc1

    // P >> S = pHi >> (S - 320) = 2q + roundBit: q is pHi shifted one bit
    // further (sh + 1 is 3..128, a whole-limb move of 0, 1 or 2).
    val sh = s - 320
    val nq = sh + 1
    var h0 = r5
    var h1 = r6
    var h2 = r7
    var h3 = r8
    var h4 = r9
    if (nq >= 128) {
        h0 = r7
        h1 = r8
        h2 = r9
        h3 = 0L
        h4 = 0L
    } else if (nq >= 64) {
        h0 = r6
        h1 = r7
        h2 = r8
        h3 = r9
        h4 = 0L
    }
    val sq = nq and 63
    val tq = 63 - sq
    val q0 = (h0 ushr sq) or ((h1 shl 1) shl tq)
    val q1 = (h1 ushr sq) or ((h2 shl 1) shl tq)
    val q2 = (h2 ushr sq) or ((h3 shl 1) shl tq)
    val q3 = (h3 ushr sq) or ((h4 shl 1) shl tq)
    val q4 = h4 ushr sq

    // The round bit (bit sh of pHi) and the fraction bits below it (pHi mod
    // 2^sh), from limb 0 or 1 of pHi.
    val maskB = (1L shl (sh and 63)) - 1L
    val roundLimb: Long
    val lowFraction: Boolean
    if (sh < 64) {
        roundLimb = r5
        lowFraction = (r5 and maskB) != 0L
    } else {
        roundLimb = r6
        lowFraction = (r5 or (r6 and maskB)) != 0L
    }
    val roundBit = ((roundLimb ushr (sh and 63)) and 1L) != 0L

    // stickyBeta = (P mod 2^S) >= M, without a 640-bit compare: high fraction
    // bits (pHi mod 2^(S-320)) nonzero -> >= 2^320 > M; else compare pLo with M.
    val stickyBeta = lowFraction || cmp_int_320x320(r0, r1, r2, r3, r4, m0, m1, m2, m3, m4) >= 0
    val sticky = stickyAlfa || stickyBeta

    val residue: Int
    if (roundBit && sticky) {
        residue = RESIDUE_GT_HALF
    } else if (roundBit) {
        residue = RESIDUE_HALF
    } else if (sticky) {
        residue = RESIDUE_LT_HALF
    } else {
        residue = RESIDUE_EXACT
    }
    return Quot320Residue(q0, q1, q2, q3, q4, residue)
}

// x / 10^k with the residue of the discarded digits, 0 <= k <= 96, x < 10^96.
fun divPow10_q320res(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, k: Int): Quot320Residue {
    if (k == 0) {
        return Quot320Residue(x0, x1, x2, x3, x4, RESIDUE_EXACT)
    }
    return divPow10_q320res_320_recipmul(x0, x1, x2, x3, x4, k)
}

// As divPow10_q320res, but any k >= 0: beyond 96 the quotient is 0 and x
// (< 10^96 <= 10^(k-1)) is under half a unit unless it is zero.
fun divPow10_checked_q320res(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, k: Int): Quot320Residue {
    // Calls the kernel directly (one call layer fewer on the FMA alignment path) and
    // sends k = 1, the alignment's common gap of one digit, to the fixed-k body
    // (K-6).
    verify("") { k >= 0 }
    if (k == 0) {
        return Quot320Residue(x0, x1, x2, x3, x4, RESIDUE_EXACT)
    }
    if (k == 1) {
        return recipmul320_k1(x0, x1, x2, x3, x4)
    }
    if (k <= 96) {
        return recipmul320(x0, x1, x2, x3, x4, k)
    }
    val zero = (x0 or x1 or x2 or x3 or x4) == 0L
    return Quot320Residue(0L, 0L, 0L, 0L, 0L, if (zero) RESIDUE_EXACT else RESIDUE_LT_HALF)
}
