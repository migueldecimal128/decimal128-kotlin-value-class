// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// JVM tier-0 actual: the JDK intrinsic (Math.unsignedMultiplyHigh, JDK 18+).
actual fun umulHi_64_64x64(a: Long, b: Long): Long {
    return Math.unsignedMultiplyHigh(a, b)
}
