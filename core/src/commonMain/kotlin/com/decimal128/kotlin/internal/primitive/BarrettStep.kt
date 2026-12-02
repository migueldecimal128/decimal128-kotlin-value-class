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
fun divRem_q64r64_64x64x64_mu_barrettStep(out: Quot128Rem64, dw: Long, denom: Long, mu: Long) {
    // Fill-in form (Section 6.4, JVM family): writes the 64-bit (q, r) into the
    // caller's Quot128Rem64 buffer so callers can reuse one buffer across many
    // steps. The quotient is 64-bit, so quotDw1 is left untouched and demanded to be
    // 0 on entry (the runtime guard that replaces the retired Quot64Rem64's shape).
    // Swift/C value-return a Quot64Rem64 instead.
    verify("") { out.quotDw1 == 0L }
    val qHat = umulHi_64_64x64(dw, mu)
    val rHat = dw - qHat * denom
    val underflow = unsignedLT(rHat, denom) // rHat - denom borrows iff rHat < denom
    val rMinusDenom = rHat - denom
    val q = qHat + (if (underflow) 0L else 1L)
    val r = if (underflow) rHat else rMinusDenom
    out.quotDw0 = q
    out.remDw0 = r
}
