// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// wasmJs tier-0 actual: the portable software decomposition. Every non-JVM
// target uses umulHiPortable; cinterop / compiler-builtin high-multiply is
// deliberately not used -- JVM is the only target that drops to a platform op
// (D43). Kotlin/Wasm has no widening 64x64->128 multiply instruction.
actual fun umulHi_64_64x64(a: Long, b: Long): Long {
    return umulHiPortable(a, b)
}
