// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

// wasmJs actual: eight byte stores, low byte first.
internal actual fun storeLane(buffer: ByteArray, at: Int, lane: Long) {
    buffer[at] = lane.toByte()
    buffer[at + 1] = (lane ushr 8).toByte()
    buffer[at + 2] = (lane ushr 16).toByte()
    buffer[at + 3] = (lane ushr 24).toByte()
    buffer[at + 4] = (lane ushr 32).toByte()
    buffer[at + 5] = (lane ushr 40).toByte()
    buffer[at + 6] = (lane ushr 48).toByte()
    buffer[at + 7] = (lane ushr 56).toByte()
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
