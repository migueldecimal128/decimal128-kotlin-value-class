// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.interchange

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.d128_infinity
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.core.d128_isSignaling
import com.decimal128.kotlin.internal.core.d128_nan_64x64
import com.decimal128.kotlin.internal.core.d128_nanPayload
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signBit
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.d128_zero
import com.decimal128.kotlin.internal.core.decimalFNZ_64x64
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.isLt_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.ucmp_int_64x64
import com.decimal128.kotlin.internal.primitive.udiv_64_64x64
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.mul_128_64x64
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.udiv128Pow10

/*
DPD (Densely Packed Decimal) encode/decode for decimal128, plus a decimal64-DPD
decode (d128_from_dpd64). The on-the-wire format is 1 sign bit + 17-bit combination
field G + 110-bit trailing significand T encoded as 11 declets of 10 bits. The
declet codec is Cowlishaw's branchless dpd2bcd/bcd2dpd.
*/

private const val EIGHTEEN_NINES = 999_999_999_999_999_999L // 10^18 - 1
private const val TEN_POW_15_U64 = 1_000_000_000_000_000L
private const val TEN_POW_18_U64 = 1_000_000_000_000_000_000L

// ----- Decode -----

// Decodes a 128-bit decimal value from DPD (Densely Packed Decimal) format.
//
// The 128-bit value is split into two 64-bit words, with `dpdHi` holding the
// most significant bits (including the sign, combination field, and upper
// significand) and `dpdLo` holding the lower 64 bits of the significand.
//
// The combination field is decoded as follows:
// - G0-G1 != 11: Case A, leading significand digit 0-7
// - G0-G3 != 1111: Case B, leading significand digit 8-9
// - G0-G4 == 11110: Infinity
// - G0-G4 == 11111: NaN (G5 indicates signaling)
//
// The trailing significand bits are decoded from 11 DPD declets into a
// binary integer, which is then combined with the leading digit to form
// the full coefficient.
internal fun dpd128Decode(dpdHi: Long, dpdLo: Long): Decimal128 {
    val bias = 6176
    val w = 12 // exponent continuation width for decimal128
    val w5 = 17 // total combination field width
    val t = 110 // trailing field width

    val sign = ushr_64_64(dpdHi, 63) != 0L
    // combination field = top 17 bits below the sign
    val combination = (ushr_64_64(dpdHi, t - 64).toInt()) and 0x1FFFF

    // Low w bits of biased exponent are always at the bottom of G
    val expContinuation = combination and 0x0FFF // G5..G16

    val d0: Long
    val qExp: Int
    var isNaN = false

    val top2 = combination shr (w5 - 2)
    val top4 = combination shr (w5 - 4)
    val top5 = combination shr (w5 - 5)

    if (top2 != 0b11) {
        // Case A: G0G1 is 00, 01, or 10 — leading digit 0..7
        val expMSB = top2
        val biasedExponent = (expMSB shl w) or expContinuation
        qExp = biasedExponent - bias
        // d0 = G2 G3 G4
        d0 = ((combination shr w) and 0b111).toLong()
    } else if (top4 != 0b1111) {
        // Case B: G0G1 == 11, G2G3 != 11 — leading digit 8 or 9
        val expMSB = (combination shr (w5 - 4)) and 0b11
        val biasedExponent = (expMSB shl w) or expContinuation
        qExp = biasedExponent - bias
        // d0 = 8 + G4
        d0 = (8 + ((combination shr w) and 0b1)).toLong()
    } else if (top5 == 0b11110) {
        // Infinity
        return d128_infinity(sign)
    } else {
        // top5 == 0b11111 — NaN
        verify("") { top5 == 0b11111 }
        isNaN = true
        d0 = 0
        qExp = 0
    }

    // Reconstruction: split T into two 60-bit groups of 6 declets. The hi group
    // prepends the leading digit d0. Matches the encoder: declets5Hi is 50 bits
    // (5 declets), declets6Lo is 60 bits (6 declets). We build a single 60-bit
    // "decletsHi6" packing (d0 << 50) | (dpdHi[45:0] << 4) | (dpdLo >>> 60) and
    // run binFromDecletsUpTo7 on it.
    val decletsHi6 =
        (d0 shl 50) or
            ((dpdHi and 0x3FFF_FFFF_FFFFL) shl 4) or
            ushr_64_64(dpdLo, 60)
    val decletsLo6 = dpdLo and 0x0FFF_FFFF_FFFF_FFFFL // 60 bits

    val binHi = binFromDecletsUpTo7(decletsHi6)
    val binLo = binFromDecletsUpTo7(decletsLo6)

    // Combine into a 113-bit coefficient: coeff = binHi * 10^18 + binLo. binHi
    // fits in 16 decimal digits (d0 + 5 declets = 1+15 = 16), so binHi < 10^16 <
    // 2^54, binHi * 10^18 fits in 114 bits and the total coeff < 10^34 < 2^113.
    val coeffLo: Long
    val coeffHi: Long
    if (binHi == 0L) {
        coeffLo = binLo
        coeffHi = 0L
    } else {
        val prodHi = mul_128_64x64(binHi, TEN_POW_18_U64)
        val sum = add_128_128x128(prodHi.dw0, prodHi.dw1, binLo, 0)
        coeffLo = sum.dw0
        coeffHi = sum.dw1
    }

    if (isNaN) {
        val isSignaling = ((combination shr (w5 - 6)) and 1) != 0
        return d128_nan_64x64(sign, isSignaling, coeffLo, coeffHi)
    }

    // Finite. Zero coefficient — preserve the cohort exponent.
    if (isZero_bool_128(coeffLo, coeffHi)) {
        return d128_zero(sign, qExp)
    }
    return decimalFNZ_64x64(sign, qExp, coeffLo, coeffHi)
}

// ----- Encode -----

// Encodes a `Decimal128` value into DPD (Densely Packed Decimal) 128-bit format.
//
// The coefficient is split into three parts:
// - The most significant digit (0..9), encoded directly into the combination field
// - The next 15 digits, encoded as 5 DPD declets into the high significand bits
// - The least significant 18 digits, encoded as 6 DPD declets into the low significand bits
//
// Returned as a `U128`:
// - High 64 bits: sign bit, 17-bit combination field G, and upper 46 bits of T
// - Low 64 bits: lower 64 bits of T
internal fun dpd128Encode(d: Decimal128): U128 {
    // Pick the source coefficient based on classification (finite/NaN/Inf);
    // after this dispatch, a single finite-style declet split handles all.
    val coeff: U128
    if (d128_isFinite(d)) {
        coeff = d128_u128(d)
    } else if (d128_isNaN(d)) {
        coeff = d128_nanPayload(d)
    } else {
        verify("") { d128_isInfinite(d) }
        coeff = U128(0, 0)
    }
    verify("") { isLt_pow10_34_bool_128(coeff.dw0, coeff.dw1) }

    val dlen = digitLen_int_128(coeff.dw0, coeff.dw1)
    verify("") { dlen <= 34 }

    var mostSigBcd4 = 0
    var declets5Hi = 0L
    val binLo: Long

    if (dlen > 18) {
        // Peel off the low 18 digits into binLo.
        // The coefficient is below 10^34, so its high word is below 10^18 and the quotient
        // fits one word.
        var binHi = udiv128Pow10(coeff.dw1, coeff.dw0, 18)
        binLo = coeff.dw0 - binHi * TEN_POW_18_U64
        // qHi holds the upper (dlen - 18) digits, at most 16. If the upper chunk
        // has >= 16 digits (binHi >= 10^15), peel the top digit out into
        // mostSigBcd4.
        if (ucmp_int_64x64(binHi, TEN_POW_15_U64) >= 0) {
            val tDig = udiv_64_64x64(binHi, TEN_POW_15_U64)
            binHi = binHi - (tDig * TEN_POW_15_U64)
            mostSigBcd4 = tDig.toInt()
            verify("") { mostSigBcd4 >= 0 && mostSigBcd4 <= 9 }
        }
        verify("") { ucmp_int_64x64(binHi, TEN_POW_15_U64) < 0 }
        declets5Hi = declets6FromBin(binHi)
    } else {
        // <= 18 digits — entire coefficient fits in the low 64 bits.
        verify("") { coeff.dw1 == 0L }
        binLo = coeff.dw0
    }

    val declets6Lo = declets6FromBin(binLo)
    val signCombo = encodeSignAndGCombinationFieldDpd128(d, mostSigBcd4)
    val dpdLo = (declets5Hi shl 60) or declets6Lo
    val dpdHi = (signCombo.toLong() shl 46) or ushr_64_64(declets5Hi, 4)
    return fromLoHi_128_64x64(dpdLo, dpdHi)
}

// Encodes the sign bit and 17-bit G (combination) field for a DPD-128 value.
//
// The combination field encodes the sign, exponent MSBs, and most significant
// digit according to the IEEE 754-2019 DPD rules:
// - Case A (digit 0-7): `0ee ddd` or `10e eee` -- exponent MSBs in G0-G1, digit in G2-G4
// - Case B (digit 8-9): `110e ed` or `111e ed` -- exponent MSBs in G2-G3, digit low bit in G4
// - Infinity: G0-G4 = `11110`
// - NaN: G0-G4 = `11111`, G5 = signaling flag
//
// Returns an 18-bit value: bit 17 is the sign, bits 16-0 are the G field.
private fun encodeSignAndGCombinationFieldDpd128(d: Decimal128, mostSigBcd4: Int): Int {
    val sBit = d128_signBit(d)
    val gField: Int

    if (d128_isFinite(d)) {
        // Both zero and finite-non-zero take the same encoding path.
        verify("") { mostSigBcd4 >= 0 && mostSigBcd4 <= 9 }
        val biasedQExp = d128_qExp(d) + 6176
        val expMSB = (biasedQExp shr 12) and 0x3
        val expLSB = biasedQExp and 0x0FFF

        val gPrefix: Int
        if (mostSigBcd4 <= 7) {
            // Case A: 0xxxx or 10xxx
            gPrefix = (expMSB shl 3) or (mostSigBcd4 and 0x7)
        } else {
            // Case B: 110xx or 1110x
            gPrefix = 0b11000 or (expMSB shl 1) or (mostSigBcd4 and 0x1)
        }
        gField = (gPrefix shl 12) or expLSB
    } else if (d128_isInfinite(d)) {
        // G0-G4 = 11110
        gField = 0b11110 shl 12
    } else {
        // NaN
        verify("") { d128_isNaN(d) }
        val isSignaling = if (d128_isSignaling(d)) 1 else 0
        gField = (0b11111 shl 12) or (isSignaling shl 11)
    }
    return (sBit shl 17) or gField
}

// ----- Declet packing helpers -----

// Decodes up to 7 DPD declets packed into an `Long` into a binary integer.
//
// Declets are packed 10 bits each from least significant to most significant.
// The topmost declet may use fewer than 10 bits (at most 4), corresponding to
// the leading digit of a 34-digit decimal128 coefficient (0-9).
private fun binFromDecletsUpTo7(declets7: Long): Long {
    var bin = 0L
    var decletsT = declets7
    var multiplier = 1L
    while (decletsT != 0L) {
        val declet = decletsT and 0x3FF
        val bin1 = dpdDecodeDeclet(declet)
        bin = bin + (bin1 * multiplier)
        multiplier = multiplier * 1000
        decletsT = ushr_64_64(decletsT, 10)
    }
    return bin
}

// Encodes a binary integer into 6 DPD declets.
//
// Repeatedly extracts the least significant 3 decimal digits via a
// magic-constant reciprocal multiply, encodes each as a 10-bit DPD declet,
// and packs them from least significant to most significant.
//
// - parameter bin: 0..999_999_999_999_999_999 (at most 18 decimal digits).
// - returns: 60-bit value: 6 packed DPD declets, 10 bits each, LSB-first.
private fun declets6FromBin(bin: Long): Long {
    verify("") { ucmp_int_64x64(bin, EIGHTEEN_NINES) <= 0 }
    var t = bin
    var declets6 = 0L
    var shift = 0
    while (t != 0L) {
        // q = t / 1000 via magic-constant reciprocal multiplication; exact for
        // t < 2^60 (bin < 10^18 keeps the high word below 2^54).
        val q = ushr_64_64(umulHi_64_64x64(t, 0x020C49BA5E353F7DL), 3)
        val r = t - (q * 1000)
        val declet = dpdEncodeDeclet(r)
        declets6 = declets6 or (declet shl shift)
        shift += 10
        t = q
    }
    return declets6
}

// ----- Declet codec (Cowlishaw's tables, branchless) -----

// Decode a 10-bit IEEE-754 DPD declet (bits 9..0) into 0..999.
// Mapping: bit9..bit0 -> p q r s t u v w x y
// Equations: Cowlishaw's dpd2bcd (handles canonical and non-canonical forms).
internal fun dpdDecodeDeclet(declet: Long): Long {
    verify("") { ucmp_int_64x64(declet, 1023) <= 0 }

    if (declet == 0L) {
        return 0
    }

    val p = ushr_64_64(declet, 9) and 1
    val q = ushr_64_64(declet, 8) and 1
    val r = ushr_64_64(declet, 7) and 1
    val s = ushr_64_64(declet, 6) and 1
    val t = ushr_64_64(declet, 5) and 1
    val u = ushr_64_64(declet, 4) and 1
    val v = ushr_64_64(declet, 3) and 1
    val w = ushr_64_64(declet, 2) and 1
    val x = ushr_64_64(declet, 1) and 1
    val y = declet and 1

    val ns = s xor 1
    val nx = x xor 1
    val nv = v xor 1
    val nw = w xor 1
    val nt = t xor 1

    val a = (v and w) and (ns or t or nx)
    val b = p and (nv or nw or (s and (t xor 1) and x))
    val c = q and (nv or nw or (s and (t xor 1) and x))
    val d = r

    val e = v and ((nw and x) or ((t xor 1) and x) or (s and x))
    val f = (s and (nv or nx)) or (p and ns and t and v and w and x)
    val g = (t and (nv or nx)) or (q and ns and t and w)
    val h = u

    val i = v and ((nw and nx) or (w and x and (s or t)))
    val j =
        (nv and w) or
            (s and v and nw and x) or
            (p and w and (nx or (ns and (t xor 1))))
    val k = (nv and x) or (t and nw and x) or (q and v and w and (nx or (ns and nt)))
    val m = y

    val d2 = (a shl 3) or (b shl 2) or (c shl 1) or d
    val d1 = (e shl 3) or (f shl 2) or (g shl 1) or h
    val d0 = (i shl 3) or (j shl 2) or (k shl 1) or m

    verify("") { d2 <= 9 }
    verify("") { d1 <= 9 }
    verify("") { d0 <= 9 }

    return d2 * 100 + d1 * 10 + d0
}

// Encode 0..999 into a 10-bit IEEE-754 DPD declet.
internal fun dpdEncodeDeclet(n: Long): Long {
    verify("") { ucmp_int_64x64(n, 999) <= 0 }

    if (n == 0L) {
        return 0
    }

    // Reciprocal-multiply digit extraction for n <= 999.
    val q10 = ushr_64_64(n * 205, 11) // n / 10
    val q100 = ushr_64_64(n * 41, 12) // n / 100

    val d2 = q100
    val d1 = q10 - (q100 * 10)
    val d0 = n - (q10 * 10)

    // BCD bits (MSB→LSB: 8,4,2,1)
    val a = ushr_64_64(d2, 3) and 1
    val b = ushr_64_64(d2, 2) and 1
    val c = ushr_64_64(d2, 1) and 1
    val d = d2 and 1

    val e = ushr_64_64(d1, 3) and 1
    val f = ushr_64_64(d1, 2) and 1
    val g = ushr_64_64(d1, 1) and 1
    val h = d1 and 1

    val i = ushr_64_64(d0, 3) and 1
    val j = ushr_64_64(d0, 2) and 1
    val k = ushr_64_64(d0, 1) and 1
    val m = d0 and 1

    val na = a xor 1
    val ne = e xor 1
    val ni = i xor 1

    val p = b or ((a and j) or ((a and f) and i))
    val q = c or ((a and k) or ((a and g) and i))
    val r = d
    val s = (f and (na or ni)) or ((na and (e and j)) or (e and i))
    val t = g or ((na and (e and k)) or (a and i))
    val u = h
    val v = a or (e or i)
    val w = a or ((e and i) or (ne and j))
    val x = e or ((a and i) or (na and k))
    val y = m

    return (p shl 9) or (q shl 8) or (r shl 7) or (s shl 6) or
        (t shl 5) or (u shl 4) or (v shl 3) or (w shl 2) or
        (x shl 1) or y
}

// ----- Decimal128 convenience surface -----

// Decode a Decimal128 from a 128-bit DPD-encoded value.
internal fun d128_from_dpd128(dpd: U128): Decimal128 {
    return dpd128Decode(dpd.dw1, dpd.dw0)
}

// Encode this Decimal128 into a 128-bit DPD-encoded value.
internal fun d128_to_dpd128(x: Decimal128): U128 {
    return dpd128Encode(x)
}

// Decodes a `Decimal128` from a 64-bit DPD-encoded decimal64 value (IEEE 754-2019
// Section 3.5.2). Every decimal64 value is a strict subset of decimal128, so this decode
// is exact and lossless -- there is no rounding, no context, and no signaling. The
// 16-digit coefficient (< 2^54) and 15-digit NaN payload each fit in a single
// 64-bit word, so unlike `dpd128Decode` this is entirely single-word.
//
// The 50-bit trailing significand T holds 5 DPD declets (the low 15 digits); the
// most significant digit d0 (0..9) comes from the combination field G. Declet
// decoding is shared with `dpd128Decode` via `binFromDecletsUpTo7` /
// `dpdDecodeDeclet`.
//
// The combination field decodes exactly as for decimal128, only narrower:
// - G0-G1 != 11: Case A, leading significand digit 0-7
// - G0-G3 != 1111: Case B, leading significand digit 8-9
// - G0-G4 == 11110: Infinity
// - G0-G4 == 11111: NaN (G5 indicates signaling)
//
// Non-canonical finite coefficients and NaN payloads cannot arise from DPD (every
// declet decodes to 0..999), so d0 + 5 declets tops out at exactly 10^16 - 1;
// canonicalization is handled by the Decimal128 factories.
internal fun dpd64Decode(dpd64: Long): Decimal128 {
    // IEEE 754-2019 Table 3.6 Decimal64 interchange format parameters, p 23.
    val bias = 398
    val w = 8   // exponent continuation width for decimal64
    val w5 = 13 // total combination field width
    val t = 50  // trailing significand width (5 declets)

    val sign = ushr_64_64(dpd64, 63) != 0L
    // combination field = top 13 bits below the sign
    val combination = (ushr_64_64(dpd64, t).toInt()) and 0x1FFF
    val coeffT = dpd64 and ((1L shl t) - 1) // lower 50 bits: 5 declets

    // Low w bits of the biased exponent are always at the bottom of G.
    val expContinuation = combination and 0xFF // G5..G12

    val d0: Long
    val qExp: Int
    var isNaN = false

    val top2 = combination shr (w5 - 2)
    val top4 = combination shr (w5 - 4)
    val top5 = combination shr (w5 - 5)

    if (top2 != 0b11) {
        // Case A: G0G1 is 00, 01, or 10 — leading digit 0..7
        val expMSB = top2
        val biasedExponent = (expMSB shl w) or expContinuation
        qExp = biasedExponent - bias
        // d0 = G2 G3 G4
        d0 = ((combination shr w) and 0b111).toLong()
    } else if (top4 != 0b1111) {
        // Case B: G0G1 == 11, G2G3 != 11 — leading digit 8 or 9
        val expMSB = (combination shr (w5 - 4)) and 0b11
        val biasedExponent = (expMSB shl w) or expContinuation
        qExp = biasedExponent - bias
        // d0 = 8 + G4
        d0 = (8 + ((combination shr w) and 0b1)).toLong()
    } else if (top5 == 0b11110) {
        // Infinity
        return d128_infinity(sign)
    } else {
        // top5 == 0b11111 — NaN
        verify("") { top5 == 0b11111 }
        isNaN = true
        d0 = 0
        qExp = 0
    }

    // Fold d0 into the 6th declet slot: dpdDecodeDeclet(d) == d for a single
    // digit 0..9, so binFromDecletsUpTo7 folds it in at multiplier 10^15 — the
    // same trick dpd128Decode uses for ITS leading digit. For NaN, d0 = 0 and
    // coeffT alone is the raw payload. The whole value fits one Long; the
    // decimal128 upper word is zero.
    val coeff = binFromDecletsUpTo7((d0 shl 50) or coeffT)

    if (isNaN) {
        val isSignaling = ((combination shr (w5 - 6)) and 1) != 0
        return d128_nan_64x64(sign, isSignaling, coeff, 0L)
    }

    // Finite. Zero coefficient — preserve the cohort exponent.
    if (coeff == 0L) {
        return d128_zero(sign, qExp)
    }
    return decimalFNZ_64x64(sign, qExp, coeff, 0L)
}

// Decode a `Decimal128` from a 64-bit DPD-encoded decimal64 value, its bit pattern
// taken as one 64-bit word, mirroring the seam of `d128_from_bid64`.
internal fun d128_from_dpd64(dpd64: Long): Decimal128 {
    return dpd64Decode(dpd64)
}
