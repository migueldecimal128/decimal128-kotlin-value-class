// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import kotlin.experimental.ExperimentalNativeApi

// Native actual: one 8-byte store in host byte order (every Kotlin/Native target this
// library builds for is little-endian).
@OptIn(ExperimentalNativeApi::class)
internal actual fun storeLane(buffer: ByteArray, at: Int, lane: Long) {
    buffer.setLongAt(at, lane)
}

// Native actual: one 4-byte store in host byte order (little-endian on every target).
@OptIn(ExperimentalNativeApi::class)
internal actual fun storeFour(b: ByteArray, i: Int, w: Int) {
    b.setIntAt(i, w)
}

// Native actual: decodeToString (ASCII decodes as itself).
internal actual fun stringifyAscii(b: ByteArray, len: Int): String = b.decodeToString(0, len)

// Native actual: decodeToString, as stringifyAscii.
internal actual fun stringifyAscii8DigitPath(b: ByteArray, len: Int): String = b.decodeToString(0, len)
