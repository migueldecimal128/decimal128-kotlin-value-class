// SPDX-License-Identifier: MIT

// D48 square root (round-half-even) via the exact scaled integer floor root.

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.verify

// D48 square root (ties-to-even) via the exact scaled integer floor root.
internal fun d48_sqrt(x: D48): D48 {
    if (d48_isZero(x)) {
        // sqrt(+-0) = +0 with halved exponent; the internal domain has no -0.
        return D48(false, d48_qExp(x) shr 1, 0L, 0L, 0L)
    }
    verify("") { !d48_signFlag(x) }
    val f = sqrtFloorScaled48(d48_u160(x), d48_qExp(x), d48_digitLen(x))
    return d48_finalize_320(false, f.resultQExp, f.s, f.residue)
}
