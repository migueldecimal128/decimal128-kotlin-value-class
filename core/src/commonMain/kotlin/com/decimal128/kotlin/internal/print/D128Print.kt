// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.ascii_0
import com.decimal128.kotlin.internal.core.ascii_a
import com.decimal128.kotlin.internal.core.ascii_dot
import com.decimal128.kotlin.internal.core.ascii_E
import com.decimal128.kotlin.internal.core.ascii_minus
import com.decimal128.kotlin.internal.core.ascii_N
import com.decimal128.kotlin.internal.core.ascii_plus
import com.decimal128.kotlin.internal.core.ascii_s
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_isNotSignaling
import com.decimal128.kotlin.internal.core.d128_nanPayload
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signBit
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.primitive.digitLen_int_32
import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128
import kotlin.math.abs

// decimal128 to-string formatting. `d128_format` is the boundary entry. Its style codes
// are the canonical package-boundary values, consistent with the Int-only Core
// boundary: FORMAT_AUTO, the GDAS to-scientific form (plain when the exponent is <= 0
// and the adjusted exponent is >= -6, scientific otherwise); FORMAT_EXPONENTIAL;
// FORMAT_ENGINEERING; FORMAT_COEFFICIENT_QEXP, the raw coefficient and qExp; and
// FORMAT_INTEL_LIBBID, the text of Intel libbid's bid128_to_string.

internal const val FORMAT_AUTO = 0
internal const val FORMAT_EXPONENTIAL = 1
internal const val FORMAT_ENGINEERING = 2
internal const val FORMAT_COEFFICIENT_QEXP = 3
internal const val FORMAT_INTEL_LIBBID = 4 // bid128_to_string's text: +123E-2, +Inf, +NaN, +SNaN

// Renders `x` as text in `formatStyle`, one of the `FORMAT_*` styles.
internal fun d128_format(x: Decimal128, formatStyle: Int): String {
    return d128ToString(x, formatStyle)
}

private fun d128ToString(x: Decimal128, formatStyle: Int): String {
    val ascii = AsciiBuffer()
    // a minus sign is always written; routines overwrite it for non-negatives
    ascii.set(0, ascii_minus)
    if (d128_isFinite(x)) {
        return toFiniteString(ascii, d128_signFlag(x), d128_qExp(x), d128_u128(x), formatStyle)
    }
    if (formatStyle == FORMAT_INTEL_LIBBID) {
        return toIntelLibbidNonFinite(x)
    }
    return toNonFiniteString(ascii, x)
}

// Canonical GDAS specials. Layout: [Inf+, Inf-, NaN+, NaN-, sNaN+, sNaN-]
private val SPECIAL_VALUE_STRINGS = arrayOf(
    "Infinity", "-Infinity", "NaN", "-NaN", "sNaN", "-sNaN"
)

// FORMAT_INTEL_LIBBID's non-finite values: a sign always, and no payload.
private val INTEL_LIBBID_SPECIAL_STRINGS = arrayOf(
    "+Inf", "-Inf", "+NaN", "-NaN", "+SNaN", "-SNaN"
)

private fun toNonFiniteString(ascii: AsciiBuffer, x: Decimal128): String {
    val signBit = d128_signBit(x)
    if (d128_isInfinite(x)) {
        return SPECIAL_VALUE_STRINGS[signBit]
    }
    val snanBit = if (d128_isNotSignaling(x)) 0 else 1
    val nanIndex = 2 + (snanBit shl 1)
    val nanStr = SPECIAL_VALUE_STRINGS[nanIndex + signBit]
    val nanPayload = d128_nanPayload(x)
    if (isZero_bool_128(nanPayload.dw0, nanPayload.dw1)) {
        return nanStr
    }

    val nanPrefLen = if (snanBit == 1) 4 else 3
    val prefLen = signBit + nanPrefLen
    val digitLen = digitLen_int_128(nanPayload.dw0, nanPayload.dw1)
    val totalLen = prefLen + digitLen

    if (signBit == 1) {
        ascii.set(0, ascii_minus)
    }
    var i = signBit
    if (snanBit == 1) {
        ascii.set(i and ASCII_BCE, ascii_s)
        i += 1
    }
    ascii.set(i and ASCII_BCE, ascii_N)
    i += 1
    ascii.set(i and ASCII_BCE, ascii_a)
    i += 1
    ascii.set(i and ASCII_BCE, ascii_N)
    i += 1

    u128ToASCII(digitLen, nanPayload, ascii, i)
    return ascii.str(totalLen)
}

internal fun toFiniteString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, formatStyle: Int): String {
    val digitLen = digitLen_int_128(u128.dw0, u128.dw1)
    val eExp = qExp + (if (digitLen == 0) 0 else digitLen - 1)
    if (formatStyle == FORMAT_COEFFICIENT_QEXP) {
        return toCoefficientQExpString(ascii, sign, qExp, u128, digitLen)
    }
    if (formatStyle == FORMAT_INTEL_LIBBID) {
        return toIntelLibbidString(ascii, sign, qExp, u128, digitLen)
    }
    if (formatStyle != FORMAT_EXPONENTIAL) {
        if (qExp == 0) {
            return toIntegerString(ascii, sign, u128)
        }
        if (qExp < 0 && eExp >= MIN_PLAIN_EXPONENT) {
            return toDecimalPointString(ascii, sign, qExp, u128, digitLen)
        }
        if (formatStyle == FORMAT_ENGINEERING) {
            return toEngineeringString(ascii, sign, eExp, u128, digitLen)
        }
    }
    return toExponentialString(ascii, sign, eExp, u128, digitLen)
}

private const val MIN_PLAIN_EXPONENT = -6

private val SMALL_INTEGER_STRINGS = arrayOf(
    "0", "1", "2", "3", "4", "5", "6", "7",
    "8", "9", "10", "11", "12", "13", "14", "15",
    "-0", "-1", "-2", "-3", "-4", "-5", "-6", "-7",
    "-8", "-9", "-10", "-11", "-12", "-13", "-14", "-15"
)
private const val SMALL_INTEGER_MAXX_POW2 = 4
private const val SMALL_INTEGER_MAXX = 1L shl SMALL_INTEGER_MAXX_POW2
private const val SMALL_INTEGER_BCE = (1 shl (SMALL_INTEGER_MAXX_POW2 + 1)) - 1

private fun toIntegerString(ascii: AsciiBuffer, sign: Boolean, u128: U128): String {
    val signBit = if (sign) 1L else 0L
    if (cmp_int_128x128(u128.dw0, u128.dw1, SMALL_INTEGER_MAXX, 0) < 0) {
        val raw = (signBit shl SMALL_INTEGER_MAXX_POW2) + u128.dw0
        val i = (raw and SMALL_INTEGER_BCE.toLong()).toInt()
        return SMALL_INTEGER_STRINGS[i]
    }
    val digitLen = digitLen_int_128(u128.dw0, u128.dw1)
    val signLen = signBit.toInt()
    if (sign) {
        ascii.set(0, ascii_minus)
    }
    u128ToASCII(digitLen, u128, ascii, signLen)
    val totalLen = signLen + digitLen
    return ascii.str(totalLen)
}

private fun toDecimalPointString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, digitLen: Int): String {
    val digitsRightOfDecimal = -qExp
    val leadingZeroCount = maxOf(1 + digitsRightOfDecimal - digitLen, 0)
    val signLen = if (sign) 1 else 0
    val decimalPointLen = 1
    val totalLen = signLen + leadingZeroCount + decimalPointLen + digitLen
    if (sign) {
        ascii.set(0, ascii_minus)
    }
    
    if (leadingZeroCount > 0) {
        ascii.set(signLen and ASCII_BCE, ascii_0)
        ascii.set((signLen + 1) and ASCII_BCE, ascii_dot)
        var idx = signLen + 2
        while (idx <= signLen + leadingZeroCount) {
            ascii.set(idx and ASCII_BCE, ascii_0)
            idx += 1
        }
        u128ToASCII(digitLen, u128, ascii, signLen + leadingZeroCount + 1)
        return ascii.str(totalLen)
    }
    
    // leadingZeroCount == 0
    u128ToASCII(digitLen, u128, ascii, signLen)
    val iDot = totalLen - digitsRightOfDecimal - 1
    var i = totalLen - 1
    while (i > iDot) {
        ascii.set(i and ASCII_BCE, ascii.get((i - 1) and ASCII_BCE))
        i -= 1
    }
    ascii.set(iDot and ASCII_BCE, ascii_dot)
    return ascii.str(totalLen)
}

private fun toExponentialString(ascii: AsciiBuffer, sign: Boolean, eExp: Int, u128: U128, digitLen: Int): String {
    val eExpMask = eExp shr 31
    val eExpAbs = (eExp xor eExpMask) - eExpMask
    val signLen = if (sign) 1 else 0
    val decimalPointLen = if (digitLen > 1) 1 else 0
    val printedDigitLen = maxOf(digitLen, 1)
    val expELen = 1
    val expSignLen = 1 // '+' or '-' always written
    val expSignByte = if (eExp < 0) ascii_minus else ascii_plus
    val expDigitLen = maxOf(digitLen_int_32(eExpAbs), 1)
    val totalLen = signLen + decimalPointLen + printedDigitLen + expELen + expSignLen + expDigitLen
    if (sign) {
        ascii.set(0, ascii_minus)
    }
    u128ToASCII(printedDigitLen, u128, ascii, signLen + decimalPointLen)
    if (decimalPointLen > 0) {
        ascii.set(signLen, ascii.get(signLen + 1))
        ascii.set(signLen + 1, ascii_dot)
    }
    val iE = signLen + decimalPointLen + printedDigitLen
    ascii.set(iE, ascii_E)
    ascii.set(iE + 1, expSignByte)
    renderTailDigitsBeforeIndex(ascii, totalLen, expDigitLen, eExpAbs.toLong())
    return ascii.str(totalLen)
}

private fun toEngineeringString(ascii: AsciiBuffer, sign: Boolean, eExp: Int, u128: U128, digitLen: Int): String {
    val signLen = if (sign) 1 else 0

    val isZero = digitLen == 0
    var zerExpAdjustment = 0
    var fnzExpAdjustment = 0
    if (isZero) {
        zerExpAdjustment = (3 - ((eExp % 3) + 3) % 3) % 3
    } else {
        fnzExpAdjustment = (if (eExp >= 0) eExp else ((eExp % 3) + 3)) % 3
    }
    val adjustedExp = eExp + zerExpAdjustment - fnzExpAdjustment

    val adjustedExpMask = adjustedExp shr 31
    val adjustedExpAbs = (adjustedExp xor adjustedExpMask) - adjustedExpMask
    val expSign = if (adjustedExp < 0) ascii_minus else ascii_plus
    val expSignLen = 1
    val expDigitLen = maxOf(digitLen_int_32(adjustedExpAbs), 1)
    val i: Int
    if (isZero) {
        i = signLen + 1 + (if (zerExpAdjustment == 0) 0 else 1 + zerExpAdjustment)
    } else {
        val leftOfRadixPointCount = 1 + fnzExpAdjustment
        val decimalPointLen = if (digitLen > leftOfRadixPointCount) 1 else 0
        val expAlignZeroCount = minOf(maxOf(0, 1 + fnzExpAdjustment - digitLen), 2)
        i = signLen + decimalPointLen + digitLen + expAlignZeroCount
    }

    val totalLen = i + (if (adjustedExp == 0) 0 else 1 + expSignLen + expDigitLen)

    if (sign) {
        ascii.set(0, ascii_minus)
    }
    if (isZero) {
        ascii.set(signLen and ASCII_BCE, ascii_0)
        if (zerExpAdjustment > 0) {
            ascii.set((signLen + 1) and ASCII_BCE, ascii_dot)
            ascii.set((signLen + 2) and ASCII_BCE, ascii_0)
            if (zerExpAdjustment > 1) {
                ascii.set((signLen + 3) and ASCII_BCE, ascii_0)
            }
        }
    } else {
        val leftOfRadixPointCount = 1 + fnzExpAdjustment
        val decimalPointLen = if (digitLen > leftOfRadixPointCount) 1 else 0
        val expAlignZeroCount = minOf(maxOf(0, 1 + fnzExpAdjustment - digitLen), 2)

        u128ToASCII(digitLen, u128, ascii, signLen + decimalPointLen)

        if (expAlignZeroCount >= 1) {
            val startZeroIdx = signLen + decimalPointLen + digitLen
            if (expAlignZeroCount > 1) {
                ascii.set(startZeroIdx and ASCII_BCE, ascii_0)
                ascii.set((startZeroIdx + 1) and ASCII_BCE, ascii_0)
            } else {
                ascii.set(startZeroIdx and ASCII_BCE, ascii_0)
            }
        } else if (digitLen > leftOfRadixPointCount) {
            var j = 0
            while (j < leftOfRadixPointCount) {
                ascii.set((signLen + j) and ASCII_BCE, ascii.get(signLen + j + 1))
                j += 1
            }
            ascii.set((signLen + leftOfRadixPointCount) and ASCII_BCE, ascii_dot)
        }
    }

    if (adjustedExp != 0) {
        ascii.set(i and ASCII_BCE, ascii_E)
        ascii.set((i + 1) and ASCII_BCE, expSign)
        uIntToASCII(ascii, i + 1 + expSignLen, expDigitLen, adjustedExpAbs)
    }
    return ascii.str(totalLen)
}

private fun toCoefficientQExpString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, digitLen: Int): String {
    val signLen = if (sign) 1 else 0
    val qExpAbs = abs(qExp)
    val printedDigitLen = maxOf(digitLen, 1)
    val expELen = 1
    val expSignLen = 1
    val expSignByte = if (qExp < 0) ascii_minus else ascii_plus
    val expDigitLen = maxOf(digitLen_int_32(qExpAbs), 1)
    val totalLen = signLen + printedDigitLen + expELen + expSignLen + expDigitLen
    if (sign) {
        ascii.set(0, ascii_minus)
    }
    var i = signLen
    u128ToASCII(printedDigitLen, u128, ascii, signLen)
    i += printedDigitLen
    ascii.set(i and ASCII_BCE, ascii_E)
    i += 1
    ascii.set(i and ASCII_BCE, expSignByte)
    i += expSignLen
    u64ToASCII(ascii, i, expDigitLen, qExpAbs.toLong())
    i += expDigitLen
    verify("") { i == totalLen }
    return ascii.str(totalLen)
}

// FORMAT_INTEL_LIBBID, the text of Intel libbid's bid128_to_string: the coefficient and
// qExp form with a sign always, + or -.
private fun toIntelLibbidString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, digitLen: Int): String {
    val signText = if (sign) "-" else "+"
    return signText + toCoefficientQExpString(ascii, false, qExp, u128, digitLen)
}

// FORMAT_INTEL_LIBBID's infinities and NaNs: +Inf, -Inf, +NaN, -NaN, +SNaN, -SNaN. A NaN's
// payload is not shown, as bid128_to_string does not show it.
private fun toIntelLibbidNonFinite(x: Decimal128): String {
    val signBit = d128_signBit(x)
    val index = if (d128_isInfinite(x)) 0 else (if (d128_isNotSignaling(x)) 2 else 4)
    return INTEL_LIBBID_SPECIAL_STRINGS[index + signBit]
}
