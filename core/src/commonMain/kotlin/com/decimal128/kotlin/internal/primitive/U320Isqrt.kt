// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.math.sqrt

// Floor square root of a U320, for U320Sqrt (nothing in the library uses either now):
// Newton from above, s <- (s + r/s) / 2 with the 320/160 MG divide, until s stops
// decreasing (about three divides for 95-96-digit radicands). The floor root is unique,
// so the result is the same in every port whatever the start.
//
// In Kotlin: the start (>= the root) comes from a double sqrt of the top 62-63 bits;
// radicands of at most 128 bits take the same iteration on 128 bits. kotlin.math.sqrt
// and ULong <-> Double (correctly rounded / truncating on every target) take the place
// of Java's unsigned helpers.

private const val TWO_POW_64: Double = 18446744073709551616.0       // 2^64, exact
private const val TWO_POW_MINUS_40: Double = 1.0 / 1099511627776.0  // 2^-40, exact

// floor(sqrt(r)); the root of a U320 is < 2^160, returned as a U192.
fun isqrt_320(r0: Long, r1: Long, r2: Long, r3: Long, r4: Long): U192 {
    val bits = bitLen_int_320(r0, r1, r2, r3, r4)
    if (bits <= 128) {
        return U192(isqrt_128(r0, r1))
    }
    // Top 62-63 bits with an even shift, so sqrt(r) ~ sqrt(t)*2^(shift/2).
    val shift = (bits - 62) and 1.inv()
    val t = shr_320_320(r0, r1, r2, r3, r4, shift).dw0     // < 2^63
    val f = sqrt(t.toDouble())                              // < 2^32, relative error < 2^-52
    // sqrt(r) < sqrt(t + 1)*2^(shift/2); scale f by 2^20 and pad so the start
    // is never below the root (Newton from above needs that).
    val half = shift shr 1                                  // >= 33
    val start = (f * 1048576.0).toLong()                    // < 2^52
    var x = shl_320_320(start + 4L, 0L, 0L, 0L, 0L, half - 20)
    // Near 2^320 the padded start can reach 2^160; the root is below it, so
    // the largest 160-bit value is still a start from above (and a valid
    // divisor).
    if (bitLen_int_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4) > 160) {
        x = U320(-1L, -1L, -1L ushr 32, 0L, 0L)
    }
    while (true) {
        val qr = divRem_320_160_mg(r0, r1, r2, r3, r4, x.dw0, x.dw1, x.dw2)
        val sum = add_320_320x320(
            x.dw0, x.dw1, x.dw2, x.dw3, x.dw4,
            qr.quotDw0, qr.quotDw1, qr.quotDw2, qr.quotDw3, qr.quotDw4
        )
        val y = shr_320_320(sum.dw0, sum.dw1, sum.dw2, sum.dw3, sum.dw4, 1)
        if (cmp_int_320x320(y.dw0, y.dw1, y.dw2, y.dw3, y.dw4, x.dw0, x.dw1, x.dw2, x.dw3, x.dw4) >= 0) {
            break
        }
        x = y
    }
    return x.u192()
}

// floor(sqrt(r)) for a 128-bit radicand, Newton from above.
private fun isqrt_128(lo: Long, hi: Long): Long {
    if ((hi == 0L) && (ucmp_int_64x64(lo, 2L) < 0)) {
        return lo
    }
    // Start above the root: the double estimate (relative error ~2^-52)
    // padded by 2^-40 of itself plus 2, capped at 2^64 - 1 (the largest
    // possible root).
    val f = sqrt(hi.toULong().toDouble() * TWO_POW_64 + lo.toULong().toDouble())
    val padded = f * (1.0 + TWO_POW_MINUS_40) + 2.0
    var x = if (padded >= TWO_POW_64) -1L else padded.toULong().toLong()
    while (true) {
        // y = (x + r/x) >> 1 on 128 bits (x < 2^64, r/x < 2^128, no overflow).
        // A y of 2^64 or more is >= x, so the iteration stops (as Swift's
        // UInt128 compare).
        val qr = divRem_q128r128_128x128(lo, hi, x, 0L)
        val sLo = qr.quotDw0 + x
        val sHi = qr.quotDw1 + carryBitOf(sLo, x)
        val y = (sLo ushr 1) or (sHi shl 63)
        if (((sHi ushr 1) != 0L) || (ucmp_int_64x64(y, x) >= 0)) {
            break
        }
        x = y
    }
    return x
}
