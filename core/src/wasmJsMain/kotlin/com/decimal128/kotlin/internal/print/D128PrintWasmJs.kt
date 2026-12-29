// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

// wasmJs actual: eight byte stores, low byte first.
internal actual fun storeLane(b: ByteArray, i: Int, w: Long) {
    b[i] = w.toByte()
    b[i + 1] = (w ushr 8).toByte()
    b[i + 2] = (w ushr 16).toByte()
    b[i + 3] = (w ushr 24).toByte()
    b[i + 4] = (w ushr 32).toByte()
    b[i + 5] = (w ushr 40).toByte()
    b[i + 6] = (w ushr 48).toByte()
    b[i + 7] = (w ushr 56).toByte()
}

// wasmJs actual: four byte stores, low byte first.
internal actual fun storeFour(b: ByteArray, i: Int, w: Int) {
    b[i] = w.toByte()
    b[i + 1] = (w ushr 8).toByte()
    b[i + 2] = (w ushr 16).toByte()
    b[i + 3] = (w ushr 24).toByte()
}

// wasmJs actual: decodeToString (ASCII decodes as itself).
internal actual fun stringifyAscii(b: ByteArray, len: Int): String = b.decodeToString(0, len)

// wasmJs actual: decodeToString, as stringifyAscii.
internal actual fun stringifyAscii8DigitPath(b: ByteArray, len: Int): String = b.decodeToString(0, len)
