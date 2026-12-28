// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The magic divide-by-10 (D19): a fixed-reciprocal high-word multiply (the barrettStep
// pattern with a hardcoded constant), returning the quotient and the residue of the
// single discarded digit.

private val MAGIC_LO: Long = 0xCCCC_CCCC_CCCC_CCCDuL.toLong()
private val MAGIC_HI: Long = 0xCCCC_CCCC_CCCC_CCCCuL.toLong()
private const val MAGIC_SHIFT: Int = 3

// Divides by 10 via a fixed-reciprocal multiply (the barrettStep pattern with a
// hardcoded constant), returning quotient and the residue of the single discarded
// digit.
fun div1e1_q128res_128_magic(xDw0: Long, xDw1: Long): Quot128Residue {
    val prod = mul_256_128x128(xDw0, xDw1, MAGIC_LO, MAGIC_HI) // high 128 = dw2,dw3
    val quot = shr_128_128(prod.dw2, prod.dw3, MAGIC_SHIFT)
    val prod10 = mul_128_128x128(quot.dw0, quot.dw1, 10L, 0L)
    val rem = sub_128_128x128(xDw0, xDw1, prod10.dw0, prod10.dw1).dw0
    val residue = residueFromDecimalDigit(rem.toInt())
    return Quot128Residue(quot.dw0, quot.dw1, residue)
}
