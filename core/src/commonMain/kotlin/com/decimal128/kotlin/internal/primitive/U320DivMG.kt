// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// 320/160 division, for isqrt_320 (it was also the D48 divide; nothing in the library
// uses either now). Schoolbook over 64-bit limbs in the
// shape of GMP's mpn_sbpi1_div_qr: normalize, then per quotient limb one
// Moller-Granlund DIV3BY2 estimate on the top three remainder limbs (ReciprocalDivMG),
// a multiply-subtract of the divisor's remaining low limb, and at most one add-back. A
// one-limb divisor takes the DIV2BY1 loop instead. When the top two remainder limbs
// equal the divisor's, DIV3BY2's precondition fails and the quotient limb is 2^64 - 1.
//
// In Kotlin: the limb arrays and the two MG step buffers (the steps fill a caller-reused
// buffer, PrimitiveLayer.md Section 6.4) are allocated once per call, not per step.

// x / y and x mod y for a nonzero y < 2^160 (as a U192) and any x < 2^320.
fun divRem_320_160_mg(
    x0: Long, x1: Long, x2: Long, x3: Long, x4: Long,
    y0: Long, y1: Long, y2: Long
): Quot320Rem160 {
    demand("division by zero", (y0 or y1 or y2) != 0L)
    val yBits = bitLen_int_320(y0, y1, y2, 0L, 0L)
    verify("divisor wider than 160 bits") { yBits <= 160 }
    val yLimbs = (yBits + 63) shr 6             // 1..3
    val shift = 64 * yLimbs - yBits             // leading zeros of the top limb
    val ya = longArrayOf(y0, y1, y2)
    val xa = longArrayOf(x0, x1, x2, x3, x4)

    // Normalized divisor d[0..2] (top bit of d[yLimbs-1] set) and dividend
    // u[0..5]; u[6] = 0 guards the first step.
    val d = LongArray(3)
    val u = LongArray(7)
    if (shift == 0) {
        var i = 0
        while (i < 3) {
            d[i] = ya[i]
            i += 1
        }
        i = 0
        while (i < 5) {
            u[i] = xa[i]
            i += 1
        }
    } else {
        val rs = 64 - shift
        d[0] = ya[0] shl shift
        d[1] = (ya[1] shl shift) or (ya[0] ushr rs)
        d[2] = (ya[2] shl shift) or (ya[1] ushr rs)
        u[0] = xa[0] shl shift
        var i = 1
        while (i < 5) {
            u[i] = (xa[i] shl shift) or (xa[i - 1] ushr rs)
            i += 1
        }
        u[5] = xa[4] ushr rs
    }
    val q = LongArray(6)

    if (yLimbs == 1) {
        val dd = d[0]
        val v = vReciprocal_64_64_mg(dd)
        var r = 0L
        var i = 5
        while (i >= 0) {
            val s = divRem_q64r64_128x64x64_v_mg(r, u[i], dd, v)
            q[i] = s.quotDw0
            r = s.remDw0
            i -= 1
        }
        return assemble_320(q, r ushr shift, 0L, 0L)
    }

    val n = yLimbs                              // 2 or 3
    val d1 = d[n - 1]
    val d0 = d[n - 2]
    val v = vReciprocal_64_128_mg(d1, d0)

    var j = 6 - n
    while (j >= 0) {                 // quotient limbs q[0 .. 6-n]
        val n2 = u[j + n]
        val n1 = u[j + n - 1]
        var qj: Long
        if ((n2 == d1) && (n1 == d0)) {
            // DIV3BY2's precondition fails; the quotient limb is 2^64 - 1.
            qj = -1L
            var cy = 0L
            var i = 0
            while (i < n) {
                val pLo = qj * d[i]
                val pHi = umulHi_64_64x64(qj, d[i])
                val lo = pLo + cy
                cy = pHi + carryBitOf(lo, pLo)
                if (unsignedLT(u[j + i], lo)) {
                    cy += 1L
                }
                u[j + i] = u[j + i] - lo
                i += 1
            }
            u[j + n] = u[j + n] - cy
            val top = u[j + n]
            verify("") { top == 0L }
        } else {
            val s = divRem_q64r128_192x128x64_v_mg(n2, n1, u[j + n - 2], d1, d0, v)
            qj = s.quotDw0
            var r0 = s.remDw0
            var r1 = s.remDw1
            // Subtract qj * d[0 .. n-3] (one limb when n == 3) below the estimate.
            var cy = 0L
            var i = 0
            while (i < n - 2) {
                val pLo = qj * d[i]
                val pHi = umulHi_64_64x64(qj, d[i])
                val lo = pLo + cy
                cy = pHi + carryBitOf(lo, pLo)
                if (unsignedLT(u[j + i], lo)) {
                    cy += 1L
                }
                u[j + i] = u[j + i] - lo
                i += 1
            }
            val b0 = carryBitOf(r0, cy)
            r0 = r0 - cy
            val b1 = carryBitOf(r1, b0)
            r1 = r1 - b0
            u[j + n - 2] = r0
            if (b1 != 0L) {
                // qj was one too large: add the divisor back.
                var c = 0L
                i = 0
                while (i < n - 1) {
                    val t1 = u[j + i] + d[i]
                    val t2 = t1 + c
                    c = carryBitOf(t1, d[i]) + carryBitOf(t2, t1)
                    u[j + i] = t2
                    i += 1
                }
                r1 = r1 + d1 + c
                qj = qj - 1L
            }
            u[j + n - 1] = r1
            u[j + n] = 0L
        }
        q[j] = qj
        j -= 1
    }

    // Remainder: u[0 .. n-1] >> shift.
    val rem = LongArray(3)
    var i = 0
    while (i < n) {
        var w = u[i] ushr shift
        if ((shift != 0) && (i + 1 < n)) {
            w = w or (u[i + 1] shl (64 - shift))
        }
        rem[i] = w
        i += 1
    }
    return assemble_320(q, rem[0], rem[1], rem[2])
}

private fun assemble_320(q: LongArray, rem0: Long, rem1: Long, rem2: Long): Quot320Rem160 {
    verify("quotient wider than 320 bits") { q[5] == 0L }
    return Quot320Rem160(q[0], q[1], q[2], q[3], q[4], rem0, rem1, rem2)
}
