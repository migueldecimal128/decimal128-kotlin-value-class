// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// The five IEEE 754-2019 exceptions that may be signaled by decimal floating-point
// operations. Each one's value is a fixed bit position in the Flags word. The values
// are part of the on-the-wire flag encoding (CrossPlatformArchitecture.md Section 6.4);
// do not reorder.
//
// In Kotlin: the enum maps to an Int holder (CrossPlatformArchitecture.md Section 6.3).
// The values are currency passed as bare Ints across the cores, so they carry the
// EXC754_ tag (cf. RESIDUE_, CMP754_).

package com.decimal128.kotlin.internal.core

internal object Exception754 {

    const val EXC754_INVALID_OPERATION = 0
    const val EXC754_DIVISION_BY_ZERO = 1
    const val EXC754_OVERFLOW = 2
    const val EXC754_UNDERFLOW = 3
    const val EXC754_INEXACT = 4

    // The bit mask for this exception within an Int64 flag word.
    fun exc754Mask(exception: Int): Long {
        return 1L shl exception
    }
}
