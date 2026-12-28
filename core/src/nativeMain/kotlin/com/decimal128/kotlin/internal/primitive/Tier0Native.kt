// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Native tier-0 actual: the portable software decomposition. Every non-JVM
// target uses umulHiPortable; cinterop / compiler-builtin high-multiply is
// deliberately not used here -- JVM is the only target that drops to a
// platform op.
actual fun umulHi_64_64x64(a: Long, b: Long): Long {
    return umulHiPortable(a, b)
}
