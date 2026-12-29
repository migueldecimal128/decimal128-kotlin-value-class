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
import com.decimal128.kotlin.internal.primitive.clz_int_64
import com.decimal128.kotlin.internal.primitive.cmp_int_128x128
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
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

// Renders `x` as text in `formatStyle`, one of the `FORMAT_*` styles. Only the 8-digit
// path is here; every other value goes to stringifyDecimalGeneral.
internal fun d128_format(x: Decimal128, formatStyle: Int): String {
    // Both entries keep d128_isFinite in front of the 8-digit path's test, unlike
    // decimal128-c (6a95438), which drops it: in UBD a non-finite value fails that test
    // anyway (NON_FINITE_BIAS makes c.dw1 nonzero). Ported and measured 2026-12-21 (M3
    // Pro, JDK 21, 10 alternated rounds) and not adopted: every formatInto row for 9- to
    // 16-digit integers got slower (+1.4 to +9%), though String-entry rows were up to 5%
    // faster.
    if ((formatStyle == FORMAT_AUTO || formatStyle == FORMAT_ENGINEERING) && d128_isFinite(x)) {
        val c = d128_u128(x)
        val qExp = d128_qExp(x)
        if (c.dw1 == 0L && unsignedLT(c.dw0, U64_1E8) && unsignedLE(qExp - MIN_PLAIN_EXPONENT, -MIN_PLAIN_EXPONENT)) {
            val s = if (d128_signFlag(x)) 1 else 0
            // The String entry's cached integers below 16: no allocation.
            if ((qExp.toLong() or (c.dw0 ushr SMALL_INTEGER_MAXX_POW2)) == 0L) {
                return SMALL_INTEGER_STRINGS[(s shl SMALL_INTEGER_MAXX_POW2) + c.dw0.toInt()]
            }
            val b = ByteArray(DIGIT_PATH_BUF_LEN)
            return stringifyAscii8DigitPath(b, renderDecimal8Digits(b, 0, s, -qExp, c.dw0))
        }
    }
    return stringifyDecimalGeneral(x, formatStyle)
}

// d128_format's paths past the 8-digit one. The 16-digit integer path comes first.
internal fun stringifyDecimalGeneral(x: Decimal128, formatStyle: Int): String {
    if ((formatStyle == FORMAT_AUTO || formatStyle == FORMAT_ENGINEERING) && d128_isFinite(x)) {
        val c = d128_u128(x)
        if (c.dw1 == 0L) {
            val qExp = d128_qExp(x)
            if (qExp == 0) {
                if (unsignedLT(c.dw0, U64_1E16)) {
                    val s = if (d128_signFlag(x)) 1 else 0
                    val b = ByteArray(DIGIT_PATH_BUF_LEN)
                    return stringifyAscii(b, renderInteger16Digits(b, 0, s, c.dw0))
                }
                return stringifyIntegerU64(d128_signFlag(x), c.dw0)
            }
            val n = digitLen_int_128(c.dw0, 0L)
            val eExp = qExp + (if (n == 0) 0 else n - 1)
            if (qExp < 0 && eExp >= MIN_PLAIN_EXPONENT) {
                return stringifyDecimalU64(d128_signFlag(x), c.dw0, n, -qExp)
            }
        }
    }
    return stringifyDecimalFull(x, formatStyle)
}

internal fun stringifyDecimalFull(x: Decimal128, formatStyle: Int): String {
    val ascii = AsciiBuffer()
    return ascii.str(renderDecimalFull(ascii, x, formatStyle))
}

// Writes the text of `x` in `formatStyle` into `dst` from `off` as ASCII bytes and
// returns the end index (`off` + the text length). The caller guarantees 64 bytes of
// room from `off` (the C `d128_format` contract); bytes between the end index and
// `off + 64` may be overwritten with scratch. No terminator is written. Integers below
// 16 take the 8-digit path (the small-integer strings are a String-entry cache), and
// output off the 64-bit fast path copies the bytes renderDecimalFull writes.
//
// The writers of the 8-digit path and the 16-digit integer path, renderDecimal8Digits
// and renderInteger16Digits, are shared by both entries. The routing past them and the
// lane writers (renderIntegerU64, renderDecimalU64) are deliberate twins of the String
// entry's (stringifyDecimalGeneral, stringifyIntegerU64, stringifyDecimalU64) rather
// than shared with it: sharing them measurably slowed the String entry. A change to the
// text layout must be made in both.
internal fun d128_formatInto(dst: ByteArray, off: Int, x: Decimal128, formatStyle: Int): Int {
    verify("d128_formatInto needs 64 bytes of room") { (off >= 0) && (dst.size - off >= 64) }
    if ((formatStyle == FORMAT_AUTO || formatStyle == FORMAT_ENGINEERING) && d128_isFinite(x)) {
        val c = d128_u128(x)
        val qExp = d128_qExp(x)
        if (c.dw1 == 0L && unsignedLT(c.dw0, U64_1E8) && unsignedLE(qExp - MIN_PLAIN_EXPONENT, -MIN_PLAIN_EXPONENT)) {
            val s = if (d128_signFlag(x)) 1 else 0
            return off + renderDecimal8Digits(dst, off, s, -qExp, c.dw0)
        }
    }
    return renderDecimalGeneral(dst, off, x, formatStyle)
}

// d128_formatInto's paths past the 8-digit one. The 16-digit integer path comes first.
internal fun renderDecimalGeneral(dst: ByteArray, off: Int, x: Decimal128, formatStyle: Int): Int {
    if ((formatStyle == FORMAT_AUTO || formatStyle == FORMAT_ENGINEERING) && d128_isFinite(x)) {
        val c = d128_u128(x)
        if (c.dw1 == 0L) {
            val qExp = d128_qExp(x)
            if (qExp == 0) {
                if (unsignedLT(c.dw0, U64_1E16)) {
                    val s = if (d128_signFlag(x)) 1 else 0
                    return off + renderInteger16Digits(dst, off, s, c.dw0)
                }
                return renderIntegerU64(dst, off, d128_signFlag(x), c.dw0)
            }
            val n = digitLen_int_128(c.dw0, 0L)
            val eExp = qExp + (if (n == 0) 0 else n - 1)
            if (qExp < 0 && eExp >= MIN_PLAIN_EXPONENT) {
                return renderDecimalU64(dst, off, d128_signFlag(x), c.dw0, n, -qExp)
            }
        }
    }
    val ascii = AsciiBuffer()
    val len = renderDecimalFull(ascii, x, formatStyle)
    ascii.b.copyInto(dst, off, 0, len)
    return off + len
}

// ---- 64-bit coefficient fast path ----
//
// Plain output (an integer, or digits with a decimal point and no exponent) of a
// finite value whose coefficient fits in 64 bits (at most 20 digits). The coefficient
// becomes up to three 8-digit lanes held in registers: l0 (top, at most 4 digits),
// l1, l2 (low 8 digits), read as 24 zero-padded ASCII digits. A lane is one Long whose
// bytes are ASCII digits, first digit in the low byte. Any window of 8 ASCII digits in
// the string is a funnel shift across two lanes, so nothing is read back from memory.
// Common Kotlin has no 8-byte store into a ByteArray, so storeLane is a platform
// function (8-byte store on JVM and Native, byte stores on wasmJs). Each String-side
// method allocates its own LANE_BUF_LEN-byte array; every window index is masked with
// and 31, and 31 + 8 = LANE_BUF_LEN, so every store is in range. Stores may write past
// the ASCII digits they own; only the first `len` bytes become the result.

private const val LANE_BUF_LEN = 39
private const val LANE_ZERO_POINT_ZEROS = 0x3030303030302E30L // "0.000000"
private const val M_U64_DIV_1E4_LANE = 0x346DC5D63886594BL
private const val M_U64_DIV_1E8_LANE = -0x543388EE7B9E3103L // 0xABCC77118461CEFD as a signed Long
private const val U64_1E8 = 100000000L // 10^8

// Writes the 8 bytes of `lane` at b[at..i+7], low byte first. Platform actuals: one 8-byte
// little-endian store on the JVM (byte-array view VarHandle) and Native (setLongAt);
// eight byte stores on wasmJs.
internal expect fun storeLane(buffer: ByteArray, at: Int, lane: Long)

// v < 1e8 -> its 8 decimal digits as one lane: v / 1e4 by multiply-high, then one
// ASCII_4_DIGIT_TABLE entry for each half.
private fun ascii8Digits(v: Long): Long {
    val hi = umulHi_64_64x64(v, M_U64_DIV_1E4_LANE) ushr 11
    return ascii4Digits(hi) or (ascii4Digits(v - hi * 10000L) shl 32)
}

// The 8 ASCII digits starting at position p (0..23) of the 24-digit string.
private fun laneWindow(l0: Long, l1: Long, l2: Long, p: Int): Long {
    val k = p shr 3
    val r = (p and 7) shl 3
    val a = if (k == 0) l0 else (if (k == 1) l1 else l2)
    val b = if (k == 0) l1 else (if (k == 1) l2 else 0L)
    return (a ushr r) or ((b shl (56 - r)) shl 8)
}

// The String of the ASCII bytes b[0..len-1]. Platform actuals: on the JVM the (ascii,
// hibyte) String constructor, which copies the bytes and inlines; decodeToString elsewhere.
internal expect fun stringifyAscii(b: ByteArray, len: Int): String

// stringifyAscii for the 8-digit path. On the JVM the Latin-1 Charset constructor, a
// call: inlining the (ascii, hibyte) one there measured about 1 ns slower for decimals
// on the 8-digit path.
internal expect fun stringifyAscii8DigitPath(b: ByteArray, len: Int): String

// `d128_formatInto`'s twins of stringifyIntegerU64 and stringifyDecimalU64. Same layout,
// but they write into the caller's buffer from off (window indices masked with and 31
// relative to off, inside its 64 bytes of room) and return the end index.

private fun renderIntegerU64(b: ByteArray, off: Int, sign: Boolean, u: Long): Int {
    val s = if (sign) 1 else 0
    b[off] = ascii_minus.toByte()
    val n = maxOf(digitLen_int_128(u, 0L), 1)
    var l0 = 0L
    var l1 = 0L
    val l2: Long
    if (unsignedLT(u, U64_1E8)) {
        l2 = ascii8Digits(u)
    } else {
        val q1 = umulHi_64_64x64(u, M_U64_DIV_1E8_LANE) ushr 26
        l2 = ascii8Digits(u - q1 * U64_1E8)
        val q2 = umulHi_64_64x64(q1, M_U64_DIV_1E8_LANE) ushr 26
        l1 = ascii8Digits(q1 - q2 * U64_1E8)
        l0 = ascii8Digits(q2)
    }
    val p = 24 - n
    var j = 0
    while (j < n) {
        storeLane(b, off + ((s + j) and 31), laneWindow(l0, l1, l2, p + j))
        j += 8
    }
    return off + s + n
}

// n digits (0..20), f digits after the point (f - n <= 5; f <= 6 when n is 0).
private fun renderDecimalU64(b: ByteArray, off: Int, sign: Boolean, u: Long, n: Int, f: Int): Int {
    val s = if (sign) 1 else 0
    b[off] = ascii_minus.toByte()
    var l0 = 0L
    var l1 = 0L
    val l2: Long
    if (unsignedLT(u, U64_1E8)) {
        l2 = ascii8Digits(u)
    } else {
        val q1 = umulHi_64_64x64(u, M_U64_DIV_1E8_LANE) ushr 26
        l2 = ascii8Digits(u - q1 * U64_1E8)
        val q2 = umulHi_64_64x64(q1, M_U64_DIV_1E8_LANE) ushr 26
        l1 = ascii8Digits(q1 - q2 * U64_1E8)
        l0 = ascii8Digits(q2)
    }
    val p = 24 - n
    if (n > f) {
        val ip = n - f
        var j = 0
        while (j < ip) {
            storeLane(b, off + ((s + j) and 31), laneWindow(l0, l1, l2, p + j))
            j += 8
        }
        // The fraction region ".fff" starts with the point: one word holds the point and
        // the first 7 fraction digits, so the point is not a separate store.
        val at = s + ip
        storeLane(b, off + (at and 31), (laneWindow(l0, l1, l2, p + ip - 1) and 0xFFL.inv()) or ascii_dot.toLong())
        j = 8
        while (j <= f) {
            storeLane(b, off + ((at + j) and 31), laneWindow(l0, l1, l2, p + ip - 1 + j))
            j += 8
        }
        return off + s + n + 1
    }
    // "0." + (f - n) zeros + n digits, built in registers so no store overlaps another.
    val lead = 2 + (f - n) // characters before the first digit (2..7 when n > 0)
    val first = if (n == 0) {
        LANE_ZERO_POINT_ZEROS
    } else {
        (LANE_ZERO_POINT_ZEROS and (-1L ushr (64 - (lead shl 3)))) or
            (laneWindow(l0, l1, l2, p) shl (lead shl 3))
    }
    storeLane(b, off + (s and 31), first)
    var j = 8
    while (j < 2 + f) {
        storeLane(b, off + ((s + j) and 31), laneWindow(l0, l1, l2, p + j - lead))
        j += 8
    }
    return off + s + 2 + f
}

// ---- 8-digit path: coefficient below 10^8, qExp from -6 to 0 ----
//
// Every style d128_format takes it for writes these values in plain notation: the
// digits, with a point inside them or after "0." and zeros. No branch depends on the
// value. ascii8Digits gives all eight digits as ASCII digits, zeros on the left, the last
// in the top byte. Two overlapping 8-byte stores write the result. The first, at
// off + s, is the shown digits, contiguous: the lane shifted down past the digits not
// shown. The second, at the point's place, is the point followed by the f digits after
// it (the lane's top f bytes), and writes those digits again one byte to the right. With
// f = 0 the point lands just past the result. The sign, at b[off], only moves where the
// stores land. Both entries have room past the text (d128_format's own
// DIGIT_PATH_BUF_LEN-byte array, and d128_formatInto's 64 bytes), so the bytes past the
// result are scratch; the furthest byte written is off + 16. The masks on the offsets
// change no value; with them every index into d128_format's array is provably inside
// it (15 + 8 <= DIGIT_PATH_BUF_LEN). (A Long shift uses only the low six bits of its
// count, which stands in for C's & 63.)
//
// This replaced building the result in one register (the digits after the point moved
// up a byte by masks, the point ORed in, and a byte store for the last digit when the
// point pushed it off the word). Exact-length stores (three bytes and three 4-byte words
// of head and tail) were slower still: each store into the caller's array carries its
// own bounds check, and a check of the 64-byte room up front does not remove them (the
// offsets are variable).

private const val DIGIT_PATH_BUF_LEN = 24

private fun unsignedLE(x: Int, y: Int): Boolean = (x xor Int.MIN_VALUE) <= (y xor Int.MIN_VALUE)

// Digits shown for c < 10^8 with f digits after the point: the significant ones (1 for
// zero), and zeros up to the units place when the point is to the left of them (0.05,
// 0.00).
private fun shownDigits8(c: Long, f: Int): Int {
    val c1 = c or 1L
    val t = ((64 - clz_int_64(c1)) * 1233) ushr 12
    val n = t + (if (c1 >= pow10_128_dw0(t)) 1 else 0)
    return if (n > f + 1) n else f + 1
}

// Plain output of c < 10^8 with f = -qExp (0..6) digits after the point, after a sign of
// length s (0 or 1): writes b from off, returns the length. The digit count is in the
// small helper above so that this function stays under the JIT's inlining size
// (FreqInlineSize, 325 bytecode bytes).
private fun renderDecimal8Digits(b: ByteArray, off: Int, s: Int, f: Int, c: Long): Int {
    val w = ascii8Digits(c)
    val shown = shownDigits8(c, f)
    val total = shown + ((f + 7) ushr 3)

    // Digits: the shown ones, contiguous, from the bottom byte. Point: the point, then
    // the f digits after it (the lane's top f bytes), stored over the digits from the
    // point's place on. With f = 0 the point lands just past the result.
    val digits = w ushr (8 * (8 - shown))
    val point = ((w ushr (8 * (8 - f))) shl 8) or ascii_dot.toLong()
    val before = shown - f

    b[off] = ascii_minus.toByte() // overwritten by the first digit unless the sign is set
    storeLane(b, off + (s and 1), digits)
    storeLane(b, off + ((s + before) and 15), point)
    return s + total
}

// ---- 16-digit integer path: coefficient from 10^8 to below 10^16, qExp 0 ----
//
// Every style d128_format takes it for writes these integers in plain notation. Both
// entries reach it first thing past the 8-digit path (stringifyDecimalGeneral,
// renderDecimalGeneral), not in the entries themselves as in C: on the JVM, the test
// and the writer inlined into d128_formatInto slowed its 8-digit rows from 3.6 to
// 5.0 ns, and into d128_format they slowed varied 9- to 16-digit Strings. The
// coefficient splits into hi = c / 10^8 (1 to 8 digits, by multiply-high) and lo, its
// last eight digits; ascii8Digits gives each as one lane of eight ASCII digits. The hi
// lane, shifted down past its leading zeros, is stored at off + s; the lo lane, always
// eight digits, is stored right after hi's digits, over the zero bytes the first store
// left past them. Two 8-byte stores; no branch depends on the value, and no terminator
// is written. The result is at most 17 bytes, and the furthest byte written is off + 16:
// inside d128_formatInto's 64 bytes of room, and inside d128_format's own
// DIGIT_PATH_BUF_LEN-byte array, which the 8-digit path shares. The masks on the
// offsets change no value; with them every index into d128_format's array is provably
// inside it (15 + 8 <= DIGIT_PATH_BUF_LEN). (A Long shift uses only the low six bits of
// its count, which stands in for C's & 63.)

private const val U64_1E16 = U64_1E8 * U64_1E8 // 10^16

// Integer output of 10^8 <= c < 10^16 after a sign of length s (0 or 1): writes b from
// off, returns the length.
private fun renderInteger16Digits(b: ByteArray, off: Int, s: Int, c: Long): Int {
    val hi = umulHi_64_64x64(c, M_U64_DIV_1E8_LANE) ushr 26
    val lo = c - hi * U64_1E8
    val t = ((64 - clz_int_64(hi)) * 1233) ushr 12
    val nh = t + (if (hi >= pow10_128_dw0(t)) 1 else 0) // hi's digits, 1 to 8
    b[off] = ascii_minus.toByte() // overwritten by the first digit unless the sign is set
    storeLane(b, off + (s and 1), ascii8Digits(hi) ushr (8 * (8 - nh)))
    storeLane(b, off + ((s + nh) and 15), ascii8Digits(lo))
    return s + nh + 8
}

private fun stringifyIntegerU64(sign: Boolean, u: Long): String {
    val s = if (sign) 1 else 0
    if (unsignedLT(u, SMALL_INTEGER_MAXX)) {
        return SMALL_INTEGER_STRINGS[(s shl SMALL_INTEGER_MAXX_POW2) + u.toInt()]
    }
    val b = ByteArray(LANE_BUF_LEN)
    b[0] = ascii_minus.toByte()
    val n = maxOf(digitLen_int_128(u, 0L), 1)
    var l0 = 0L
    var l1 = 0L
    val l2: Long
    if (unsignedLT(u, U64_1E8)) {
        l2 = ascii8Digits(u)
    } else {
        val q1 = umulHi_64_64x64(u, M_U64_DIV_1E8_LANE) ushr 26
        l2 = ascii8Digits(u - q1 * U64_1E8)
        val q2 = umulHi_64_64x64(q1, M_U64_DIV_1E8_LANE) ushr 26
        l1 = ascii8Digits(q1 - q2 * U64_1E8)
        l0 = ascii8Digits(q2)
    }
    val p = 24 - n
    var j = 0
    while (j < n) {
        storeLane(b, (s + j) and 31, laneWindow(l0, l1, l2, p + j))
        j += 8
    }
    return stringifyAscii(b, s + n)
}

// n digits (0..20), f digits after the point (f - n <= 5; f <= 6 when n is 0).
private fun stringifyDecimalU64(sign: Boolean, u: Long, n: Int, f: Int): String {
    val b = ByteArray(LANE_BUF_LEN)
    val s = if (sign) 1 else 0
    b[0] = ascii_minus.toByte()
    var l0 = 0L
    var l1 = 0L
    val l2: Long
    if (unsignedLT(u, U64_1E8)) {
        l2 = ascii8Digits(u)
    } else {
        val q1 = umulHi_64_64x64(u, M_U64_DIV_1E8_LANE) ushr 26
        l2 = ascii8Digits(u - q1 * U64_1E8)
        val q2 = umulHi_64_64x64(q1, M_U64_DIV_1E8_LANE) ushr 26
        l1 = ascii8Digits(q1 - q2 * U64_1E8)
        l0 = ascii8Digits(q2)
    }
    val p = 24 - n
    val len: Int
    if (n > f) {
        val ip = n - f
        var j = 0
        while (j < ip) {
            storeLane(b, (s + j) and 31, laneWindow(l0, l1, l2, p + j))
            j += 8
        }
        // The fraction region ".fff" starts with the point: one word holds the point and
        // the first 7 fraction digits, so the point is not a separate store.
        val at = s + ip
        storeLane(b, at and 31, (laneWindow(l0, l1, l2, p + ip - 1) and 0xFFL.inv()) or ascii_dot.toLong())
        j = 8
        while (j <= f) {
            storeLane(b, (at + j) and 31, laneWindow(l0, l1, l2, p + ip - 1 + j))
            j += 8
        }
        len = s + n + 1
    } else {
        // "0." + (f - n) zeros + n digits, built in registers so no store overlaps another.
        val lead = 2 + (f - n) // characters before the first digit (2..7 when n > 0)
        val first = if (n == 0) {
            LANE_ZERO_POINT_ZEROS
        } else {
            (LANE_ZERO_POINT_ZEROS and (-1L ushr (64 - (lead shl 3)))) or
                (laneWindow(l0, l1, l2, p) shl (lead shl 3))
        }
        storeLane(b, s and 31, first)
        var j = 8
        while (j < 2 + f) {
            storeLane(b, (s + j) and 31, laneWindow(l0, l1, l2, p + j - lead))
            j += 8
        }
        len = s + 2 + f
    }
    return stringifyAscii(b, len)
}

// Writes the text of `x` into `ascii` and returns its length.
private fun renderDecimalFull(ascii: AsciiBuffer, x: Decimal128, formatStyle: Int): Int {
    // a minus sign is always written; routines overwrite it for non-negatives
    ascii.set(0, ascii_minus)
    if (d128_isFinite(x)) {
        return toFiniteString(ascii, d128_signFlag(x), d128_qExp(x), d128_u128(x), formatStyle)
    }
    if (formatStyle == FORMAT_INTEL_LIBBID) {
        return toIntelLibbidNonFinite(ascii, x)
    }
    return toNonFiniteString(ascii, x)
}

// Copies the literal `s` into `ascii`; returns its length.
private fun copyLiteral(ascii: AsciiBuffer, s: String): Int {
    val n = s.length
    var i = 0
    while (i < n) {
        ascii.set(i and ASCII_BCE, s[i].code)
        i += 1
    }
    return n
}

// Canonical GDAS specials. Layout: [Inf+, Inf-, NaN+, NaN-, sNaN+, sNaN-]
private val SPECIAL_VALUE_STRINGS = arrayOf(
    "Infinity", "-Infinity", "NaN", "-NaN", "sNaN", "-sNaN"
)

// FORMAT_INTEL_LIBBID's non-finite values: a sign always, and no payload.
private val INTEL_LIBBID_SPECIAL_STRINGS = arrayOf(
    "+Inf", "-Inf", "+NaN", "-NaN", "+SNaN", "-SNaN"
)

private fun toNonFiniteString(ascii: AsciiBuffer, x: Decimal128): Int {
    val signBit = d128_signBit(x)
    if (d128_isInfinite(x)) {
        return copyLiteral(ascii, SPECIAL_VALUE_STRINGS[signBit])
    }
    val snanBit = if (d128_isNotSignaling(x)) 0 else 1
    val nanIndex = 2 + (snanBit shl 1)
    val nanStr = SPECIAL_VALUE_STRINGS[nanIndex + signBit]
    val nanPayload = d128_nanPayload(x)
    if (isZero_bool_128(nanPayload.dw0, nanPayload.dw1)) {
        return copyLiteral(ascii, nanStr)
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

    renderU128(ascii, i, digitLen, nanPayload)
    return totalLen
}

internal fun toFiniteString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, formatStyle: Int): Int {
    val digitLen = digitLen_int_128(u128.dw0, u128.dw1)
    val eExp = qExp + (if (digitLen == 0) 0 else digitLen - 1)
    if (formatStyle == FORMAT_COEFFICIENT_QEXP) {
        return toCoefficientQExpString(ascii, 0, sign, qExp, u128, digitLen)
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

private fun toIntegerString(ascii: AsciiBuffer, sign: Boolean, u128: U128): Int {
    val signBit = if (sign) 1L else 0L
    if (cmp_int_128x128(u128.dw0, u128.dw1, SMALL_INTEGER_MAXX, 0) < 0) {
        val raw = (signBit shl SMALL_INTEGER_MAXX_POW2) + u128.dw0
        val i = (raw and SMALL_INTEGER_BCE.toLong()).toInt()
        return copyLiteral(ascii, SMALL_INTEGER_STRINGS[i])
    }
    val digitLen = digitLen_int_128(u128.dw0, u128.dw1)
    val signLen = signBit.toInt()
    if (sign) {
        ascii.set(0, ascii_minus)
    }
    renderU128(ascii, signLen, digitLen, u128)
    val totalLen = signLen + digitLen
    return totalLen
}

private fun toDecimalPointString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, digitLen: Int): Int {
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
        renderU128(ascii, signLen + leadingZeroCount + 1, digitLen, u128)
        return totalLen
    }
    
    // leadingZeroCount == 0
    renderU128(ascii, signLen, digitLen, u128)
    val iDot = totalLen - digitsRightOfDecimal - 1
    var i = totalLen - 1
    while (i > iDot) {
        ascii.set(i and ASCII_BCE, ascii.get((i - 1) and ASCII_BCE))
        i -= 1
    }
    ascii.set(iDot and ASCII_BCE, ascii_dot)
    return totalLen
}

// Writes the n digits (1 to 4) of an exponent magnitude e < 10^4 to ascii[at..p+n-1]:
// one ASCII_4_DIGIT_TABLE entry, its leading zeros shifted out, in one 4-byte store. The
// store's last 4 - n bytes land past the digits; every caller writes the exponent last,
// at the end of the string, into the 64-byte AsciiBuffer (the longest string is 42
// bytes), so they are inside it and never read.
private fun renderExponentDigits(ascii: AsciiBuffer, at: Int, e: Int, n: Int) {
    verify("") { e < 10000 && n >= 1 && n <= 4 }
    storeFour(ascii.b, at, (ascii4Digits(e.toLong()) ushr (8 * (4 - n))).toInt())
}

private fun toExponentialString(ascii: AsciiBuffer, sign: Boolean, eExp: Int, u128: U128, digitLen: Int): Int {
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
    renderU128(ascii, signLen + decimalPointLen, printedDigitLen, u128)
    if (decimalPointLen > 0) {
        ascii.set(signLen, ascii.get(signLen + 1))
        ascii.set(signLen + 1, ascii_dot)
    }
    val iE = signLen + decimalPointLen + printedDigitLen
    ascii.set(iE, ascii_E)
    ascii.set(iE + 1, expSignByte)
    renderExponentDigits(ascii, totalLen - expDigitLen, eExpAbs, expDigitLen)
    return totalLen
}

private fun toEngineeringString(ascii: AsciiBuffer, sign: Boolean, eExp: Int, u128: U128, digitLen: Int): Int {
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

        renderU128(ascii, signLen + decimalPointLen, digitLen, u128)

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
        renderExponentDigits(ascii, i + 1 + expSignLen, adjustedExpAbs, expDigitLen)
    }
    return totalLen
}

// The text starts at ascii[o] (o is 1 under FORMAT_INTEL_LIBBID's sign, else 0); returns
// its length from there.
private fun toCoefficientQExpString(ascii: AsciiBuffer, o: Int, sign: Boolean, qExp: Int, u128: U128, digitLen: Int): Int {
    val signLen = if (sign) 1 else 0
    val qExpAbs = abs(qExp)
    val printedDigitLen = maxOf(digitLen, 1)
    val expELen = 1
    val expSignLen = 1
    val expSignByte = if (qExp < 0) ascii_minus else ascii_plus
    val expDigitLen = maxOf(digitLen_int_32(qExpAbs), 1)
    val totalLen = signLen + printedDigitLen + expELen + expSignLen + expDigitLen
    if (sign) {
        ascii.set(o, ascii_minus)
    }
    var i = o + signLen
    renderU128(ascii, i, printedDigitLen, u128)
    i += printedDigitLen
    ascii.set(i and ASCII_BCE, ascii_E)
    i += 1
    ascii.set(i and ASCII_BCE, expSignByte)
    i += expSignLen
    renderExponentDigits(ascii, i, qExpAbs, expDigitLen)
    i += expDigitLen
    verify("") { i == o + totalLen }
    return totalLen
}

// FORMAT_INTEL_LIBBID, the text of Intel libbid's bid128_to_string: the coefficient and
// qExp form with a sign always, + or -.
private fun toIntelLibbidString(ascii: AsciiBuffer, sign: Boolean, qExp: Int, u128: U128, digitLen: Int): Int {
    ascii.set(0, if (sign) ascii_minus else ascii_plus)
    return 1 + toCoefficientQExpString(ascii, 1, false, qExp, u128, digitLen)
}

// FORMAT_INTEL_LIBBID's infinities and NaNs: +Inf, -Inf, +NaN, -NaN, +SNaN, -SNaN. A NaN's
// payload is not shown, as bid128_to_string does not show it.
private fun toIntelLibbidNonFinite(ascii: AsciiBuffer, x: Decimal128): Int {
    val signBit = d128_signBit(x)
    val index = if (d128_isInfinite(x)) 0 else (if (d128_isNotSignaling(x)) 2 else 4)
    return copyLiteral(ascii, INTEL_LIBBID_SPECIAL_STRINGS[index + signBit])
}
