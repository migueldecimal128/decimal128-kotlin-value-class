// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Moller & Granlund reciprocal-divide wrappers (core), replacing Knuth Algorithm D for
// the x > 2^128, y > 2^64 case: instead of one hardware divide per quotient limb, build
// a reciprocal once and issue DIV3BY2 steps (Alg. 5, in the Primitive layer). Two
// wrappers, deliberately distinct:
//   - the divide hot path needs only a <= 128-bit quotient (D128 contract) -> the
//     branch-light 2-step div_256_128_q128r128_mg;
//   - sqrt consumes the full U256 quotient -> the div_256_128_q256r128_mg schoolbook
//     loop.
// Do NOT collapse the hot path into the loop.
//
// In Kotlin: the 128-bit intermediates are synthesized from Longs; the DIV3BY2 steps fill
// one reused Quot64Rem128 buffer, so a divide allocates no per-step garbage.

// M&G 256/128 division for the Decimal128 divide: x > 2^128, y > 2^64,
// quotient <= 2^128 (divide contract). One reciprocal build + two DIV3BY2 steps.
fun div_256_128_q128r128_mg(x: U256, y: U128): Quot128Rem128 {
    verify("") { y.dw1 != 0L }

    val shift = y.dw1.countLeadingZeroBits() // 0..63 (y.dw1 != 0)
    val d1 = if (shift == 0) y.dw1 else (y.dw1 shl shift) or (y.dw0 ushr (64 - shift))
    val d0 = if (shift == 0) y.dw0 else (y.dw0 shl shift) // normalized, top bit set
    val v = vReciprocal_64_128_mg(d1, d0)

    // Normalize the dividend into limbs u0..u4 (u4 == 0 for a <=128-bit quotient).
    val u0 = if (shift == 0) x.dw0 else (x.dw0 shl shift)
    val u1 = if (shift == 0) x.dw1 else (x.dw1 shl shift) or (x.dw0 ushr (64 - shift))
    val u2 = if (shift == 0) x.dw2 else (x.dw2 shl shift) or (x.dw1 ushr (64 - shift))
    val u3 = if (shift == 0) x.dw3 else (x.dw3 shl shift) or (x.dw2 ushr (64 - shift))
    val u4 = if (shift == 0) 0L else (x.dw3 ushr (64 - shift))
    verify("quotient exceeds 128 bits") { u4 == 0L }
    // Running remainder = top 128 bits of the normalized dividend; < d (qh == 0).
    verify("quotient exceeds 128 bits (qh)") { cmp_int_128x128(u2, u3, d0, d1) < 0 }

    val buf = Quot64Rem128()
    divRem_q64r128_192x128x64_v_mg(buf, u3, u2, u1, d1, d0, v)
    val qHi = buf.quotDw0
    var remLo = buf.remDw0
    var remHi = buf.remDw1
    divRem_q64r128_192x128x64_v_mg(buf, remHi, remLo, u0, d1, d0, v)
    val qLo = buf.quotDw0
    remLo = buf.remDw0
    remHi = buf.remDw1

    val remainderLo = if (shift == 0) remLo else (remLo ushr shift) or (remHi shl (64 - shift))
    val remainderHi = if (shift == 0) remHi else (remHi ushr shift)
    return Quot128Rem128(qLo, qHi, remainderLo, remainderHi)
}

// Full-quotient M&G 256/128 division: x > 2^128, y > 2^64, quotient up to
// ~192 bits. The sqrt / D38 callers consume the whole U256 quotient (unlike the
// divide path's <=128-bit `div_256_128_q128r128_mg`). Schoolbook over the 5-limb
// dividend / 2-limb divisor: the top two limbs give the 2^192 digit
// (qh in {0,1}, normalized-divisor property), then one DIV3BY2 per lower limb.
fun div_256_128_q256r128_mg(x: U256, y: U128): Quot256Rem128 {
    verify("") { y.dw1 != 0L }

    val shift = y.dw1.countLeadingZeroBits() // 0..63
    val d1 = if (shift == 0) y.dw1 else (y.dw1 shl shift) or (y.dw0 ushr (64 - shift))
    val d0 = if (shift == 0) y.dw0 else (y.dw0 shl shift)
    val v = vReciprocal_64_128_mg(d1, d0)

    val u0 = if (shift == 0) x.dw0 else (x.dw0 shl shift)
    val u1 = if (shift == 0) x.dw1 else (x.dw1 shl shift) or (x.dw0 ushr (64 - shift))
    val u2 = if (shift == 0) x.dw2 else (x.dw2 shl shift) or (x.dw1 ushr (64 - shift))
    val u3 = if (shift == 0) x.dw3 else (x.dw3 shl shift) or (x.dw2 ushr (64 - shift))
    val u4 = if (shift == 0) 0L else (x.dw3 ushr (64 - shift))

    // Top two limbs -> 2^192 quotient digit qh in {0,1}.
    var remLo: Long
    var remHi: Long
    val qh: Long
    if (cmp_int_128x128(u3, u4, d0, d1) >= 0) { // (u4:u3) >= d
        remLo = u3 - d0
        remHi = u4 - d1 - (if (u3.toULong() < d0.toULong()) 1L else 0L) // borrow
        qh = 1L
    } else {
        remLo = u3
        remHi = u4
        qh = 0L
    }

    val buf = Quot64Rem128()
    divRem_q64r128_192x128x64_v_mg(buf, remHi, remLo, u2, d1, d0, v)
    val q2 = buf.quotDw0
    remLo = buf.remDw0
    remHi = buf.remDw1
    divRem_q64r128_192x128x64_v_mg(buf, remHi, remLo, u1, d1, d0, v)
    val q1 = buf.quotDw0
    remLo = buf.remDw0
    remHi = buf.remDw1
    divRem_q64r128_192x128x64_v_mg(buf, remHi, remLo, u0, d1, d0, v)
    val q0 = buf.quotDw0
    remLo = buf.remDw0
    remHi = buf.remDw1

    val remainderLo = if (shift == 0) remLo else (remLo ushr shift) or (remHi shl (64 - shift))
    val remainderHi = if (shift == 0) remHi else (remHi ushr shift)
    return Quot256Rem128(q0, q1, q2, qh, remainderLo, remainderHi)
}
