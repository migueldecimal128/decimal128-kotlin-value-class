// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The three internal assertion contracts (CrossPlatformArchitecture.md Section 9),
// identical in behavior across every port and spelled in each language's idiom:
//   - verify -- compile-gated state assertion (Section 9.1): checked only in a verify
//     build, compiled to nothing otherwise.
//   - demand -- production runtime guard (Section 9.2): always evaluated; routes
//     through impossible on failure.
//   - impossible -- unconditional abort for unreachable code (Section 9.3); it does
//     not return.
// The empty string "" is the legal way to omit a message (the regime prohibits
// defaulting it).
//
// In Kotlin: verify is an inline function taking a () -> Boolean block, gated on a const
// boolean so the compiler folds it away when disabled; impossible returns Nothing
// (Kotlin's spelling of Swift's Never).

const val VERIFY_ENABLED: Boolean = true

// Compile-gated state assertion (CrossPlatformArchitecture.md Section 9.1):
// the condition is evaluated and checked only in a verify build; otherwise
// this is a no-op and the condition is never evaluated. An empty msg renders
// as "verify failed".
inline fun verify(msg: String, cond: () -> Boolean) {
    if (VERIFY_ENABLED) {
        if (!cond()) {
            impossible(if (msg == "") "verify failed" else msg)
        }
    }
}

// Production runtime guard (CrossPlatformArchitecture.md Section 9.2): always
// evaluated; aborts through impossible when cond is false. Message first,
// condition second. An empty msg renders as "demand failed".
@Suppress("NOTHING_TO_INLINE")
inline fun demand(msg: String, cond: Boolean) {
    if (!cond) {
        impossible(if (msg == "") "demand failed" else msg)
    }
}

// Unconditional abort marking unreachable code (CrossPlatformArchitecture.md
// Section 9.3); never returns.
fun impossible(msg: String): Nothing {
    throw IllegalStateException(if (msg == "") "impossible" else msg)
}
