// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// Single Barrett-reduction step for a 64-bit dividend chunk (D10).

package com.decimal128.kotlin.internal.primitive

// Single Barrett-reduction step for a 64-bit dividend chunk (D10).
//
// Given dividend `dw`, denominator `denom`, and precomputed reciprocal
// `mu = floor(2^64 / denom)`, returns `(q, r)` with `dw = q * denom + r`
// and `0 <= r < denom`.
//
// `qHat = (dw * mu) >> 64` is never above the true quotient and at most 1
// below it, so a single conditional subtract corrects `q` and `r` exactly.
// Requires `dw < 2^64` and a `mu`/`denom` pair satisfying the contract
// above (e.g. a tabulated `5^k` denominator); a wider dividend could need
// more than one correction.
fun divRem_q64r64_64x64x64_mu_barrettStep(dw: Long, denom: Long, mu: Long): Quot128Rem64 {
    // Value-returned (this repo: Quot128Rem64 is a value class). The quotient is
    // 64-bit, so quotDw1 is 0. Swift/C value-return a Quot64Rem64 instead.
    val qHat = umulHi_64_64x64(dw, mu)
    val rHat = dw - qHat * denom
    val underflow = unsignedLT(rHat, denom) // rHat - denom borrows iff rHat < denom
    val rMinusDenom = rHat - denom
    val q = qHat + (if (underflow) 0L else 1L)
    val r = if (underflow) rHat else rMinusDenom
    return Quot128Rem64(q, 0L, r)
}
