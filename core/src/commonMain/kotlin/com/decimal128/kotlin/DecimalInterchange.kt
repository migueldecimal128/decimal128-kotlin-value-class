// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.interchange.d128_to_dpd128
import com.decimal128.kotlin.internal.interchange.d128_to_bid128
import com.decimal128.kotlin.internal.interchange.d128_from_dpd128
import com.decimal128.kotlin.internal.interchange.d128_from_dpd64
import com.decimal128.kotlin.internal.interchange.d128_from_bid128
import com.decimal128.kotlin.internal.interchange.d128_from_bid64
import com.decimal128.kotlin.internal.core.*
import com.decimal128.kotlin.internal.primitive.U128

// IEEE 754-2019 interchange encodings. Kotlin has no native 128-bit unsigned
// integer, so each 128-bit pattern is passed as a high/low `Long` pair (the raw
// bits, sign bit included) — the wrapper's chosen representation (WrapperLayer.md
// §4.7, §5.1). The core `U128` is constructed/read only inside these bodies; it
// never appears in a public signature.
//
// Two encodings are standardized:
//   - BID (Binary Integer Decimal): the significand is a binary integer.
//     Intel's `libbid` and its test vectors use this form.
//   - DPD (Densely Packed Decimal): the significand is packed decimal declets.
//     IBM/Cowlishaw `decNumber` and the dectest vectors use this form.
//
// Both round-trip losslessly with the internal representation, including the
// cohort (exponent) and NaN payloads — pure re-encodings, never rounding or
// signaling. The core stores `U128` as two signed `Long` dwords, dw0 least
// significant, so `lo64 → dw0`, `hi64 → dw1`. The encode side fills a
// caller-supplied `LongArray` (out[0] = high, out[1] = low) so the encoding —
// notably the DPD declet packing — runs once per call, not once per word, with
// no per-call allocation.

// MARK: - BID (Binary Integer Decimal)

/** Decodes a value from its BID128 interchange encoding (128-bit IEEE 754). */
fun Decimal128.Companion.fromBid128(hi64: Long, lo64: Long): Decimal128 =
    d128_from_bid128(U128(lo64, hi64))

/** This value's BID128 interchange encoding (128-bit IEEE 754). */
fun Decimal128.toBid128(out: LongArray) {
    val u = d128_to_bid128(this)
    out[0] = u.dw1
    out[1] = u.dw0
}

/**
 * Decodes a value from its BID64 interchange encoding (64-bit IEEE 754 decimal64). Every decimal64
 * value is a subset of decimal128, so this widening decode is exact -- never rounding or signaling.
 */
fun Decimal128.Companion.fromBid64(bid64: Long): Decimal128 =
    d128_from_bid64(bid64)

// MARK: - DPD (Densely Packed Decimal)

/** Decodes a value from its DPD128 interchange encoding (128-bit IEEE 754). */
fun Decimal128.Companion.fromDpd128(hi64: Long, lo64: Long): Decimal128 =
    d128_from_dpd128(U128(lo64, hi64))

/** This value's DPD128 interchange encoding (128-bit IEEE 754). */
fun Decimal128.toDpd128(out: LongArray) {
    val u = d128_to_dpd128(this)
    out[0] = u.dw1
    out[1] = u.dw0
}

/**
 * Decodes a value from its DPD64 interchange encoding (64-bit IEEE 754 decimal64). Every decimal64
 * value is a subset of decimal128, so this widening decode is exact -- never rounding or signaling.
 */
fun Decimal128.Companion.fromDpd64(dpd64: Long): Decimal128 =
    d128_from_dpd64(dpd64)
