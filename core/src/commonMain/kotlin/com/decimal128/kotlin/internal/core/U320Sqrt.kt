// SPDX-License-Identifier: MIT

// Exact integer floor square root with a 48-digit root, separate from U256Sqrt's
// sqrtFloorScaled, which d128_sqrt uses. Scales the coefficient into a 95-96
// digit integer R whose exact floor root is 48 digits, then classifies the exact
// remainder. The root is the Newton isqrt_320 kernel (U320Isqrt). Nothing in the
// library or its tests uses it now (it was the sqrt of the D48 work, now removed).

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.U192
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.cmp_int_320x320
import com.decimal128.kotlin.internal.primitive.isqrt_320
import com.decimal128.kotlin.internal.primitive.mulPow10_320
import com.decimal128.kotlin.internal.primitive.mul_320_192x192
import com.decimal128.kotlin.internal.primitive.sub_320_320x320
import com.decimal128.kotlin.internal.primitive.verify

// Exact integer floor square root with a 48-digit root (Swift U320Sqrt.swift, Java
// U320Sqrt.java, Zig u320_sqrt.zig; separate from the shared U256Sqrt.kt
// sqrtFloorScaled, which d128_sqrt uses). Scales the coefficient
// into a 95-96 digit integer R whose exact floor root is 48 digits, then
// classifies the exact remainder. The root is the Newton isqrt_320 kernel.
// Not a value class in this repo: 8 slots, over the 6-slot register-return limit
// (workorder KotlinValueClassWorkOrder.md §12.4).
internal class SqrtFloor48(val resultQExp: Int, val s: U320, val residue: Int)

// Scales the coefficient into a 95-96 digit integer R whose exact floor root
// has 48 digits, then classifies the exact remainder. The root is the Newton
// isqrt_320 kernel.
internal fun sqrtFloorScaled48(coeff: U192, qExp: Int, digitLen: Int): SqrtFloor48 {
    verify("") { !coeff.isZero() }
    var scaleUp = 96 - digitLen
    if (((scaleUp - qExp) and 1) != 0) {
        scaleUp -= 1   // keep (scaleUp - qExp) even
    }
    val r = mulPow10_320(coeff.dw0, coeff.dw1, coeff.dw2, 0L, 0L, scaleUp)
    val root = isqrt_320(r.dw0, r.dw1, r.dw2, r.dw3, r.dw4)   // exact: s^2 <= R < (s+1)^2
    val s = U320(root)
    val sq = mul_320_192x192(root.dw0, root.dw1, root.dw2, root.dw0, root.dw1, root.dw2)
    val rem = sub_320_320x320(r.dw0, r.dw1, r.dw2, r.dw3, r.dw4, sq.dw0, sq.dw1, sq.dw2, sq.dw3, sq.dw4)   // 0 <= rem <= 2s
    // rem == 0 -> exact; rem <= s -> below half; else above half. A HALF tie is
    // impossible: (s+1/2)^2 = s^2+s+1/4 and rem is an integer.
    val residue = if (rem.isZero()) {
        RESIDUE_EXACT
    } else if (cmp_int_320x320(rem.dw0, rem.dw1, rem.dw2, rem.dw3, rem.dw4, s.dw0, s.dw1, s.dw2, s.dw3, s.dw4) <= 0) {
        RESIDUE_LT_HALF
    } else {
        RESIDUE_GT_HALF
    }
    val resultQExp = (qExp - scaleUp) shr 1   // (qExp - scaleUp) is even => exact
    return SqrtFloor48(resultQExp, s, residue)
}
