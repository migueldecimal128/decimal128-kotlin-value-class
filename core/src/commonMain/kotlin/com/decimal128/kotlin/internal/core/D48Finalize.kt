// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.Quot320Residue
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.cmp_int_320x320
import com.decimal128.kotlin.internal.primitive.digitLen_320
import com.decimal128.kotlin.internal.primitive.divPow10_q320res
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul_1
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul_47
import com.decimal128.kotlin.internal.primitive.divPow10_q320res_320_recipmul_48
import com.decimal128.kotlin.internal.primitive.verify

// Round a (sign, qExp, coefficient, residue) into a 48-digit D48 (round-half-even):
// one entry, d48_finalize_320, over U320.

// 10^47 and 10^48 as limb literals (Swift D-4): the carry check and the carry
// result; every other power of ten is read at its width.
private const val POW10_47_DW0: Long = 0x5986_8000_0000_0000L
private const val POW10_47_DW1: Long = -0x4B5F_A437_575B_217CL   // 0xB4A0_5BC8_A8A4_DE84
private const val POW10_47_DW2: Long = 0x1184_27B3L
private const val POW10_48_DW0: Long = 0x7F41_0000_0000_0000L
private const val POW10_48_DW1: Long = 0x0E43_95D6_9670_B12BL
private const val POW10_48_DW2: Long = 0xAF29_8D05L

private fun roundsHalfEven(residue: Int, c0: Long): Boolean {
    return (residue == RESIDUE_GT_HALF) || ((residue == RESIDUE_HALF) && ((c0 and 1L) != 0L))
}

// Round a < 10^48 coefficient by `residue`; a carry to 10^48 rescales to
// 10^47 at qExp + 1.
private fun d48_scaleDownTail(
    sign: Boolean, qExp: Int, c0: Long, c1: Long, c2: Long, c3: Long, c4: Long, residue: Int
): D48 {
    // Dwords; dw3 = dw4 = 0. The carry check runs only after a round-up (K-6; Go's
    // Phase 5 option A).
    verify("") { cmp_int_320x320(c0, c1, c2, c3, c4, POW10_48_DW0, POW10_48_DW1, POW10_48_DW2, 0L, 0L) < 0 }
    if (!roundsHalfEven(residue, c0)) {
        if ((c0 or c1 or c2) == 0L) {
            return D48_ZERO
        }
        return D48(sign, qExp, c0, c1, c2)
    }
    // coeff + 1 over three limbs (coeff < 10^48 < 2^160: no carry out of dw2).
    val r0 = c0 + 1L
    val r1 = c1 + (if (r0 == 0L) 1L else 0L)
    val r2 = c2 + (if ((r0 or r1) == 0L) 1L else 0L)
    if ((r0 != POW10_48_DW0) || (r1 != POW10_48_DW1) || (r2 != POW10_48_DW2)) {
        return D48(sign, qExp, r0, r1, r2)
    }
    // Round pushed us to == 10^48: scale down by 10 (exact).
    return D48(sign, qExp + 1, POW10_47_DW0, POW10_47_DW1, POW10_47_DW2)
}

// Rounds (sign, qExp, coefficient, residue) into a 48-digit D48
// (ties-to-even): one entry over U320, where D38 has d38_finalize_128 and
// _256.
internal fun d48_finalize_320(sign: Boolean, qExp: Int, coeff: U320, residue: Int): D48 {
    val c0 = coeff.dw0
    val c1 = coeff.dw1
    val c2 = coeff.dw2
    val c3 = coeff.dw3
    val c4 = coeff.dw4
    val digitLen = digitLen_320(c0, c1, c2, c3, c4)
    if (digitLen <= 48) {
        return d48_scaleDownTail(sign, qExp, c0, c1, c2, c3, c4, residue)
    }
    val qDelta = digitLen - 48
    // Fast paths for the common drops (Swift Phase 5): products of two
    // 48-digit values have 95-96 digits; divide quotients 49.
    val qr: Quot320Residue
    if (qDelta == 48) {
        qr = divPow10_q320res_320_recipmul_48(c0, c1, c2, c3, c4)
    } else if (qDelta == 47) {
        qr = divPow10_q320res_320_recipmul_47(c0, c1, c2, c3, c4)
    } else if (qDelta == 1) {
        qr = divPow10_q320res_320_recipmul_1(c0, c1, c2, c3, c4)
    } else {
        qr = divPow10_q320res(c0, c1, c2, c3, c4, qDelta)
    }
    val totalResidue = residueMerge(qr.residue, residue)
    return d48_scaleDownTail(
        sign, qExp + qDelta, qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4, totalResidue
    )
}
