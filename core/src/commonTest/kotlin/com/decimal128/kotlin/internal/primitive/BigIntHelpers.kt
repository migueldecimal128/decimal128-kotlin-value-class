// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt

// Oracle helpers shared by the BigInt-backed property tests, which run on
// every target (JVM + Native) via the testsupport module.

internal val M128: BigInt = BigInt.from("340282366920938463463374607431768211456") // 2^128
internal val M128_MASK: BigInt = M128 - BigInt.ONE // 2^128 - 1

// Unsigned value of a Long limb.
internal fun ubig(x: Long): BigInt = BigInt.from(x.toULong())

// 128-bit value from two limbs (parts don't overlap, so + reconstructs).
internal fun big128(dw0: Long, dw1: Long): BigInt = (ubig(dw1) shl 64) + ubig(dw0)
internal fun big128(v: U128): BigInt = big128(v.dw0, v.dw1)

// Non-negative residue mod 2^128 (the wrapping result of the U128 vocabulary).
internal fun low128(x: BigInt): BigInt {
    var r = x % M128
    if (r.compareTo(BigInt.ZERO) < 0) {
        r += M128
    }
    return r
}

internal val M256: BigInt =
    BigInt.from("115792089237316195423570985008687907853269984665640564039457584007913129639936") // 2^256

// 256-bit value from four limbs.
internal fun big256(dw0: Long, dw1: Long, dw2: Long, dw3: Long): BigInt =
    (ubig(dw3) shl 192) + (ubig(dw2) shl 128) + (ubig(dw1) shl 64) + ubig(dw0)
internal fun big256(v: U256): BigInt = big256(v.dw0, v.dw1, v.dw2, v.dw3)
internal val M256MASK: BigInt = M256 - BigInt.ONE // 2^256 - 1

internal fun sgn(x: Int): Int = if (x < 0) -1 else if (x > 0) 1 else 0

internal val M64MASK: BigInt = BigInt.from(ULong.MAX_VALUE) // 2^64 - 1

// Little-endian 64-bit limbs of a non-negative BigInt (low 4 limbs).
internal fun limbsOf(v: BigInt): LongArray {
    var x = v
    val out = LongArray(4)
    var i = 0
    while (i < 4) {
        out[i] = (x and M64MASK).toLong()
        x = x shr 64
        i += 1
    }
    return out
}

internal fun ten(p: Int): BigInt = BigInt.from(10L).pow(p)
