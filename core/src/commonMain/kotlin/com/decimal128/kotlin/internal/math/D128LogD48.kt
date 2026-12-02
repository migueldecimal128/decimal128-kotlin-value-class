// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.D48
import com.decimal128.kotlin.internal.core.d128_hi49
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d48_add
import com.decimal128.kotlin.internal.core.d48_cmpMag
import com.decimal128.kotlin.internal.core.d48_digitLen
import com.decimal128.kotlin.internal.core.d48_divide
import com.decimal128.kotlin.internal.core.d48_fma
import com.decimal128.kotlin.internal.core.d48_fromInt32
import com.decimal128.kotlin.internal.core.d48_multiply
import com.decimal128.kotlin.internal.core.d48_sciExp
import com.decimal128.kotlin.internal.core.d48_sqrt
import com.decimal128.kotlin.internal.core.d48_subtract
import com.decimal128.kotlin.internal.primitive.RESIDUE_GT_HALF
import com.decimal128.kotlin.internal.primitive.RESIDUE_HALF
import com.decimal128.kotlin.internal.primitive.divPow10_checked_q320res

// ln / log10 over the 48-digit D48 domain: argument reduction x = k * 10^e,
// square-root reduction until |c' - 1| < 0.02, then the [11/12] Pade kernel
// (D48LogConstants).
//
// In Kotlin: uses only the D48 constants (K-14).

// Decimal128 -> D48, exact: a 34-digit coefficient fits the low two limbs.
internal fun d48_fromD128(x: Decimal128, sign: Boolean): D48 {
    return D48(sign, d128_qExp(x), x.ubdLo64, d128_hi49(x), 0L)
}

// P(z)/Q(z) by Horner's method with fused multiply-adds. Shared by the ln/log10
// and exp/exp10 kernels.
internal fun d48_padeEval(zArg: D48, P: Array<D48>, Q: Array<D48>): D48 {
    var pAcc = P[P.size - 1]
    var i = P.size - 2
    while (i >= 0) {
        pAcc = d48_fma(pAcc, zArg, P[i])
        i -= 1
    }
    var qAcc = Q[Q.size - 1]
    i = Q.size - 2
    while (i >= 0) {
        qAcc = d48_fma(qAcc, zArg, Q[i])
        i -= 1
    }
    return d48_divide(pAcc, qAcc)
}

// The leading decimal digit of x rounded to nearest (ties away), in [1,10];
// callers treat 10 as 1 with the exponent bumped.
private fun extractKMostSigDigitRounded(x: D48): Int {
    val digitLen = d48_digitLen(x)
    if (digitLen == 1) {
        return x.coeffDw0.toInt()
    }
    val qr = divPow10_checked_q320res(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L, digitLen - 1)
    var d = qr.quotDw0.toInt()
    if (qr.residue == RESIDUE_HALF || qr.residue == RESIDUE_GT_HALF) {
        d += 1 // ties away from zero
    }
    return d
}

// The 48-digit ln / log10 of a positive finite-nonzero value, before lowering
// to Decimal128; pow consumes it directly so y * log10(x) keeps full precision.
// `xd` is the sign-stripped operand.
internal fun d48_logMagnitude(xd: D48, isLog10: Boolean): D48 {
    // Argument reduction: x = k·10^e with k the rounded leading digit, so
    // c' = x / (k·10^e) ∈ [~0.75, 1.5).
    var eExp = d48_sciExp(xd)
    var k = extractKMostSigDigitRounded(xd)
    if (k == 10) {
        k = 1
        eExp += 1
    }

    val divisor = D48(false, eExp, k.toLong(), 0L, 0L)
    var cPrime = d48_divide(xd, divisor)

    // Square-root reduction until |c' − 1| < 0.02; ln(c') = 2^N · ln(c'^(1/2^N)).
    var zArg = d48_subtract(cPrime, D48_ONE)
    var sqrtCount = 0
    while (d48_cmpMag(zArg, D48_Z_THRESHOLD) >= 0) {
        cPrime = d48_sqrt(cPrime)
        zArg = d48_subtract(cPrime, D48_ONE)
        sqrtCount += 1
    }

    val pWeights = if (isLog10) padeLog10PWeights else padeLnPWeights
    var r = d48_padeEval(zArg, pWeights, padeLogQWeights)
    r = d48_multiply(r, zArg)                     // log(c'^(1/2^N)) ≈ z·P(z)/Q(z)
    val twoPowN = d48_fromInt32(1 shl sqrtCount)  // 2^N
    val eVal = d48_fromInt32(eExp)

    if (isLog10) {
        // log10(x) = 2^N·r + log10(k) + e
        r = d48_fma(r, twoPowN, D48_LOG10_TABLE[k])
        r = d48_add(r, eVal)
    } else {
        // ln(x) = 2^N·r + ln(k) + e·ln(10)
        r = d48_fma(r, twoPowN, D48_LN_TABLE[k])
        r = d48_fma(eVal, D48_LN10, r)
    }
    return r
}
