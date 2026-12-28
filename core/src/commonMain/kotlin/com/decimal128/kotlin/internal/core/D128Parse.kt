// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.InvalidCause.PARSE_MALFORMED
import com.decimal128.kotlin.internal.core.ParseStatus.DOUBLE_DOT
import com.decimal128.kotlin.internal.core.ParseStatus.EMPTY_STRING
import com.decimal128.kotlin.internal.core.ParseStatus.FAILURE_PARSING_INFINITY
import com.decimal128.kotlin.internal.core.ParseStatus.FAILURE_PARSING_NAN
import com.decimal128.kotlin.internal.core.ParseStatus.INVALID_FORMAT
import com.decimal128.kotlin.internal.core.ParseStatus.INVALID_UNDERSCORE_LOCATION
import com.decimal128.kotlin.internal.core.ParseStatus.NO_COEFFICIENT_DIGIT
import com.decimal128.kotlin.internal.core.ParseStatus.NO_EXPONENT_DIGIT
import com.decimal128.kotlin.internal.core.ParseStatus.SUCCESS
import com.decimal128.kotlin.internal.core.ParseStatus.UNEXPECTED_CHAR
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.residueFromDecimalDigit
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.add_128_128x128
import com.decimal128.kotlin.internal.primitive.mul_128_128x128
import com.decimal128.kotlin.internal.primitive.mulPow10_128_128
import com.decimal128.kotlin.internal.primitive.impossible
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128

// Parse a decimal128 from text. Accepts an optional sign, a coefficient with an
// optional '.', an optional 'E'/'e' exponent, '_' digit separators, Inf / Infinity,
// and NaN / qNaN / sNaN with an optional decimal payload (words case-insensitive).
// `d128_parse_ctxnull` is the general body: on syntactic failure it returns null and
// signals invalidOperation on a non-null context.
// `d128_parseOrNaN` is best effort: a quiet NaN on failure, never null.
//
// Holder structs replace multiple return values: each packet fully describes its
// layer's output, so callers never carry loose locals alongside the status.

private value class D128ParseResult(val status: Int, val value: Decimal128) {
    companion object {
        fun success(value: Decimal128): D128ParseResult {
            return D128ParseResult(SUCCESS, value)
        }
        fun failure(status: Int): D128ParseResult {
            return D128ParseResult(status, D128_QNAN0)
        }
    }
}

// Not a value class in this repo: 7 slots, over the 6-slot register-return limit
// (workorder KotlinValueClassWorkOrder.md §12.4).
private class FiniteParseResult(
    val status: Int, val sign: Boolean, val qExp: Int, val coeff: U128, val residue: Int
) {
    companion object {
        fun failure(status: Int): FiniteParseResult {
            return FiniteParseResult(status, false, 0, U128(0, 0), RESIDUE_EXACT)
        }
    }
}

// Parse a `Decimal128`, observing parse flags on `ctx` when non-nil. `ctx == nil`
// means a quiet parse. Returns `nil` on syntactic failure.
internal fun d128_parse_ctxnull(s: String, ctxnull: Context?): Decimal128? {
    val txt = Txt(s)
    val r = parseDec34_ctxnull(txt, ctxnull)
    if (r.status == SUCCESS) {
        return r.value
    }
    verify("") { d128_isNaN(r.value) }
    ctxSignalInvalidOperation_ctxnull(ctxnull, PARSE_MALFORMED)
    return null
}

// Parse a `Decimal128` using the default decimal128 context (tiesToEven, no flag
// sink). Returns `nil` on syntactic failure.
internal fun d128_parse(s: String): Decimal128? {
    return d128_parse_ctxnull(s, null)
}

// Parse a `Decimal128`, observing flags raised during parsing on `ctx`.
internal fun d128_parse_ctx(s: String, ctx: Context): Decimal128? {
    return d128_parse_ctxnull(s, ctx)
}

// Parse, or return a quiet NaN on failure ("best effort", never `nil`).
internal fun d128_parseOrNaN(s: String): Decimal128 {
    val r = d128_parse(s)
    return if (r != null) r else D128_QNAN0
}

private class Txt(s: String) {
    val b: ByteArray = s.encodeToByteArray()
    var i: Int = 0

    fun nextChar(): Int {
        if (i < b.size) {
            val c = b[i].toInt() and 0xFF
            i += 1
            return c
        }
        return 0
    }

    fun nextCharLowercase(): Int {
        if (i < b.size) {
            val c = (b[i].toInt() and 0xFF) or 0x20
            i += 1
            return c
        }
        return 0
    }
}

private fun parseDec34_ctxnull(txt: Txt, ctxnull: Context?): D128ParseResult {
    val chFirst = txt.nextChar()
    var ch = chFirst
    val sign = ch == ascii_minus
    if (ch == ascii_plus || ch == ascii_minus) {
        ch = txt.nextChar()
    }
    if (ch >= ascii_0 && ch <= ascii_9 || ch == ascii_dot) {
        val r = parseFiniteValueText(sign, ch, txt, 34)
        if (r.status == SUCCESS) {
            val rounding = if (ctxnull != null) ctxnull.round else ROUND_TIES_TO_EVEN
            if (rounding >= ROUND_05_UP) {
                // Cold route for round-05up and unnecessary (RoundViaTowardZero.kt).
                val tz = Context(ROUND_TOWARD_ZERO)
                val t = finalize_128_ctxnull(r.sign, r.qExp, r.coeff, r.residue, ROUND_TOWARD_ZERO, tz)
                return D128ParseResult.success(roundViaTowardZero_finish_ctxnull(t, rounding, tz.flags, ctxnull))
            }
            val value = finalize_128_ctxnull(r.sign, r.qExp, r.coeff, r.residue, rounding, ctxnull)
            return D128ParseResult.success(value)
        }
        return D128ParseResult.failure(r.status)
    }
    val chLower = ch or 0x20
    if (chLower == ascii_i) {
        return parseInfinityText(sign, ch, txt)
    }
    if (chLower == ascii_n || chLower == ascii_s || chLower == ascii_q) {
        return parseNanText(sign, ch, txt)
    }
    if (chFirst == 0) {
        return D128ParseResult.failure(EMPTY_STRING)
    }
    return D128ParseResult.failure(INVALID_FORMAT)
}

private val infinityBytes: Long =
    ascii_i.toLong() or (ascii_n.toLong() shl 8) or (ascii_f.toLong() shl 16) or (ascii_i.toLong() shl 24) or
        (ascii_n.toLong() shl 32) or (ascii_i.toLong() shl 40) or (ascii_t.toLong() shl 48) or (ascii_y.toLong() shl 56)

private fun parseInfinityText(sign: Boolean, chFirst: Int, txt: Txt): D128ParseResult {
    var ch = chFirst or 0x20
    var chPrev = 0
    var i = 0
    while (i < 8) {
        val target = (ushr_64_64(infinityBytes, i shl 3) and 0x7F).toInt()
        if (ch != target) {
            if (ch == 0) {
                break
            } else {
                return D128ParseResult.failure(FAILURE_PARSING_INFINITY)
            }
        }
        chPrev = ch
        ch = txt.nextCharLowercase()
        i += 1
    }
    if (ch != 0 || chPrev != ascii_f && chPrev != ascii_y) {
        return D128ParseResult.failure(FAILURE_PARSING_INFINITY)
    }
    return D128ParseResult.success(d128_infinity(sign))
}

// Parse `NaN`, `qNaN` or `sNaN` (case-insensitive) with an optional decimal
// payload. The payload may be written bare (`NaN123`) or parenthesised
// (`NaN(123)`); the two spellings produce bit-identical values.
//
// The parenthesised form is positional and balanced: the `(` must follow the
// word immediately, at least one digit must appear, and the `)` must be the
// last character of the input. So `NaN()`, `NaN(1`, `NaN(1]`, `NaN(1)2(3)`
// and `NaN (1)` are all rejected, and `NaN[1]` / `NaN{1}` are not this form
// at all. The payload alphabet stays decimal digits -- this is a
// paren-tolerant spelling of our own payload syntax, not C `strtod`'s
// `NAN(n-char-sequence)`, which reads letters and underscores too.
//
// Rendering never emits parentheses: `NaN(123)` prints back as `NaN123`.
private fun parseNanText(sign: Boolean, chFirst: Int, txt: Txt): D128ParseResult {
    var ch = chFirst or 0x20
    val hasS = ch == ascii_s
    val hasQ = ch == ascii_q
    if (hasS || hasQ) {
        ch = txt.nextCharLowercase()
    }
    if (ch != ascii_n || txt.nextCharLowercase() != ascii_a || txt.nextCharLowercase() != ascii_n) {
        return D128ParseResult.failure(FAILURE_PARSING_NAN)
    }
    var accumulator = 0L
    var first19accumulator = 0L
    var remainingDigitCount = 0
    ch = txt.nextChar()
    val hasParen = ch == ascii_lParen
    if (hasParen) {
        ch = txt.nextChar()
    }
    var payloadDigitCount = 0
    // The loop stops ON the first non-digit rather than failing there, so the
    // terminating character is available to the balance check below.
    while (ch >= ascii_0 && ch <= ascii_9) {
        if (payloadDigitCount < 33) {
            val d = ch - ascii_0
            if (payloadDigitCount < 19) {
                accumulator = accumulator * 10L + d
            } else if (payloadDigitCount == 19) {
                first19accumulator = accumulator
                accumulator = d.toLong()
                remainingDigitCount = 1
            } else {
                accumulator = accumulator * 10L + d
                remainingDigitCount += 1
            }
        } else {
            accumulator = 0L
            first19accumulator = 0L
            remainingDigitCount = 0
        }
        payloadDigitCount += 1
        ch = txt.nextChar()
    }
    if (hasParen) {
        // at least one digit, and the ')' must be the last character of the input
        if (payloadDigitCount == 0 || ch != ascii_rParen || txt.nextChar() != 0) {
            return D128ParseResult.failure(FAILURE_PARSING_NAN)
        }
    } else if (ch != 0) {
        // unchanged: a bare payload runs to end of input
        return D128ParseResult.failure(FAILURE_PARSING_NAN)
    }
    val payload: U128
    if (first19accumulator == 0L) {
        payload = U128(accumulator, 0L)
    } else {
        val scaled = mulPow10_128_128(first19accumulator, 0L, remainingDigitCount)
        payload = add_128_128x128(scaled.dw0, scaled.dw1, accumulator, 0L)
    }
    return D128ParseResult.success(d128_nan_64x64(sign, hasS, payload.dw0, payload.dw1))
}

private fun parseFiniteValueText(sign: Boolean, chFirst: Int, txt: Txt, maxDigitLen: Int): FiniteParseResult {
    var residue = RESIDUE_EXACT
    var hasCoefficientDigit = false
    var significantDigitCount = 0
    var hasDot = false
    var expSign = false

    var ch = chFirst
    verify("") { chFirst != 0 }

    var chPrev = 0 // for underbar checking

    var fractionalDigitCount = 0
    var exp = 0
    var accumulator = 0L
    var first19accumulator = 0L
    var remainingDigitCount = 0

    while (ch >= ascii_0 && ch <= ascii_9 || ch == ascii_dot || ch == ascii_underbar) {
        if (ch >= ascii_0 && ch <= ascii_9) {
            val d = ch - ascii_0
            hasCoefficientDigit = true
            // count while flushing leading zeros
            significantDigitCount += if (significantDigitCount + d == 0) 0 else 1
            if (significantDigitCount < maxDigitLen + 1) {
                if (significantDigitCount < 20) {
                    accumulator = accumulator * 10L + d
                } else if (significantDigitCount == 20) {
                    first19accumulator = accumulator
                    accumulator = d.toLong()
                    remainingDigitCount = 1
                } else {
                    accumulator = accumulator * 10L + d
                    remainingDigitCount += 1
                }
            } else if (significantDigitCount == maxDigitLen + 1) {
                residue = residueFromDecimalDigit(d)
            } else {
                residue = residueMerge(residue, residueFromDecimalDigit(d))
            }
            fractionalDigitCount += if (hasDot) 1 else 0
        } else if (ch == ascii_dot) {
            if (hasDot) {
                return FiniteParseResult.failure(DOUBLE_DOT)
            }
            if (chPrev == ascii_underbar) {
                return FiniteParseResult.failure(INVALID_UNDERSCORE_LOCATION)
            }
            hasDot = true
        } else if (ch == ascii_underbar) {
            // valid only as digit separator
            if (chPrev < ascii_0 || chPrev > ascii_9) {
                return FiniteParseResult.failure(INVALID_UNDERSCORE_LOCATION)
            }
        } else {
            impossible("cannot be here")
        }
        chPrev = ch
        ch = txt.nextChar()
    }
    // finished with coefficient chars, if any
    if (!hasCoefficientDigit) {
        return FiniteParseResult.failure(NO_COEFFICIENT_DIGIT)
    }
    if (chPrev == ascii_underbar) {
        return FiniteParseResult.failure(INVALID_UNDERSCORE_LOCATION)
    }
    if ((ch or 0x20) == ascii_e) {
        // 'E' or 'e' found
        if (chPrev == ascii_underbar) {
            return FiniteParseResult.failure(INVALID_UNDERSCORE_LOCATION)
        }
        chPrev = ch
        ch = txt.nextChar()
        if (ch == ascii_minus || ch == ascii_plus) {
            expSign = ch == ascii_minus
            ch = txt.nextChar()
        }
        var hasExpDigit = false
        var expSignificantDigitCount = 0L
        while (ch >= ascii_0 && ch <= ascii_9 || ch == ascii_underbar) {
            if (ch >= ascii_0 && ch <= ascii_9) {
                hasExpDigit = true
                val eDigit = ch - ascii_0
                expSignificantDigitCount += if ((expSignificantDigitCount or eDigit.toLong()) == 0L) 0 else 1
                exp = exp * 10 + (ch - ascii_0)
            } else {
                if (chPrev < ascii_0 || chPrev > ascii_9) {
                    return FiniteParseResult.failure(INVALID_UNDERSCORE_LOCATION)
                }
            }
            chPrev = ch
            ch = txt.nextChar()
        }
        if (chPrev == ascii_underbar) {
            return FiniteParseResult.failure(INVALID_UNDERSCORE_LOCATION)
        }
        if (!hasExpDigit) {
            return FiniteParseResult.failure(NO_EXPONENT_DIGIT)
        }
        // clamp exp to 9999 once after the loop
        if (expSignificantDigitCount > 4) {
            exp = 9999
        }
    }
    if (ch != 0) {
        return FiniteParseResult.failure(UNEXPECTED_CHAR)
    }

    val signedExp = if (expSign) -exp else exp
    val qExp = signedExp - fractionalDigitCount + maxOf(0, significantDigitCount - maxDigitLen)

    val coeff: U128
    if (first19accumulator == 0L) {
        coeff = U128(accumulator, 0L)
    } else {
        val scaled = mulPow10_128_128(first19accumulator, 0L, remainingDigitCount)
        coeff = add_128_128x128(scaled.dw0, scaled.dw1, accumulator, 0L)
    }

    return FiniteParseResult(SUCCESS, sign, qExp, coeff, residue)
}
