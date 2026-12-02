// SPDX-License-Identifier: MIT

// D48 -- the 48-digit internal extended-precision domain: round-half-even, no flags, no
// rounding modes, finite only, no -0, unbounded exponent; 48 digits, with 96-digit
// (U320) exact intermediates. The coefficient is three dword limbs (lo first, D23;
// < 10^48 < 2^160); qExpAndSignBit packs the signed quantum exponent over the sign
// bit. This file holds the type, its accessors, and multiply/square (which route
// through d48_finalize_320).
//
// In Kotlin: the small Int field is declared first (JVM header-gap packing,
// CrossPlatformArchitecture.md Section 4.8); Swift and C declare it last. An immutable
// class, value-returned (P5).

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.U192
import com.decimal128.kotlin.internal.primitive.U320
import com.decimal128.kotlin.internal.primitive.digitLen_320
import com.decimal128.kotlin.internal.primitive.mul_320_192x192
import kotlin.math.abs

internal class D48 {
    val qExpAndSignBit: Int
    val coeffDw0: Long
    val coeffDw1: Long
    val coeffDw2: Long

    // Explicit sign + qExp + coefficient dword limbs (lo first).
    constructor(signFlag: Boolean, qExp: Int, coeffDw0: Long, coeffDw1: Long, coeffDw2: Long) {
        this.qExpAndSignBit = (qExp shl 1) or (if (signFlag) 1 else 0)
        this.coeffDw0 = coeffDw0
        this.coeffDw1 = coeffDw1
        this.coeffDw2 = coeffDw2
    }

    // Raw-limb literal constructor: the pre-packed (qExp shl 1 | sign) field
    // first, then the coefficient dwords (the generated constants' form).
    constructor(qExpAndSignBit: Int, coeffDw0: Long, coeffDw1: Long, coeffDw2: Long) {
        this.qExpAndSignBit = qExpAndSignBit
        this.coeffDw0 = coeffDw0
        this.coeffDw1 = coeffDw1
        this.coeffDw2 = coeffDw2
    }
}

internal const val D48_DIGITS: Int = 48

internal val D48_ZERO: D48 = D48(0, 0L, 0L, 0L)

// From an explicit sign, qExp, and a coefficient below 10^48 (the value is
// < 2^160, held as a U192).
internal fun d48_fromSignQExp_160(sign: Boolean, qExp: Int, coeff: U192): D48 {
    return D48(sign, qExp, coeff.dw0, coeff.dw1, coeff.dw2)
}

// From an explicit sign, qExp, and raw coefficient dwords (lo first).
internal fun d48_fromSignQExp_64x64x64(sign: Boolean, qExp: Int, dw0: Long, dw1: Long, dw2: Long): D48 {
    return D48(sign, qExp, dw0, dw1, dw2)
}

// From a packed qExpAndSignBit field and a coefficient below 10^48.
internal fun d48_fromQExpAndSignBit_160(qExpAndSignBit: Int, coeff: U192): D48 {
    return D48(qExpAndSignBit, coeff.dw0, coeff.dw1, coeff.dw2)
}

internal fun d48_qExp(x: D48): Int {
    return x.qExpAndSignBit shr 1
}

internal fun d48_signBit(x: D48): Int {
    return x.qExpAndSignBit and 1
}

internal fun d48_signFlag(x: D48): Boolean {
    return d48_signBit(x) != 0
}

internal fun d48_isZero(x: D48): Boolean {
    return (x.coeffDw0 or x.coeffDw1 or x.coeffDw2) == 0L
}

internal fun d48_negated(x: D48): D48 {
    return D48(x.qExpAndSignBit xor 1, x.coeffDw0, x.coeffDw1, x.coeffDw2)
}

// The coefficient as a U192 / U320 value.
internal fun d48_u160(x: D48): U192 {
    return U192(x.coeffDw0, x.coeffDw1, x.coeffDw2)
}

internal fun d48_u320(x: D48): U320 {
    return U320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L)
}

internal fun d48_digitLen(x: D48): Int {
    return digitLen_320(x.coeffDw0, x.coeffDw1, x.coeffDw2, 0L, 0L)
}

internal fun d48_sciExp(x: D48): Int {
    return d48_qExp(x) + d48_digitLen(x) - 1
}

internal fun d48_multiply(x: D48, y: D48): D48 {
    val zSign = d48_signFlag(x) != d48_signFlag(y)
    val zExp = d48_qExp(x) + d48_qExp(y)
    val p = mul_320_192x192(x.coeffDw0, x.coeffDw1, x.coeffDw2, y.coeffDw0, y.coeffDw1, y.coeffDw2)
    return d48_finalize_320(zSign, zExp, p, RESIDUE_EXACT)
}

internal fun d48_square(x: D48): D48 {
    val zExp = d48_qExp(x) + d48_qExp(x)
    val p = mul_320_192x192(x.coeffDw0, x.coeffDw1, x.coeffDw2, x.coeffDw0, x.coeffDw1, x.coeffDw2)
    return d48_finalize_320(false, zExp, p, RESIDUE_EXACT)
}

// n as a D48 (exact, qExp 0); |n| is taken as unsigned, so the minimum is
// safe.
internal fun d48_fromInt32(n: Int): D48 {
    val mag = abs(n.toLong())
    return D48(n < 0, 0, mag, 0L, 0L)
}
