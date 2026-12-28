// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The length family (PrimitiveLayer.md D6, D22): bitLen/digitLen over 128- and 256-bit
// magnitudes. Limb forms only (D23/D24): operands are ascending dword limbs; trailing
// scalars (the precomputed bitLen) last. digitLen is the two-step (bitLen * 1233) >> 12
// floor estimate plus one unsigned POW10 compare; bitLen composes from leading-zero
// counts. Lengths are always recomputed, never cached (D7). digitLen_int_32 is the
// scalar (32-bit-operand) member of the contract length family (D32, narrowing D22);
// helpers such as calcBitLenInt and calcDigitLen64 are platform-local decomposition per
// D6, not contract.

// Decimal digit length of a small non-negative scalar (qExp etc.): the same
// (bitLen * 1233) >> 12 estimate plus one POW10 compare as the 128-bit form.
fun digitLen_int_32(x: Int): Int {
    val bitLen = 64 - clz_int_64(x.toLong())
    val loDigitCount = (bitLen * 1233) shr 12
    val idx = (loDigitCount shl 1) and POW10_BCE
    return if (ucmp_int_64x64(x.toLong(), POW10[idx]) < 0) {
        loDigitCount
    } else {
        loDigitCount + 1
    }
}

fun bitLen_int_128(xDw0: Long, xDw1: Long): Int {
    if (xDw1 != 0L) {
        return 128 - clz_int_64(xDw1)
    }
    return 64 - clz_int_64(xDw0)
}

fun digitLen_int_128(xDw0: Long, xDw1: Long): Int {
    return digitLen_int_128_withBitLen(xDw0, xDw1, bitLen_int_128(xDw0, xDw1))
}

fun digitLen_int_128_withBitLen(xDw0: Long, xDw1: Long, bitLen: Int): Int {
    val loDigitCount = (bitLen * 1233) shr 12
    val hiDigitCount = loDigitCount + 1
    val idx = (loDigitCount shl 1) and POW10_BCE
    return if (cmp_int_128x128(
            xDw0, xDw1, POW10[idx], POW10[idx or 1]
        ) < 0) {
        loDigitCount
    } else {
        hiDigitCount
    }
}

fun bitLen_int_256(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long): Int {
    if ((xDw2 or xDw3) != 0L) {
        return 128 + bitLen_int_128(xDw2, xDw3)
    }
    return bitLen_int_128(xDw0, xDw1)
}

fun digitLen_int_256(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long): Int {
    if ((xDw2 or xDw3) != 0L) {
        return digitLen_int_256_withBitLen(
            xDw0, xDw1, xDw2, xDw3, bitLen_int_256(xDw0, xDw1, xDw2, xDw3)
        )
    }
    return digitLen_int_128_withBitLen(xDw0, xDw1, bitLen_int_128(xDw0, xDw1))
}

fun digitLen_int_256_withBitLen(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, bitLen: Int
): Int {
    if (bitLen <= 128) {
        return digitLen_int_128_withBitLen(xDw0, xDw1, bitLen)
    }
    // bitLen > 128: 10^39 (= region B index 0) has bit length 130.
    var loDigitCount = (bitLen * 1233) shr 12
    if (loDigitCount < 39) {
        loDigitCount = 39
    }
    val b = loDigitCount - 39
    val base = (POW10_QUAD_BASE + (b shl 2)) and POW10_BCE
    val cmp = ucmp256(
        xDw0, xDw1, xDw2, xDw3,
        POW10[base], POW10[base + 1], POW10[base + 2], POW10[base + 3]
    )
    return if (cmp < 0) loDigitCount else loDigitCount + 1
}

// -1/0/+1 unsigned 256-bit compare, high limb first (platform-local; Section
// 3.4). Only the length family needs it.
private fun ucmp256(
    xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long,
    yDw0: Long, yDw1: Long, yDw2: Long, yDw3: Long
): Int {
    var c = ucmp_int_64x64(xDw3, yDw3)
    if (c != 0) {
        return c
    }
    c = ucmp_int_64x64(xDw2, yDw2)
    if (c != 0) {
        return c
    }
    c = ucmp_int_64x64(xDw1, yDw1)
    if (c != 0) {
        return c
    }
    return ucmp_int_64x64(xDw0, yDw0)
}
