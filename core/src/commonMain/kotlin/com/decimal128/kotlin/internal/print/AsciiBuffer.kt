// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

// A fixed 64-byte ASCII scratch buffer for the print routines (Swift's
// InlineArray<64, UInt8>). Indices are masked with ASCII_BCE (0x3F) at the
// call sites, exactly as in Swift. str returns the low `length` bytes as a
// String; the Swift Foundation String(decoding:as:UTF8) becomes stringifyAscii
// (D128Print.kt) over the ASCII subset (bytes < 128 decode identically as UTF-8).
internal class AsciiBuffer {

    val b = ByteArray(64)

    fun set(i: Int, ch: Int) {
        b[i] = ch.toByte()
    }

    fun get(i: Int): Int {
        return b[i].toInt() and 0xFF
    }

    fun str(length: Int): String {
        return stringifyAscii(b, length)
    }
}
