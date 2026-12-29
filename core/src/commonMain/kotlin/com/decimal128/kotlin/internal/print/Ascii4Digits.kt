// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

// ASCII_4_DIGIT_TABLE[n] is the four ASCII digits of n < 10^4 with leading zeros, the
// thousands in the low byte (go-decimal's ascii4DigitTable). Every digit the library prints comes
// from it, four at a time: two entries make the eight ASCII digits of D128Print.kt's
// ascii8Digits, and storeAscii4Digits writes four digits in one store. Built once, when
// the file's class initializes. The table holds 2^14 entries, the ones from 10^4 up
// unused, so ascii4Digits's index mask proves every read in bounds and no bounds check
// is emitted.
private const val ASCII_4_DIGIT_TABLE_BCE = (1 shl 14) - 1

private val ASCII_4_DIGIT_TABLE: IntArray = IntArray(ASCII_4_DIGIT_TABLE_BCE + 1).also { t ->
    var n = 0
    while (n < 10000) {
        t[n] = (0x30 + n / 1000) or
            ((0x30 + (n / 100) % 10) shl 8) or
            ((0x30 + (n / 10) % 10) shl 16) or
            ((0x30 + n % 10) shl 24)
        n += 1
    }
}

// The four ASCII digits of n < 10^4, the first in the low byte.
internal fun ascii4Digits(n: Long): Long =
    ASCII_4_DIGIT_TABLE[n.toInt() and ASCII_4_DIGIT_TABLE_BCE].toLong()

// Writes the four digits of n < 10^4 to b[at..i+3], the first at b[at], in one store.
internal fun storeAscii4Digits(ascii: ByteArray, at: Int, n: Long) {
    storeFour(ascii, at, ascii4Digits(n).toInt())
}

// Writes the 4 bytes of `w` to b[i..i+3], low byte first. Platform actuals: one 4-byte
// little-endian store on the JVM (byte-array view VarHandle) and Native (setIntAt); four
// byte stores on wasmJs.
internal expect fun storeFour(b: ByteArray, i: Int, w: Int)
