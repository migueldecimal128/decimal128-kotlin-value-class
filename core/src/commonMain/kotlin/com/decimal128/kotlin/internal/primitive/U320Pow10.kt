// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Comparisons against 10^p for U320 values (nothing in the library uses them now): the
// digit count, and the residue of a remainder against a power of ten or a general
// divisor. Every power of ten is read at its own width from regions A/B (10^0..10^77) or
// region C (10^78..10^96); none is built as a five-limb value.

// -1, 0 or 1 as x <, ==, > 10^p, 0 <= p <= 96. Compares only the limbs 10^p
// occupies; any nonzero limb of x above them makes x larger.
fun cmp_int_320_pow10(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, p: Int): Int {
    verify("") { (p >= 0) && (p <= 96) }
    if (p <= 38) {
        if ((x2 or x3 or x4) != 0L) {
            return 1
        }
        return cmp_int_128x128(x0, x1, pow10_128_dw0(p), pow10_128_dw1(p))
    }
    if (p <= 77) {
        if (x4 != 0L) {
            return 1
        }
        val i = p - 39
        return cmp_int_320x320(
            x0, x1, x2, x3, 0L,
            pow10_256_dw0(i), pow10_256_dw1(i), pow10_256_dw2(i), pow10_256_dw3(i), 0L
        )
    }
    val i = p - 78
    return cmp_int_320x320(
        x0, x1, x2, x3, x4,
        pow10_320_dw0(i), pow10_320_dw1(i), pow10_320_dw2(i), pow10_320_dw3(i), pow10_320_dw4(i)
    )
}

// Decimal digit count; 0 for x == 0 (as digitLen_int_128). The bit-length
// estimate picks 10^lo, and the comparison runs at that power's width.
fun digitLen_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long): Int {
    val bits = bitLen_int_320(x0, x1, x2, x3, x4)
    if (bits == 0) {
        return 0
    }
    val lo = (bits * 1233) shr 12  // <= 96 for bits <= 320
    return if (cmp_int_320_pow10(x0, x1, x2, x3, x4, lo) < 0) lo else lo + 1
}

// Residue of `rem` against 10^p, 0 <= rem < 10^p, p <= 48: for the add/sub
// paths where the smaller operand drops entirely. rem < 10^48 < 2^160, so
// 2*rem and 10^p both fit three limbs.
fun residueFromRemainderPow10_320(r0: Long, r1: Long, r2: Long, r3: Long, r4: Long, p: Int): Int {
    verify("") { (p >= 0) && (p <= 48) }
    verify("rem >= 10^p") { cmp_int_320_pow10(r0, r1, r2, r3, r4, p) < 0 }
    if ((r0 or r1 or r2 or r3 or r4) == 0L) {
        return RESIDUE_EXACT
    }
    val twice = add_320_320x320(r0, r1, r2, r3, r4, r0, r1, r2, r3, r4)
    val c = cmp_int_320_pow10(twice.dw0, twice.dw1, twice.dw2, twice.dw3, twice.dw4, p)
    if (c < 0) {
        return RESIDUE_LT_HALF
    }
    if (c == 0) {
        return RESIDUE_HALF
    }
    return RESIDUE_GT_HALF
}

// Residue of `rem` against a general divisor, 0 <= rem < divisor <= 10^96 (so
// 2*rem < 2^320), such as a 320/160 divide's remainder.
fun residueFromRemainderDivisor_320(
    r0: Long, r1: Long, r2: Long, r3: Long, r4: Long,
    d0: Long, d1: Long, d2: Long, d3: Long, d4: Long
): Int {
    verify("rem >= divisor") { cmp_int_320x320(r0, r1, r2, r3, r4, d0, d1, d2, d3, d4) < 0 }
    if ((r0 or r1 or r2 or r3 or r4) == 0L) {
        return RESIDUE_EXACT
    }
    val twice = add_320_320x320(r0, r1, r2, r3, r4, r0, r1, r2, r3, r4)
    val c = cmp_int_320x320(twice.dw0, twice.dw1, twice.dw2, twice.dw3, twice.dw4, d0, d1, d2, d3, d4)
    if (c < 0) {
        return RESIDUE_LT_HALF
    }
    if (c == 0) {
        return RESIDUE_HALF
    }
    return RESIDUE_GT_HALF
}
