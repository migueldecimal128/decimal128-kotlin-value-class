// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The 128- and 256-bit exact-remainder Barrett pow10 unit (D20). Divides a U128 or U256
// by 10^k (k in 1..BARRETT_POW10_MAX), returning the full quotient and the exact 64-bit
// remainder. 10^k = 2^k * 5^k: the 2^k part is a shift, the 5^k part is Barrett
// reduction over the tabulated reciprocals. The residue-classifying entries (D42) wrap
// these for the Core divPow10 dispatch.

// Computes `x / 10^pow10` and returns the exact remainder.
//
// Strategy: `10 = 2 * 5`, so dividing by `10^k` = dividing by `2^k` then by `5^k`.
// The `2^k` part is a shift; the `5^k` part uses Barrett reduction.
fun divPow10_q128r64_128_barrett(xDw0: Long, xDw1: Long, pow10: Int): Quot128Rem64 {
    verify("") { pow10 >= 1 }
    verify("") { pow10 <= BARRETT_POW10_MAX }
    val loBits = xDw0 and ((1L shl pow10) - 1L)
    val xShifted = shr_128_128(xDw0, xDw1, pow10)
    val qr = barrett_128_pow5_q128r64(xShifted.dw0, xShifted.dw1, pow10)
    // Output is the inner result with the remainder rescaled: quotient limbs
    // pass through unchanged, so mutate remDw0 in place (read before write) and
    // return the same aggregate instead of allocating a second one.
    qr.remDw0 = (qr.remDw0 shl pow10) + loBits
    return qr
}

// Computes x / 5^pow5 using Barrett reduction. Specialized by pow5 and
// dividend bit length.
private fun barrett_128_pow5_q128r64(xDw0: Long, xDw1: Long, pow5: Int): Quot128Rem64 {
    verify("") { (pow5 >= 1) && (pow5 <= BARRETT_POW10_MAX) }
    val denom = pow5_64(pow5)
    val mu = BARRETT_POW5_MU[pow5]
    return barrett_128_32_mu_q128r64(xDw0, xDw1, denom, mu)
}

// 32-bit chunk kernel: divides a 128-bit dividend by denom (a tabulated 5^k,
// with its reciprocal mu), three Barrett steps folding the high dword and the
// two 32-bit halves of the low dword, high to low. Shared with the 256-bit
// chunk ladder.
private fun barrett_128_32_mu_q128r64(xDw0: Long, xDw1: Long, denom: Long, mu: Long): Quot128Rem64 {
    val dwA = lo32_64(xDw0)
    val dwB = hi32_64(xDw0)
    val dwG = xDw1

    val q = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(q, dwG, denom, mu)
    val qG = q.quotDw0
    val rG = q.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(q, (rG shl 32) or dwB, denom, mu)
    val qB = q.quotDw0
    val rB = q.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(q, (rB shl 32) or dwA, denom, mu)
    val qA = q.quotDw0
    val rA = q.remDw0

    // Assemble the 128-bit quotient into the same buffer: scratch for the 3
    // steps (quotDw1 held 0, as each step demands) becomes the result.
    q.quotDw0 = (qB shl 32) or qA
    q.quotDw1 = qG
    q.remDw0 = rA
    return q
}

// Residue-classifying entries (D42): divide and classify the discarded
// remainder in one call, returning Quot*Residue directly (the D17 shape). The
// q256res entry backs the Core div_256_pow10_q256res chunk loop; the
// Rem-returning entries above remain for the chunk loop and any exact-remainder
// need.

// `x / 10^pow10` (128-bit dividend): quotient + classified residue.
fun divPow10_q128res_128_barrett(out: Quot256ResidueBuf, xDw0: Long, xDw1: Long, pow10: Int) {
    // Fill-in form (Section 6.4): fills out with the quotient and classified residue
    // (out.quotDw2/3 cleared to 0), so the div_256_pow10_q256res chunk loop reuses
    // one buffer across chunks instead of allocating a Quot128Residue per chunk.
    val qr = divPow10_q128r64_128_barrett(xDw0, xDw1, pow10)
    out.quotDw0 = qr.quotDw0
    out.quotDw1 = qr.quotDw1
    out.quotDw2 = 0
    out.quotDw3 = 0
    out.residue = residueFromRemainderPow10_64(qr.remDw0, pow10)
}

// `x / 10^pow10` (256-bit dividend): 256-bit quotient + classified residue.
fun divPow10_q256res_256_barrett(out: Quot256ResidueBuf, xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, pow10: Int) {
    // Fill-in form (Section 6.4): fills out with the 256-bit quotient and classified
    // residue, so the div_256_pow10_q256res chunk loop reuses one buffer across
    // chunks instead of allocating a Quot256Residue per chunk.
    val qr = divPow10_q256r64_256_barrett(xDw0, xDw1, xDw2, xDw3, pow10)
    out.quotDw0 = qr.quotDw0
    out.quotDw1 = qr.quotDw1
    out.quotDw2 = qr.quotDw2
    out.quotDw3 = qr.quotDw3
    out.residue = residueFromRemainderPow10_64(qr.remDw0, pow10)
}

// Computes `x / 10^pow10` (256-bit dividend) and returns the exact remainder.
//
// Strategy: `10 = 2 * 5`, so dividing by `10^k` = dividing by `2^k` then by `5^k`.
// The `2^k` part is a shift; the `5^k` part uses Barrett reduction.
fun divPow10_q256r64_256_barrett(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, pow10: Int): Quot256Rem64 {
    verify("") { (pow10 >= 1) && (pow10 <= BARRETT_POW10_MAX) }
    val loBits = xDw0 and ((1L shl pow10) - 1)
    val xShifted = shr_256_256(xDw0, xDw1, xDw2, xDw3, pow10)
    val qr = barrett_256_pow5_q256r64(xShifted, pow10)
    // Output is the inner result with the remainder rescaled: quotient limbs
    // pass through unchanged, so mutate remDw0 in place (read before write) and
    // return the same aggregate instead of allocating a second one.
    qr.remDw0 = (qr.remDw0 shl pow10) + loBits
    return qr
}

// Computes x / 5^pow5 using Barrett reduction. Specialized by pow5 and dividend
// bit length.
private fun barrett_256_pow5_q256r64(x: U256, pow5: Int): Quot256Rem64 {
    verify("") { (pow5 >= 1) && (pow5 <= BARRETT_POW10_MAX) }

    val denom = pow5_64(pow5)
    val mu = BARRETT_POW5_MU[pow5]
    val xBitLen = bitLen_int_256(x.dw0, x.dw1, x.dw2, x.dw3)

    if (xBitLen <= 64) {
        return barrett_64_64_mu_q256r64(x.dw0, denom, mu)
    }
    if (pow5 <= 4) {
        // Small powers of 5: 54-bit chunks fit (5^4 = 625 leaves headroom in 64
        // bits for the (rem << 54) | next_chunk dividend).
        if (xBitLen <= 118) {
            return barrett_118_54_mu_q256r64(x, denom, mu)
        }
        if (xBitLen <= 172) {
            return barrett_172_54_mu_q256r64(x, denom, mu)
        }
        if (xBitLen <= 226) {
            return barrett_226_54_mu_q256r64(x, denom, mu)
        }
        return barrett_256_54_mu_q256r64(x, denom, mu)
    }
    // Larger pow5 (>= 5): denom needs more bits, so shrink to 32-bit chunks.
    if (xBitLen <= 128) {
        return barrett_128_32_mu_q256r64(U128(x.dw0, x.dw1), denom, mu)
    }
    if (xBitLen <= 192) {
        return barrett_192_32_mu_q256r64(x, denom, mu)
    }
    return barrett_256_32_mu_q256r64(x, denom, mu)
}

// Kernel: 64-bit dividend.

private fun barrett_64_64_mu_q256r64(dw0: Long, denom: Long, mu: Long): Quot256Rem64 {
    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dw0, denom, mu)
    val q0 = step.quotDw0
    val rA = step.remDw0
    return Quot256Rem64(q0, 0L, 0L, 0L, rA)
}

// 32-bit chunk kernels.

private fun barrett_128_32_mu_q256r64(x: U128, denom: Long, mu: Long): Quot256Rem64 {
    val qr = barrett_128_32_mu_q128r64(x.dw0, x.dw1, denom, mu)
    val r64 = qr.remDw0
    return Quot256Rem64(qr.quotDw0, qr.quotDw1, 0L, 0L, r64)
}

private fun barrett_192_32_mu_q256r64(x: U256, denom: Long, mu: Long): Quot256Rem64 {
    val dwA = lo32_64(x.dw0)
    val dwB = hi32_64(x.dw0)
    val dwC = lo32_64(x.dw1)
    val dwD = hi32_64(x.dw1)
    val dwG = x.dw2

    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dwG, denom, mu)
    val qG = step.quotDw0
    val rG = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rG shl 32) or dwD, denom, mu)
    val qD = step.quotDw0
    val rD = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rD shl 32) or dwC, denom, mu)
    val qC = step.quotDw0
    val rC = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rC shl 32) or dwB, denom, mu)
    val qB = step.quotDw0
    val rB = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rB shl 32) or dwA, denom, mu)
    val qA = step.quotDw0
    val rA = step.remDw0

    val q2 = qG
    val q1 = (qD shl 32) or qC
    val q0 = (qB shl 32) or qA
    return Quot256Rem64(q0, q1, q2, 0L, rA)
}

private fun barrett_256_32_mu_q256r64(x: U256, denom: Long, mu: Long): Quot256Rem64 {
    val dwA = lo32_64(x.dw0)
    val dwB = hi32_64(x.dw0)
    val dwC = lo32_64(x.dw1)
    val dwD = hi32_64(x.dw1)
    val dwE = lo32_64(x.dw2)
    val dwF = hi32_64(x.dw2)
    val dwG = x.dw3

    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dwG, denom, mu)
    val qG = step.quotDw0
    val rG = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rG shl 32) or dwF, denom, mu)
    val qF = step.quotDw0
    val rF = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rF shl 32) or dwE, denom, mu)
    val qE = step.quotDw0
    val rE = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rE shl 32) or dwD, denom, mu)
    val qD = step.quotDw0
    val rD = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rD shl 32) or dwC, denom, mu)
    val qC = step.quotDw0
    val rC = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rC shl 32) or dwB, denom, mu)
    val qB = step.quotDw0
    val rB = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rB shl 32) or dwA, denom, mu)
    val qA = step.quotDw0
    val rA = step.remDw0

    val q3 = qG
    val q2 = (qF shl 32) or qE
    val q1 = (qD shl 32) or qC
    val q0 = (qB shl 32) or qA
    return Quot256Rem64(q0, q1, q2, q3, rA)
}

// 54-bit chunk kernels (small pow5).

private fun barrett_118_54_mu_q256r64(x: U256, denom: Long, mu: Long): Quot256Rem64 {
    val dwA = x.dw0 and MASK54L
    val dwG = (x.dw1 shl 10) or ushr_64_64(x.dw0, 54)

    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dwG, denom, mu)
    val qG = step.quotDw0
    val rG = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rG shl 54) or dwA, denom, mu)
    val qA = step.quotDw0
    val rA = step.remDw0

    val q1 = ushr_64_64(qG, 10)
    val q0 = (qG shl 54) or qA
    return Quot256Rem64(q0, q1, 0L, 0L, rA)
}

private fun barrett_172_54_mu_q256r64(x: U256, denom: Long, mu: Long): Quot256Rem64 {
    val dwA = x.dw0 and MASK54L
    val dwB = ((x.dw1 shl 10) or ushr_64_64(x.dw0, 54)) and MASK54L
    val dwG = (x.dw2 shl 20) or ushr_64_64(x.dw1, 44)

    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dwG, denom, mu)
    val qG = step.quotDw0
    val rG = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rG shl 54) or dwB, denom, mu)
    val qB = step.quotDw0
    val rB = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rB shl 54) or dwA, denom, mu)
    val qA = step.quotDw0
    val rA = step.remDw0

    val q2 = ushr_64_64(qG, 20)
    val q1 = (qG shl 44) or ushr_64_64(qB, 10)
    val q0 = (qB shl 54) or qA
    return Quot256Rem64(q0, q1, q2, 0L, rA)
}

private fun barrett_226_54_mu_q256r64(x: U256, denom: Long, mu: Long): Quot256Rem64 {
    val dwA = x.dw0 and MASK54L
    val dwB = ((x.dw1 shl 10) or ushr_64_64(x.dw0, 54)) and MASK54L
    val dwC = ((x.dw2 shl 20) or ushr_64_64(x.dw1, 44)) and MASK54L
    val dwG = (x.dw3 shl 30) or ushr_64_64(x.dw2, 34)

    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dwG, denom, mu)
    val qG = step.quotDw0
    val rG = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rG shl 54) or dwC, denom, mu)
    val qC = step.quotDw0
    val rC = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rC shl 54) or dwB, denom, mu)
    val qB = step.quotDw0
    val rB = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rB shl 54) or dwA, denom, mu)
    val qA = step.quotDw0
    val rA = step.remDw0

    val q3 = ushr_64_64(qG, 30)
    val q2 = (qG shl 34) or ushr_64_64(qC, 20)
    val q1 = (qC shl 44) or ushr_64_64(qB, 10)
    val q0 = (qB shl 54) or qA
    return Quot256Rem64(q0, q1, q2, q3, rA)
}

private fun barrett_256_54_mu_q256r64(x: U256, denom: Long, mu: Long): Quot256Rem64 {
    val dwA = x.dw0 and MASK54L
    val dwB = ((x.dw1 shl 10) or ushr_64_64(x.dw0, 54)) and MASK54L
    val dwC = ((x.dw2 shl 20) or ushr_64_64(x.dw1, 44)) and MASK54L
    val dwD = ((x.dw3 shl 30) or ushr_64_64(x.dw2, 34)) and MASK54L
    val dwG = ushr_64_64(x.dw3, 24)

    val step = Quot128Rem64()
    divRem_q64r64_64x64x64_mu_barrettStep(step, dwG, denom, mu)
    val qG = step.quotDw0
    val rG = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rG shl 54) or dwD, denom, mu)
    val qD = step.quotDw0
    val rD = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rD shl 54) or dwC, denom, mu)
    val qC = step.quotDw0
    val rC = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rC shl 54) or dwB, denom, mu)
    val qB = step.quotDw0
    val rB = step.remDw0
    divRem_q64r64_64x64x64_mu_barrettStep(step, (rB shl 54) or dwA, denom, mu)
    val qA = step.quotDw0
    val rA = step.remDw0

    val q3 = (qG shl 24) or ushr_64_64(qD, 30)
    val q2 = (qD shl 34) or ushr_64_64(qC, 20)
    val q1 = (qC shl 44) or ushr_64_64(qB, 10)
    val q0 = (qB shl 54) or qA
    return Quot256Rem64(q0, q1, q2, q3, rA)
}
