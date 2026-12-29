// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.print

import java.lang.invoke.MethodHandles
import java.lang.invoke.VarHandle
import java.nio.ByteOrder

private val LONG_LE: VarHandle = MethodHandles.byteArrayViewVarHandle(LongArray::class.java, ByteOrder.LITTLE_ENDIAN)

// JVM actual: one 8-byte little-endian store through a byte-array view VarHandle.
internal actual fun storeLane(buffer: ByteArray, at: Int, lane: Long) {
    LONG_LE.set(buffer, at, lane)
}

private val INT_LE: VarHandle = MethodHandles.byteArrayViewVarHandle(IntArray::class.java, ByteOrder.LITTLE_ENDIAN)

// JVM actual: one 4-byte little-endian store through a byte-array view VarHandle.
internal actual fun storeFour(b: ByteArray, i: Int, w: Int) {
    INT_LE.set(b, i, w)
}

// JVM actual: the (ascii, hibyte, offset, count) String constructor, small enough to
// inline, unlike the Charset ones; it copies the bytes.
@Suppress("DEPRECATION", "PLATFORM_CLASS_MAPPED_TO_KOTLIN")
internal actual fun stringifyAscii(b: ByteArray, len: Int): String = java.lang.String(b, 0, 0, len) as String

// JVM actual: the Latin-1 String constructor (ASCII is Latin-1), which copies the bytes.
internal actual fun stringifyAscii8DigitPath(b: ByteArray, len: Int): String = String(b, 0, len, Charsets.ISO_8859_1)
