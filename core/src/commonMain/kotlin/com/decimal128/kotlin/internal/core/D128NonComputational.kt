// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

// IEEE 754-2019 Section 5.5.1 non-computational sign operations: negate, abs, copy and
// copySign. Pure bit manipulation of the sign bit; no rounding, no flags.

internal fun d128_negate(x: Decimal128): Decimal128 {
    return Decimal128(x.ubdLo64, x.ubdHi64 xor (1L shl 49))
}

internal fun d128_negate(x: Decimal128, performNegation: Boolean): Decimal128 {
    return Decimal128(x.ubdLo64, x.ubdHi64 xor ((if (performNegation) 1L else 0L) shl 49))
}

internal fun d128_abs(x: Decimal128): Decimal128 {
    return Decimal128(x.ubdLo64, x.ubdHi64 and (1L shl 49).inv())
}

internal fun d128_copy(x: Decimal128): Decimal128 {
    return x
}

internal fun d128_copySign(x: Decimal128, signDonor: Decimal128): Decimal128 {
    // Transplant the donor's sign bit (dfd bit 113 = dw1 bit 49).
    val signBit = 1L shl 49
    return Decimal128(x.ubdLo64, (x.ubdHi64 and signBit.inv()) or (signDonor.ubdHi64 and signBit))
}
