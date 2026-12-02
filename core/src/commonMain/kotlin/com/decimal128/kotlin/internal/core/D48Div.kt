// SPDX-License-Identifier: MIT

// D48 divide (round-half-even): the numerator is scaled so the quotient lands in
// [10^47, 10^49) -- 48 or 49 digits -- and the full U320 quotient goes to
// d48_finalize_320, which scales the 49-digit case down. So the result always has
// exactly 48 digits, exact quotients included. The division is the 320/160 MG kernel.

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.divRem_320_160_mg
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.residueFromRemainderDivisor_320
import com.decimal128.kotlin.internal.primitive.verify

// D48 divide (ties-to-even). Mirrors d38_divide: the numerator is scaled so
// the quotient lands in [10^47, 10^49) -- 48 or 49 digits -- and the full U320
// quotient goes to d48_finalize_320, which scales the 49-digit case down. So
// the result always has exactly 48 digits, exact quotients included. The
// division is the 320/160 MG kernel.
internal fun d48_divide(x: D48, y: D48): D48 {
    verify("") { !d48_isZero(y) }
    if (d48_isZero(x)) {
        return D48_ZERO
    }
    val zSign = d48_signFlag(x) != d48_signFlag(y)
    val digitLenDelta = d48_digitLen(x) - d48_digitLen(y)
    val numeratorScale = 48 - digitLenDelta
    verify("") { numeratorScale > 0 }
    // At most 48 + digitLen(y) <= 96 digits: fits U320.
    val n = mulPow10_320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, numeratorScale)
    val qr = divRem_320_160_mg(n.dw0, n.dw1, n.dw2, n.dw3, n.dw4, y.coeffDw0, y.coeffDw1, y.coeffDw2)
    val residue = residueFromRemainderDivisor_320(
        qr.remDw0, qr.remDw1, qr.remDw2, 0L, 0L,
        y.coeffDw0, y.coeffDw1, y.coeffDw2, 0L, 0L
    )
    // x/y = quotient * 10^(qExp(x) - qExp(y) - numeratorScale).
    val qExp = d48_qExp(x) - d48_qExp(y) - numeratorScale
    return d48_finalize_320(zSign, qExp, qr.quot(), residue)
}
