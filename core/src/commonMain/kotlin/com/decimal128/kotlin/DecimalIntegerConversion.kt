// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

// Conversion to a 64-bit integer (IEEE 754 convertToInteger family).
//
// Three separable concerns, kept distinct — and, unlike the old model, with no
// *silent* conversion (WrapperLayer.md §4.8):
//
//   (a) Range guard — the `Decimal128.fitsInLong` / `fitsInULong` properties
//       (declared in Decimal128.kt): `true` iff the value is finite and within
//       the closed integer range under *any* rounding direction
//       (rounding-independent, so a later conversion cannot overflow).
//   (b) Fallible-exact value conversion — `toLongExact()` / `toLongOrNull()`
//       (and the unsigned `toULongExact()` / `toULongOrNull()`): yields the
//       integer only when the value is an exact integer in range, else it fails
//       (throw, or `null`). There is no saturating or clamping form; a fraction
//       or an out-of-range magnitude is a hard failure, not a clamp.
//   (c) Directed / flag-tracking conversion — the receiver forms below. A
//       `Rounding` discards the fraction in its direction with no flags; a
//       `DecimalContext` rounds by its `rounding` and raises `invalidOperation`
//       (and optionally `inexact`) into the context. These retain the IEEE
//       model — an unspecified sentinel on the invalid path — observable because
//       a context sink is present. The no-flag `Rounding` form has no sink, so
//       guard it with `fitsInLong` first. See WrapperLayer.md §11.

// MARK: - Fallible-exact value conversion (honest; no silent conversion)

/**
 * Converts the value to `Long` only when it is an *exact integer* in range, returning `null`
 * otherwise. A fractional part, NaN, infinity, or out-of-range magnitude all yield `null` -- there
 * is no truncation or clamping. To round a fraction, use a directed `Rounding`/`DecimalContext`
 * form; to test range only, use `fitsInLong`.
 */
fun Decimal128.toLongOrNull(): Long? {
    // Integrality: x equals its own truncation. False for any fraction and for
    // NaN; infinity passes here but is rejected by the range guard.
    if (!d128_isEqual(this, d128_roundToIntegralTowardZero(this))) {
        return null
    }
    if (!d128_fitsInt64(this)) {
        return null
    }
    // Integral and in range → toward-zero extraction is exact.
    return d128_toInt64TowardZero_ctxnull(this, null)
}

/**
 * Converts to [Long] only when this value is an *exact integer* in range,
 * throwing [ArithmeticException] otherwise (fraction, NaN, infinity, or
 * out-of-range). The fused check-and-convert companion is [toLongOrNull].
 */
fun Decimal128.toLongExact(): Long =
    toLongOrNull() ?: throw ArithmeticException("Decimal128 value is not an exact Long: $this")

/**
 * Converts the value to `ULong` only when it is an *exact integer* in range, returning `null`
 * otherwise. A fractional part, negative nonzero value, NaN, infinity, or out-of-range magnitude
 * all yield `null` -- no truncation or clamping. `-0` converts to `0`. To test range only, use
 * `fitsInULong`.
 */
fun Decimal128.toULongOrNull(): ULong? {
    if (!d128_isEqual(this, d128_roundToIntegralTowardZero(this))) {
        return null
    }
    if (!d128_fitsUInt64(this)) {
        return null
    }
    // The core returns the unsigned bit pattern in a Long; reinterpret it.
    return d128_toUInt64TowardZero_ctxnull(this, null).toULong()
}

/**
 * Converts to [ULong] only when this value is an *exact integer* in range,
 * throwing [ArithmeticException] otherwise (fraction, negative, NaN, infinity,
 * or out-of-range). The fused check-and-convert companion is [toULongOrNull].
 */
fun Decimal128.toULongExact(): ULong =
    toULongOrNull() ?: throw ArithmeticException("Decimal128 value is not an exact ULong: $this")

// MARK: - Conversion on the rounding direction (modifier-as-receiver)

/**
 * Converts [x] to [Long], discarding any fraction in this direction, with no flag
 * tracking. A NaN/infinite/out-of-range operand returns an unspecified sentinel.
 */
fun Rounding.toInt64(x: Decimal128): Long = when (this) {
    Rounding.TIES_TO_EVEN -> d128_toInt64TiesToEven_ctxnull(x, null)
    Rounding.TIES_TO_AWAY -> d128_toInt64TiesToAway_ctxnull(x, null)
    Rounding.TOWARD_ZERO -> d128_toInt64TowardZero_ctxnull(x, null)
    Rounding.TOWARD_POSITIVE -> d128_toInt64TowardPositive_ctxnull(x, null)
    Rounding.TOWARD_NEGATIVE -> d128_toInt64TowardNegative_ctxnull(x, null)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toInt64_rnd_ctxnull(x, code, null)
}

/**
 * Like [toInt64], but the signaling form (IEEE convertToIntegerExact). Without a
 * context there is no sink, so the `inexact` signal is dropped; use
 * `context.toInt64SignalingInexact(x)` to capture it.
 */
fun Rounding.toInt64SignalingInexact(x: Decimal128): Long = when (this) {
    Rounding.TIES_TO_EVEN -> d128_toInt64TiesToEvenSignalInexact_ctxnull(x, null)
    Rounding.TIES_TO_AWAY -> d128_toInt64TiesToAwaySignalInexact_ctxnull(x, null)
    Rounding.TOWARD_ZERO -> d128_toInt64TowardZeroSignalInexact_ctxnull(x, null)
    Rounding.TOWARD_POSITIVE -> d128_toInt64TowardPositiveSignalInexact_ctxnull(x, null)
    Rounding.TOWARD_NEGATIVE -> d128_toInt64TowardNegativeSignalInexact_ctxnull(x, null)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toInt64SignalInexact_rnd_ctxnull(x, code, null)
}

// MARK: - Conversion on the context (modifier-as-receiver, flag-tracking)

/**
 * Converts `x` to `Long`, discarding any fraction by this context's `rounding`. Raises
 * `INVALID_OPERATION` into the context for a NaN/infinite/out-of-range operand; does not raise
 * `INEXACT` for a discarded fraction -- use `toInt64SignalingInexact` for that.
 */
fun DecimalContext.toInt64(x: Decimal128): Long = when (rounding) {
    Rounding.TIES_TO_EVEN -> d128_toInt64TiesToEven_ctxnull(x, core)
    Rounding.TIES_TO_AWAY -> d128_toInt64TiesToAway_ctxnull(x, core)
    Rounding.TOWARD_ZERO -> d128_toInt64TowardZero_ctxnull(x, core)
    Rounding.TOWARD_POSITIVE -> d128_toInt64TowardPositive_ctxnull(x, core)
    Rounding.TOWARD_NEGATIVE -> d128_toInt64TowardNegative_ctxnull(x, core)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toInt64_rnd_ctxnull(x, rounding.code, core)
}

/**
 * Like [toInt64], but additionally raises `inexact` into the context when a
 * fractional part is discarded (IEEE convertToIntegerExact).
 */
fun DecimalContext.toInt64SignalingInexact(x: Decimal128): Long = when (rounding) {
    Rounding.TIES_TO_EVEN -> d128_toInt64TiesToEvenSignalInexact_ctxnull(x, core)
    Rounding.TIES_TO_AWAY -> d128_toInt64TiesToAwaySignalInexact_ctxnull(x, core)
    Rounding.TOWARD_ZERO -> d128_toInt64TowardZeroSignalInexact_ctxnull(x, core)
    Rounding.TOWARD_POSITIVE -> d128_toInt64TowardPositiveSignalInexact_ctxnull(x, core)
    Rounding.TOWARD_NEGATIVE -> d128_toInt64TowardNegativeSignalInexact_ctxnull(x, core)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toInt64SignalInexact_rnd_ctxnull(x, rounding.code, core)
}

// MARK: - Unsigned conversion on the rounding direction (modifier-as-receiver)
//
// The unsigned counterparts of `toInt64` / `toInt64SignalingInexact`. The core
// returns the UNSIGNED bit pattern in a `Long`; reinterpret it as [ULong] (like
// `toULongExact` / `toULongOrNull`). A NaN/infinite/negative/out-of-range
// operand converts to `0` (with `invalidOperation` on the context forms).

/**
 * Converts `x` to `ULong`, discarding any fraction in this direction, with no flag tracking. A
 * NaN/infinite/negative/out-of-range operand returns an unspecified sentinel (`0`); guard with
 * `x.fitsInULong` if that matters.
 */
fun Rounding.toUInt64(x: Decimal128): ULong = when (this) {
    Rounding.TIES_TO_EVEN -> d128_toUInt64TiesToEven_ctxnull(x, null)
    Rounding.TIES_TO_AWAY -> d128_toUInt64TiesToAway_ctxnull(x, null)
    Rounding.TOWARD_ZERO -> d128_toUInt64TowardZero_ctxnull(x, null)
    Rounding.TOWARD_POSITIVE -> d128_toUInt64TowardPositive_ctxnull(x, null)
    Rounding.TOWARD_NEGATIVE -> d128_toUInt64TowardNegative_ctxnull(x, null)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toUInt64_rnd_ctxnull(x, code, null)
}.toULong()

/**
 * Like [toUInt64], but the signaling form (IEEE convertToIntegerExact). Without a
 * context there is no sink, so the `inexact` signal is dropped; use
 * `context.toUInt64SignalingInexact(x)` to capture it.
 */
fun Rounding.toUInt64SignalingInexact(x: Decimal128): ULong = when (this) {
    Rounding.TIES_TO_EVEN -> d128_toUInt64TiesToEvenSignalInexact_ctxnull(x, null)
    Rounding.TIES_TO_AWAY -> d128_toUInt64TiesToAwaySignalInexact_ctxnull(x, null)
    Rounding.TOWARD_ZERO -> d128_toUInt64TowardZeroSignalInexact_ctxnull(x, null)
    Rounding.TOWARD_POSITIVE -> d128_toUInt64TowardPositiveSignalInexact_ctxnull(x, null)
    Rounding.TOWARD_NEGATIVE -> d128_toUInt64TowardNegativeSignalInexact_ctxnull(x, null)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toUInt64SignalInexact_rnd_ctxnull(x, code, null)
}.toULong()

// MARK: - Unsigned conversion on the context (modifier-as-receiver, flag-tracking)

/**
 * Converts `x` to `ULong`, discarding any fraction by this context's `rounding`. Raises
 * `INVALID_OPERATION` into the context for a NaN/infinite/negative/out-of-range operand; does not
 * raise `INEXACT` for a discarded fraction -- use `toUInt64SignalingInexact` for that.
 */
fun DecimalContext.toUInt64(x: Decimal128): ULong = when (rounding) {
    Rounding.TIES_TO_EVEN -> d128_toUInt64TiesToEven_ctxnull(x, core)
    Rounding.TIES_TO_AWAY -> d128_toUInt64TiesToAway_ctxnull(x, core)
    Rounding.TOWARD_ZERO -> d128_toUInt64TowardZero_ctxnull(x, core)
    Rounding.TOWARD_POSITIVE -> d128_toUInt64TowardPositive_ctxnull(x, core)
    Rounding.TOWARD_NEGATIVE -> d128_toUInt64TowardNegative_ctxnull(x, core)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toUInt64_rnd_ctxnull(x, rounding.code, core)
}.toULong()

/**
 * Like [toUInt64], but additionally raises `inexact` into the context when a
 * fractional part is discarded (IEEE convertToIntegerExact).
 */
fun DecimalContext.toUInt64SignalingInexact(x: Decimal128): ULong = when (rounding) {
    Rounding.TIES_TO_EVEN -> d128_toUInt64TiesToEvenSignalInexact_ctxnull(x, core)
    Rounding.TIES_TO_AWAY -> d128_toUInt64TiesToAwaySignalInexact_ctxnull(x, core)
    Rounding.TOWARD_ZERO -> d128_toUInt64TowardZeroSignalInexact_ctxnull(x, core)
    Rounding.TOWARD_POSITIVE -> d128_toUInt64TowardPositiveSignalInexact_ctxnull(x, core)
    Rounding.TOWARD_NEGATIVE -> d128_toUInt64TowardNegativeSignalInexact_ctxnull(x, core)
    Rounding.AWAY_FROM_ZERO, Rounding.ROUND_05_UP, Rounding.UNNECESSARY -> d128_toUInt64SignalInexact_rnd_ctxnull(x, rounding.code, core)
}.toULong()
