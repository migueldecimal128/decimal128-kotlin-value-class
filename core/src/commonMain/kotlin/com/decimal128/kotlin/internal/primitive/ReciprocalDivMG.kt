// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Moller & Granlund 2011 ("Improved division by invariant integers") reciprocal
// division primitives (tier-1, like barrettStep). Each division STEP estimates a
// quotient word by multiplying the numerator by a precomputed reciprocal v, then
// applies <= 2 compare-subtract corrections -- no hardware divide in the step. One
// 128/64 divide remains in the reciprocal build (vReciprocal_*); a table+Newton build
// would remove even that (MgDivideProductionMigrationWorkOrder.md Section 9).
// Algorithm numbering (M&G): Alg. 3 = single-word reciprocal; Alg. 4 = DIV2BY1 (2-word
// / 1-word); Alg. 5 = DIV3BY2 (3-word / 2-word). GMP symbols: invert_limb, invert_pi1,
// udiv_qrnnd_preinv, udiv_qr_3by2.
//
// In Kotlin: the JVM and Native targets have no 128-bit integer, so the 128-bit
// intermediates are synthesized from Longs: umulHi_64_64x64 for the 64x64->high
// product, hand-rolled carry/borrow chains (carryBitOf) for the 128-bit add/sub, and
// the 128/64 divide for the one reciprocal-build divide. The hot intermediates stay raw
// (lo, hi) Long pairs (no U128 objects), and the steps fill a caller-reused buffer
// (PrimitiveLayer.md Section 6.4). Long arithmetic wraps, matching Swift's & operators.

// --- Single-word reciprocal (M&G Alg. 3, GMP invert_limb) ---

/**
 * Single-word reciprocal `v` of a normalized 1-word divisor `d` (top bit set):
 * `v = floor((2^128 - 1) / d) - 2^64`. The value DIV2BY1 (Alg. 4) consumes.
 * One 128/64 divide. Precondition: `d` normalized (`d >= 2^63`).
 */
fun vReciprocal_64_64_mg(d: Long): Long {
    val x = -d - 1L
    val out = Quot128Rem64()
    divlu(out, x, -1L, d)
    return out.quotDw0
}

// --- Two-word reciprocal (extends Alg. 3; GMP invert_pi1) ---

/**
 * Single-word reciprocal `v` of the normalized 2-word divisor `(d1:d0)` (d1's
 * top bit set): extends the Alg. 3 single-word reciprocal of `d1` to the
 * two-word divisor. Returns the value DIV3BY2 (Alg. 5) consumes. One 128/64
 * divide. Precondition: `d1 >= 2^63`.
 */
fun vReciprocal_64_128_mg(d1: Long, d0: Long): Long {
    val x = -d1 - 1L
    val out = Quot128Rem64()
    divlu(out, x, -1L, d1)
    var v = out.quotDw0 // invert_limb(d1)
    var p = d1 * v + d0
    if (unsignedLT(p, d0)) {
        v -= 1L
        if (p.toULong() >= d1.toULong()) {
            v -= 1L
            p -= d1
        }
        p -= d1
    }
    val t1 = umulHi_64_64x64(d0, v)
    val t0 = d0 * v
    p += t1
    if (unsignedLT(p, t1)) {
        v -= 1L
        if (p.toULong() >= d1.toULong()
            && (p.toULong() > d1.toULong() || t0.toULong() >= d0.toULong())
        ) {
            v -= 1L
        }
    }
    return v
}

// --- 2-by-1 word division (M&G Alg. 4, GMP udiv_qrnnd_preinv) ---

/**
 * Divide the 2-word numerator `(u1:u0)` by the normalized 1-word divisor `d`
 * (top bit set) using the precomputed reciprocal `v`. Requires `u1 < d`.
 * Returns the 64-bit quotient and the `< d` remainder. No hardware divide.
 */
fun divRem_q64r64_128x64x64_v_mg(out: Quot128Rem64, u1: Long, u0: Long, d: Long, v: Long) {
    // Fill-in form: fills the caller's Quot128Rem64 buffer with the 64-bit quotient
    // (quotDw0) and the < d remainder (remDw0); quotDw1 is demanded 0 on entry and
    // left 0.
    verify("") { out.quotDw1 == 0L }
    val pHi = umulHi_64_64x64(u1, v)
    val pLo = u1 * v
    // (q : q0) = v*u1 + (u1 : u0); then q += 1.
    val qfullLo = pLo + u0
    var q = pHi + u1 + carryBitOf(qfullLo, pLo)
    val q0 = qfullLo
    q += 1L
    var r = u0 - q * d
    if (r.toULong() > q0.toULong()) {
        q -= 1L
        r += d
    } // estimate one too large
    if (r.toULong() >= d.toULong()) {
        q += 1L
        r -= d
    } // still one short (rare)
    out.quotDw0 = q
    out.remDw0 = r
}

// --- 3-by-2 word division (M&G Alg. 5, GMP udiv_qr_3by2) ---

/**
 * Divide the 3-word numerator `(n2:n1:n0)` by the normalized 2-word divisor
 * `(d1:d0)` using the precomputed reciprocal `v`. Requires `(n2:n1) < (d1:d0)`.
 * Returns the 64-bit quotient and the `< d` 128-bit remainder. No hardware divide.
 */
fun divRem_q64r128_192x128x64_v_mg(
    out: Quot64Rem128, n2: Long, n1: Long, n0: Long, d1: Long, d0: Long, v: Long
) {
    val pHi = umulHi_64_64x64(n2, v)
    val pLo = n2 * v
    // (q : q0) = n2*v + (n2 : n1)
    val qfullLo = pLo + n1
    var q = pHi + n2 + carryBitOf(qfullLo, pLo)
    val q0 = qfullLo

    // q*d, low 128 bits = (qdHi : qdLo)
    val qdLo = q * d0
    val qdHi = umulHi_64_64x64(q, d0) + q * d1

    // rem = (n1 : n0) - (qdHi : qdLo) - (d1 : d0)   (low 128 bits; true rem < d)
    val tLo = n0 - qdLo
    val tHi = n1 - qdHi - carryBitOf(n0, qdLo)
    var remLo = tLo - d0
    var remHi = tHi - d1 - carryBitOf(tLo, d0)
    q += 1L

    // Correction 1: estimate one too large.
    if (remHi.toULong() >= q0.toULong()) {
        q -= 1L
        val nLo = remLo + d0
        remHi = remHi + d1 + carryBitOf(nLo, remLo)
        remLo = nLo
    }
    // Correction 2: still one short (rare) — rem >= d.
    if (cmp_int_128x128(remLo, remHi, d0, d1) >= 0) {
        q += 1L
        val nLo = remLo - d0
        remHi = remHi - d1 - carryBitOf(remLo, d0)
        remLo = nLo
    }
    out.quotDw0 = q
    out.remDw0 = remLo
    out.remDw1 = remHi
}

// --- Divide-free reciprocals (M&G Alg. 2: a table seed and Newton steps) ---

/**
 * Single-word reciprocal `v = floor((2^128 - 1) / d) - 2^64` of a normalized 1-word
 * divisor `d` (top bit set), without a divide: Moller & Granlund 2011, Alg. 2 (a table seed
 * and three Newton steps, then one adjustment). The same value as vReciprocal_64_64_mg,
 * whose 128/64 divide is a software routine on arm64.
 */
fun vReciprocal_64_64_mgNewton(d: Long): Long {
    val d0 = d and 1L
    val d40 = (d ushr 24) + 1L
    val d63 = (d ushr 1) + d0
    val v0 = recip_v0((d ushr 55).toInt())
    val v1 = (v0 shl 11) - ((v0 * v0 * d40) ushr 40) - 1L
    val v2 = (v1 shl 13) + ((v1 * ((1L shl 60) - v1 * d40)) ushr 47)
    val e = ((v2 ushr 1) and -d0) - v2 * d63 // modulo 2^64
    var h = umulHi_64_64x64(v2, e)
    val v3 = (v2 shl 31) + (h ushr 1)
    val l = v3 * d
    h = umulHi_64_64x64(v3, d)
    val c = if (unsignedLT(l + d, l)) 1L else 0L
    return v3 - (h + d + c)
}

/**
 * vReciprocal_64_128_mg for the normalized 2-word divisor (d1:d0), started from the
 * divide-free vReciprocal_64_64_mgNewton: the same value, no 128/64 divide.
 */
fun vReciprocal_64_128_mgNewton(d1: Long, d0: Long): Long {
    var v = vReciprocal_64_64_mgNewton(d1)
    var p = d1 * v + d0
    if (unsignedLT(p, d0)) {
        v = v - 1L
        if (!unsignedLT(p, d1)) {
            v = v - 1L
            p = p - d1
        }
        p = p - d1
    }
    val t1 = umulHi_64_64x64(d0, v)
    val t0 = d0 * v
    p = p + t1
    if (unsignedLT(p, t1)) {
        v = v - 1L
        if (!unsignedLT(p, d1) && (unsignedLT(d1, p) || !unsignedLT(t0, d0))) {
            v = v - 1L
        }
    }
    return v
}
