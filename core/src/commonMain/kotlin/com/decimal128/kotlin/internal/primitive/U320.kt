// SPDX-License-Identifier: MIT

// U192 and U320, the 320-bit integer types written for the D48 work, now removed:
// U192 holds a 48-digit coefficient as a value (< 10^48 < 2^160, three limbs); U320
// holds values below 10^96 < 2^320 (five limbs). Nothing in the library uses them or
// the other U320 files now; TestU320 still tests them. Both mirror U256: signed Long limb
// fields in ascending order (D23), with the arithmetic on unsigned 64-bit limbs.
//
// In Kotlin: U192 has its own file. U320 is an immutable class, value-returned (P5), as
// U256; U320.swift's functions are top-level functions in Java's primitive shape (K-2):
// they take dwords and return a U320 (or a scalar), so a call allocates only its
// result. The shifts pick their limbs with limbAt (one when per output limb) and the
// double-shift trick (v ushr s or ((w shl 1) shl (63 - s))), which needs no s == 0
// special case.

package com.decimal128.kotlin.internal.primitive

value class U320(val dw0: Long, val dw1: Long, val dw2: Long, val dw3: Long, val dw4: Long) {

    // The one-limb U320 (Swift U320(dw0:)).
    constructor(dw0: Long) : this(dw0, 0L, 0L, 0L, 0L)

    // Widen a U192 (zero-extended).
    constructor(x: U192) : this(x.dw0, x.dw1, x.dw2, 0L, 0L)

    fun isZero(): Boolean {
        return (dw0 or dw1 or dw2 or dw3 or dw4) == 0L
    }

    // Narrow to a U192; the value must fit (dw3 == dw4 == 0).
    fun u192(): U192 {
        verify("U320 does not fit 192 bits") { (dw3 or dw4) == 0L }
        return U192(dw0, dw1, dw2)
    }

    override fun equals(other: Any?): Boolean {
        return other is U320 && dw0 == other.dw0 && dw1 == other.dw1 && dw2 == other.dw2 &&
            dw3 == other.dw3 && dw4 == other.dw4
    }

    override fun hashCode(): Int {
        val h = dw0 xor (dw1 * 31L) xor (dw2 * 131L) xor (dw3 * 1311L) xor (dw4 * 13111L)
        return (h xor (h ushr 32)).toInt()
    }

    companion object {
        val ZERO = U320(0L, 0L, 0L, 0L, 0L)
    }
}

// ----- Compare, bit length -----

// -1, 0 or 1 as x <, ==, > y (unsigned).
fun cmp_int_320x320(
    x0: Long, x1: Long, x2: Long, x3: Long, x4: Long,
    y0: Long, y1: Long, y2: Long, y3: Long, y4: Long
): Int {
    if (x4 != y4) {
        return ucmp_int_64x64(x4, y4)
    }
    if (x3 != y3) {
        return ucmp_int_64x64(x3, y3)
    }
    if (x2 != y2) {
        return ucmp_int_64x64(x2, y2)
    }
    if (x1 != y1) {
        return ucmp_int_64x64(x1, y1)
    }
    return ucmp_int_64x64(x0, y0)
}

// Number of significant bits; 0 for x == 0.
fun bitLen_int_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long): Int {
    if (x4 != 0L) {
        return 320 - x4.countLeadingZeroBits()
    }
    if (x3 != 0L) {
        return 256 - x3.countLeadingZeroBits()
    }
    if (x2 != 0L) {
        return 192 - x2.countLeadingZeroBits()
    }
    if (x1 != 0L) {
        return 128 - x1.countLeadingZeroBits()
    }
    return 64 - x0.countLeadingZeroBits()
}

// Limb length: 0 for x == 0, else 1 + the index of the top nonzero limb.
fun limbLen_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long): Int {
    if (x4 != 0L) {
        return 5
    }
    if (x3 != 0L) {
        return 4
    }
    if (x2 != 0L) {
        return 3
    }
    if (x1 != 0L) {
        return 2
    }
    return if (x0 != 0L) 1 else 0
}

// ----- Shifts -----

// Limb i of x (0 outside 0..4).
private fun limbAt(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, i: Int): Long {
    if (i == 0) {
        return x0
    } else if (i == 1) {
        return x1
    } else if (i == 2) {
        return x2
    } else if (i == 3) {
        return x3
    } else if (i == 4) {
        return x4
    } else {
        return 0L
    }
}

// x << n, 0 <= n < 320; bits shifted past 2^320 must be zero.
fun shl_320_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, n: Int): U320 {
    verify("") { (n >= 0) && (n < 320) }
    verify("shl_320_320 overflow") { (n == 0) || (bitLen_int_320(x0, x1, x2, x3, x4) + n <= 320) }
    val q = n shr 6
    val s = n and 63
    val t = 63 - s
    val a0 = limbAt(x0, x1, x2, x3, x4, -q)
    val a1 = limbAt(x0, x1, x2, x3, x4, 1 - q)
    val a2 = limbAt(x0, x1, x2, x3, x4, 2 - q)
    val a3 = limbAt(x0, x1, x2, x3, x4, 3 - q)
    val a4 = limbAt(x0, x1, x2, x3, x4, 4 - q)
    return U320(
        a0 shl s,
        (a1 shl s) or ((a0 ushr 1) ushr t),
        (a2 shl s) or ((a1 ushr 1) ushr t),
        (a3 shl s) or ((a2 ushr 1) ushr t),
        (a4 shl s) or ((a3 ushr 1) ushr t)
    )
}

// x >> n, 0 <= n < 320.
fun shr_320_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, n: Int): U320 {
    verify("") { (n >= 0) && (n < 320) }
    val q = n shr 6
    val s = n and 63
    val t = 63 - s
    val a0 = limbAt(x0, x1, x2, x3, x4, q)
    val a1 = limbAt(x0, x1, x2, x3, x4, q + 1)
    val a2 = limbAt(x0, x1, x2, x3, x4, q + 2)
    val a3 = limbAt(x0, x1, x2, x3, x4, q + 3)
    val a4 = limbAt(x0, x1, x2, x3, x4, q + 4)
    return U320(
        (a0 ushr s) or ((a1 shl 1) shl t),
        (a1 ushr s) or ((a2 shl 1) shl t),
        (a2 ushr s) or ((a3 shl 1) shl t),
        (a3 ushr s) or ((a4 shl 1) shl t),
        a4 ushr s
    )
}

// The low-n-bits mask for limb i (bits 64i .. 64i+63): all ones, partial or
// none, branch-free.
private fun lowMaskLimb(n: Int, i: Int): Long {
    val m = n - 64 * i                  // bits of this limb below n
    if (m >= 64) {
        return -1L
    }
    if (m <= 0) {
        return 0L
    }
    return (1L shl m) - 1L
}

// True iff any of the low n bits (0 <= n <= 320) of x are set.
fun lowBitsNonZero_320(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, n: Int): Boolean {
    verify("") { (n >= 0) && (n <= 320) }
    return ((x0 and lowMaskLimb(n, 0)) or (x1 and lowMaskLimb(n, 1)) or (x2 and lowMaskLimb(n, 2)) or
        (x3 and lowMaskLimb(n, 3)) or (x4 and lowMaskLimb(n, 4))) != 0L
}

// ----- Add / sub -----

// x + y, trapping on 320-bit overflow.
fun add_320_320x320(
    x0: Long, x1: Long, x2: Long, x3: Long, x4: Long,
    y0: Long, y1: Long, y2: Long, y3: Long, y4: Long
): U320 {
    val r0 = x0 + y0
    var c = carryBitOf(r0, x0)
    val s1 = x1 + y1
    val r1 = s1 + c
    c = carryBitOf(s1, x1) or carryBitOf(r1, s1)
    val s2 = x2 + y2
    val r2 = s2 + c
    c = carryBitOf(s2, x2) or carryBitOf(r2, s2)
    val s3 = x3 + y3
    val r3 = s3 + c
    c = carryBitOf(s3, x3) or carryBitOf(r3, s3)
    val s4 = x4 + y4
    val r4 = s4 + c
    c = carryBitOf(s4, x4) or carryBitOf(r4, s4)
    if (c != 0L) {
        impossible("add_320_320x320 overflow")
    }
    return U320(r0, r1, r2, r3, r4)
}

// x + y for a one-limb y, trapping on 320-bit overflow.
fun add_320_320x64(x0: Long, x1: Long, x2: Long, x3: Long, x4: Long, y: Long): U320 {
    return add_320_320x320(x0, x1, x2, x3, x4, y, 0L, 0L, 0L, 0L)
}

// x - y, trapping on underflow (x < y).
fun sub_320_320x320(
    x0: Long, x1: Long, x2: Long, x3: Long, x4: Long,
    y0: Long, y1: Long, y2: Long, y3: Long, y4: Long
): U320 {
    val r0 = x0 - y0
    var b = carryBitOf(x0, y0)
    val s1 = x1 - y1
    val r1 = s1 - b
    b = carryBitOf(x1, y1) or carryBitOf(s1, b)
    val s2 = x2 - y2
    val r2 = s2 - b
    b = carryBitOf(x2, y2) or carryBitOf(s2, b)
    val s3 = x3 - y3
    val r3 = s3 - b
    b = carryBitOf(x3, y3) or carryBitOf(s3, b)
    val s4 = x4 - y4
    val r4 = s4 - b
    b = carryBitOf(x4, y4) or carryBitOf(s4, b)
    if (b != 0L) {
        impossible("sub_320_320x320 underflow")
    }
    return U320(r0, r1, r2, r3, r4)
}
