// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.primitive.u256DivRem128
import com.decimal128.kotlin.internal.primitive.mulPow10_256_128
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.add_256_256x256
import com.decimal128.kotlin.internal.primitive.cmp_int_256x256
import com.decimal128.kotlin.internal.primitive.sub_256_256x256
import com.decimal128.kotlin.internal.primitive.u128FromDouble
import com.decimal128.kotlin.internal.primitive.u256ToFloorDouble
import com.decimal128.kotlin.internal.primitive.mul_256_256x256
import com.decimal128.kotlin.internal.primitive.shr1_256_256
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.Quot256Rem128
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256
import kotlin.math.sqrt

// Exact integer floor square root over U256, for the D128 squareRoot. It scales the
// coefficient into a 75-76 digit integer R whose exact floor root is 38 digits, then
// rounds from the exact remainder.

// Not a value class in this repo: 7 slots, over the 6-slot register-return limit
// (workorder KotlinValueClassWorkOrder.md §12.4).
internal class SqrtFloor(val resultQExp: Int, val s: U256, val residue: Int)

internal fun sqrtFloorScaled(coeff: U128, qExp: Int, digitLen: Int): SqrtFloor {
    var scaleUp = 76 - digitLen
    if (((scaleUp - qExp) and 1) != 0) {
        scaleUp -= 1 // keep (scaleUp - qExp) even
    }
    val r = mulPow10_256_128(coeff.dw0, coeff.dw1, scaleUp)

    val s = isqrtFloor(r) // exact: s^2 <= R < (s+1)^2
    val rem = subU(r, sqrU(s)) // exact remainder, 0 <= rem <= 2s

    // rem==0 -> exact; rem<=s -> below half; else above half. A HALF tie is
    // impossible (the half-point root s+1/2 has (s+1/2)^2 = s^2+s+1/4, never an
    // integer remainder).
    val residue: Int
    if (isZeroU(rem)) {
        residue = RESIDUE_EXACT
    } else if (cmpUnsigned256(rem, s) <= 0) {
        residue = RESIDUE_LT_HALF
    } else {
        residue = RESIDUE_GT_HALF
    }

    val resultQExp = (qExp - scaleUp) shr 1 // (qExp - scaleUp) is even => exact
    return SqrtFloor(resultQExp, s, residue)
}

// Exact integer floor square root: returns the unique `s` with
// `s^2 <= R < (s+1)^2`. Integer Newton -- one unconditional step from the seed
// makes the iterate an overestimate (the integer-Newton invariant
// `x >= floor(sqrtR)`), then it descends until it stops decreasing. A
// bidirectional +/-1 pin makes the exact-floor guarantee independent of any
// seed/rounding edge case.
internal fun isqrtFloor(r: U256): U256 {
    val seed = u256FromU128(u128FromDouble(sqrt(u256ToFloorDouble(r))))
    var x = if (cmpUnsigned256(seed, U256.ONE) < 0) U256.ONE else seed
    x = shr1U(addU(x, divU(r, x))) // now x >= floor(sqrt(R))
    while (true) {
        val y = shr1U(addU(x, divU(r, x)))
        if (cmpUnsigned256(y, x) >= 0) {
            break
        }
        x = y
    }
    while (cmpUnsigned256(sqrU(x), r) > 0) {
        x = subU(x, U256.ONE)
    }
    while (cmpUnsigned256(sqrU(addU(x, U256.ONE)), r) <= 0) {
        x = addU(x, U256.ONE)
    }
    return x
}

// ----- U256 spellings -----

private fun u256FromU128(v: U128): U256 {
    return U256(v.dw0, v.dw1, 0, 0)
}

private fun cmpUnsigned256(x: U256, y: U256): Int {
    return cmp_int_256x256(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1, y.dw2, y.dw3)
}

private fun isZeroU(x: U256): Boolean {
    return (x.dw0 or x.dw1 or x.dw2 or x.dw3) == 0L
}

private fun sqrU(x: U256): U256 {
    return mul_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3, x.dw0, x.dw1, x.dw2, x.dw3)
}

private fun addU(x: U256, y: U256): U256 {
    return add_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1, y.dw2, y.dw3)
}

private fun subU(x: U256, y: U256): U256 {
    return sub_256_256x256(x.dw0, x.dw1, x.dw2, x.dw3, y.dw0, y.dw1, y.dw2, y.dw3)
}

private fun shr1U(x: U256): U256 {
    return shr1_256_256(x.dw0, x.dw1, x.dw2, x.dw3)
}

// `R / x` where `x = floor(sqrtR)` is <=38 digits < 2^127 -- it always fits U128, so
// this takes the 256/128 path instead of general 256/256 Knuth. The seed
// widens a U128 (hi==0) and every iterate stays ~= sqrtR, so the invariant holds.
private fun divU(R: U256, x: U256): U256 {
    verify("") { isZero_bool_128(x.dw2, x.dw3) }
    val qr = u256DivRem128(R, U128(x.dw0, x.dw1))
    return U256(qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3)
}
