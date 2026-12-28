// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.U128

/*
 Test-corpus operand hex parsers.

 These decode the *test-vector operand dialects* used by the conformance
 corpora — Intel's RDFP-Math-Lib readtest hex and IBM's dectest hex — not any
 core codec concern. They live in the test harness, not in core interchange.
*/

// ----- Intel BID test-vector hex parser -----

/*
 Parser for the Intel RDFP-Math-Lib test format used in
 IntelRDFPMathLib20U3/TESTS/readtest.in.

 Two accepted spellings:
   "[bc92000000000000,0000000000000000]"  — comma-separated hi,lo (35 chars)
   "[291a7e63609fe32501e21199f946252b]"   — single 32-digit run     (34 chars)

 Returns null on any malformed input. The returned U128 has the BID's high
 64-bit word in its upper half (dw1) and the low word in dw0.
*/
internal fun bid128ParseIntelHex(str: String): U128? {
    val chars = str.encodeToByteArray()
    val n = chars.size
    if (!(n == 34 || n == 35)) {
        return null
    }
    if (chars[0].toInt() != '['.code || chars[n - 1].toInt() != ']'.code) {
        return null
    }

    val hiStart: Int
    val loStart: Int
    if (n == 35) {
        // Comma-separated form. Comma at index 17 (after '[' + 16 hex chars).
        if (chars[17].toInt() != ','.code) {
            return null
        }
        hiStart = 1
        loStart = 18
    } else {
        hiStart = 1
        loStart = 17
    }
    val hi = parseHex16(chars, hiStart) ?: return null
    val lo = parseHex16(chars, loStart) ?: return null
    return fromLoHi_128_64x64(lo, hi)
}

// ----- IBM dectest hex parser -----

/*
 Parser for the IBM dectest-style 128-bit hex format: a '#' prefix followed by
 exactly 32 hex digits, no brackets, no comma. Example:
   "#A20780000000000000000000000003D2"

 The 32 hex digits are the 16-byte big-endian DPD-128 encoding: the first 16
 digits are the high 64-bit word (dw1), the next 16 the low word (dw0). Returns
 null on any malformed input.
*/
internal fun dpd128ParseDecTestHex(str: String): U128? {
    val chars = str.encodeToByteArray()
    if (chars.size != 33) {
        return null
    }
    if (chars[0].toInt() != '#'.code) {
        return null
    }
    val hi = parseHex16(chars, 1) ?: return null
    val lo = parseHex16(chars, 17) ?: return null
    return fromLoHi_128_64x64(lo, hi)
}

/*
 Parse a DPD-64 (decimal64) value in IBM dectest hex format: a '#' prefix
 followed by exactly 16 hex digits, e.g. "#2238000000000001" (17 chars).
 Returns the raw 64-bit word (sign included), mirroring the d128_from_dpd64
 seam; null on any malformed input.
*/
internal fun dpd64ParseDecTestHex(str: String): Long? {
    val chars = str.encodeToByteArray()
    if (chars.size != 17) {
        return null
    }
    if (chars[0].toInt() != '#'.code) {
        return null
    }
    return parseHex16(chars, 1)
}

// ----- Shared hex helper -----

// Parses exactly 16 hex digits starting at off into a big-endian Long. Returns
// null if any of the 16 characters is not a hex digit.
private fun parseHex16(chars: ByteArray, off: Int): Long? {
    var dw = 0L
    var i = 0
    while (i < 16) {
        val ch = chars[off + i].toInt()
        val nib: Long
        if (ch >= '0'.code && ch <= '9'.code) {
            nib = (ch - '0'.code).toLong()
        } else if (ch >= 'A'.code && ch <= 'F'.code) {
            nib = (ch - 'A'.code + 10).toLong()
        } else if (ch >= 'a'.code && ch <= 'f'.code) {
            nib = (ch - 'a'.code + 10).toLong()
        } else {
            return null
        }
        dw = (dw shl 4) or nib
        i += 1
    }
    return dw
}
