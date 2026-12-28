// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.bigint.intrinsic

// wasmJs actual: self-contained 32-bit-decomposition high product, independent
// of the primitive layer's umulHi (an oracle must not share an implementation
// with the code it verifies). Kotlin/Wasm has no widening 64x64->128 multiply,
// so the software path is used (mirrors the native actual; JVM uses the JDK
// intrinsic).
actual fun unsignedMulHi(x: Long, y: Long): Long {
    val xLo = x and 0xFFFF_FFFFL
    val xHi = x ushr 32
    val yLo = y and 0xFFFF_FFFFL
    val yHi = y ushr 32

    val pp00 = xLo * yLo
    val pp01 = xHi * yLo
    val pp10 = xLo * yHi
    val pp11 = xHi * yHi

    val mid = pp01 + pp10
    val midCarry = if ((mid xor Long.MIN_VALUE) < (pp01 xor Long.MIN_VALUE)) (1L shl 32) else 0L
    val midWithLo = (pp00 ushr 32) + (mid and 0xFFFF_FFFFL)
    return pp11 + (mid ushr 32) + midCarry + (midWithLo ushr 32)
}
