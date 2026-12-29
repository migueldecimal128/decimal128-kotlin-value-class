// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import com.decimal128.kotlin.internal.core.ascii_0
import com.decimal128.kotlin.internal.primitive.hi32_64
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128

// Integer-to-ASCII rendering for the print routines: 64- and 128-bit magnitudes via
// reciprocal-multiply digit extraction, 8 digits at a time, then the tail. Print-only,
// despite the name. The magic constants divide by powers of 10; dwords are signed
// Long, and sign-bit-set constants are written from the unsigned value they
// represent.
//
// In Kotlin: renders into an AsciiBuffer.

internal const val ASCII_BCE = 0x3F

// Magic constants for division by powers of 10 (unsigned bit patterns).
private const val M_U64_DIV_1E4 = 0x346DC5D63886594BL
private const val S_U64_DIV_1E4_HI = 11
private val M_U64_DIV_1E8 = 0xABCC77118461CEFDuL.toLong()
private const val S_U64_DIV_1E8_HI = 26
private const val DIVISOR_1E8 = 100_000_000L

internal fun uIntToASCII(ascii: AsciiBuffer, off: Int, digitPrintCount: Int, u: Int) {
    verify("") { u >= 0 }
    u64ToASCII(ascii, off, digitPrintCount, u.toLong())
}

// Render the low `digitPrintCount` decimal digits of `value` into `ascii`
// starting at `off`. Returns `digitPrintCount`.
internal fun u64ToASCII(ascii: AsciiBuffer, off: Int, digitPrintCount: Int, value: Long) {
    var digitsRemaining = digitPrintCount
    var ich = off + digitsRemaining
    var t = value
    while (digitsRemaining >= 8) {
        val q = ushr_64_64(umulHi_64_64x64(t, M_U64_DIV_1E8), S_U64_DIV_1E8_HI)
        val r = t - (q * DIVISOR_1E8)
        t = q
        render8DigitsBeforeIndex(ascii, ich, r)
        ich -= 8
        digitsRemaining -= 8
    }
    if (digitsRemaining > 0) {
        renderTailDigitsBeforeIndex(ascii, ich, digitsRemaining, t)
    }
}

// Render the low `digitPrintCount` decimal digits of `value` into `ascii`
// starting at `off`. Returns `digitPrintCount`.
internal fun renderU128(ascii: AsciiBuffer, off: Int, digitPrintCount: Int, value: U128) {
    var hi = value.dw1
    var lo = value.dw0
    var ich = off + digitPrintCount
    var remainingDigitCount = digitPrintCount

    val mask32 = 0xFFFF_FFFFL

    while (hi != 0L) {
        // Schoolbook division of (hi, lo) by 1e8, 8 decimal digits at a time.
        val q2 = ushr_64_64(umulHi_64_64x64(hi, M_U64_DIV_1E8), S_U64_DIV_1E8_HI)
        val r2 = hi - (q2 * DIVISOR_1E8)
        val s2 = (r2 shl 32) or hi32_64(lo)
        val q1 = ushr_64_64(umulHi_64_64x64(s2, M_U64_DIV_1E8), S_U64_DIV_1E8_HI)
        val r1 = s2 - (q1 * DIVISOR_1E8)
        val s1 = (r1 shl 32) or (lo and mask32)
        val q0 = ushr_64_64(umulHi_64_64x64(s1, M_U64_DIV_1E8), S_U64_DIV_1E8_HI)
        val r0 = s1 - (q0 * DIVISOR_1E8)

        lo = (q1 shl 32) + q0
        hi = q2
        render8DigitsBeforeIndex(ascii, ich, r0)
        ich -= 8
        remainingDigitCount -= 8
    }
    while (remainingDigitCount >= 8) {
        val q = ushr_64_64(umulHi_64_64x64(lo, M_U64_DIV_1E8), S_U64_DIV_1E8_HI)
        val r = lo - (q * DIVISOR_1E8)
        lo = q
        render8DigitsBeforeIndex(ascii, ich, r)
        ich -= 8
        remainingDigitCount -= 8
    }
    if (remainingDigitCount > 0) {
        renderTailDigitsBeforeIndex(ascii, ich, remainingDigitCount, lo)
    }
}

// Writes the 8 digits of dw < 1e8 to ascii[offMaxx - 8 .. offMaxx - 1]: two
// storeAscii4Digits stores.
private fun render8DigitsBeforeIndex(ascii: AsciiBuffer, offMaxx: Int, dw: Long) {
    val abcd = ushr_64_64(umulHi_64_64x64(dw, M_U64_DIV_1E4), S_U64_DIV_1E4_HI)
    val efgh = dw - (abcd * 10000)
    storeAscii4Digits(ascii.b, offMaxx - 8, abcd)
    storeAscii4Digits(ascii.b, offMaxx - 4, efgh)
}

internal fun renderTailDigitsBeforeIndex(ascii: AsciiBuffer, offMaxx: Int, renderDigitCount: Int, value: Long) {
    var t = value
    var remainingDigitCount = renderDigitCount
    var ib = offMaxx
    val zero = ascii_0

    while (remainingDigitCount >= 4) {
        val t0 = ushr_64_64(umulHi_64_64x64(t, M_U64_DIV_1E4), S_U64_DIV_1E4_HI)
        val abcd = t - (t0 * 10000)
        t = t0
        storeAscii4Digits(ascii.b, ib - 4, abcd)
        ib -= 4
        remainingDigitCount -= 4
    }
    while (remainingDigitCount > 0) {
        val divTen = ushr_64_64(t * 0xCCCCCCCDL, 35)
        val digit = t - (divTen * 10)
        ib -= 1
        ascii.set(ib and ASCII_BCE, zero + digit.toInt())
        t = divTen
        remainingDigitCount -= 1
    }
}
