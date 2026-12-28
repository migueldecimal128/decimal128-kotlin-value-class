// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

// IEEE min/max, finer classification, and sign composition. (The total-ordering
// comparisons live in DecimalComparison.kt.)

// MARK: - Classification (finer-grained)

/** `true` if this value is finite, nonzero, and not subnormal. */
val Decimal128.isNormal: Boolean get() = d128_isNormal(this)

/** `true` if this value is finite, nonzero, and below the normal range (reduced precision). */
val Decimal128.isSubnormal: Boolean get() = d128_isSubnormal(this)

/**
 * `true` if this value is in canonical encoding (always `true` for the library's
 * internal representation).
 */
val Decimal128.isCanonical: Boolean get() = d128_isCanonical(this)

// MARK: - Sign composition

/** A value with the magnitude of `this` and the sign of `sign` (IEEE `copySign`). */
fun Decimal128.withSign(sign: Decimal128): Decimal128 =
    d128_copySign(this, sign)

// MARK: - IEEE minimum / maximum (NaN-propagating)
//
// The IEEE 754-2019 `minimum`/`maximum` operations: if either operand is NaN the
// result is NaN.

/** The lesser of [x] and [y]; NaN if either is NaN. */
fun Decimal128.Companion.minimum(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimum(x, y)

/** The greater of [x] and [y]; NaN if either is NaN. */
fun Decimal128.Companion.maximum(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximum(x, y)

/** The operand with the lesser magnitude (NaN if either is NaN). */
fun Decimal128.Companion.minimumMagnitude(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimumMagnitude(x, y)

/** The operand with the greater magnitude (NaN if either is NaN). */
fun Decimal128.Companion.maximumMagnitude(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximumMagnitude(x, y)

// MARK: - IEEE minimumNumber / maximumNumber (NaN-ignoring)
//
// The GDAS / IEEE 754-2019 "Number" forms: if exactly one operand is NaN the
// *other* (the number) is returned; a signaling NaN still raises
// `invalidOperation` — pass a [DecimalContext] to capture it.

/** The lesser of [x] and [y], ignoring a single NaN operand. */
fun Decimal128.Companion.minimumNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimumNumber(x, y)

/** The greater of [x] and [y], ignoring a single NaN operand. */
fun Decimal128.Companion.maximumNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximumNumber(x, y)

/** The lesser-magnitude operand, ignoring a single NaN operand. */
fun Decimal128.Companion.minimumMagnitudeNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimumMagnitudeNumber(x, y)

/** The greater-magnitude operand, ignoring a single NaN operand. */
fun Decimal128.Companion.maximumMagnitudeNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximumMagnitudeNumber(x, y)

// MARK: - Context-receiver minimumNumber / maximumNumber (NaN-ignoring)
//
// The flag-tracking forms of the NaN-ignoring "Number" selections: a signaling
// NaN operand raises `invalidOperation` into the context. The NaN-propagating
// `minimum`/`maximum` family has matching flag-tracking context forms below
// (see the next MARK): they signal on a signaling NaN identically to these
// "Number" forms — the two families differ only in QUIET-NaN handling.
// See WrapperLayer.md §11.

/** The lesser of [x] and [y], ignoring a single NaN operand; flag-tracked. */
fun DecimalContext.minimumNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimumNumber_ctx(x, y, core)

/** The greater of [x] and [y], ignoring a single NaN operand; flag-tracked. */
fun DecimalContext.maximumNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximumNumber_ctx(x, y, core)

/** The lesser-magnitude operand, ignoring a single NaN operand; flag-tracked. */
fun DecimalContext.minimumMagnitudeNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimumMagnitudeNumber_ctx(x, y, core)

/** The greater-magnitude operand, ignoring a single NaN operand; flag-tracked. */
fun DecimalContext.maximumMagnitudeNumber(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximumMagnitudeNumber_ctx(x, y, core)

// MARK: - Context-receiver minimum / maximum (NaN-propagating)
//
// The flag-tracking forms of the NaN-propagating selections: if either operand
// is a quiet NaN the result is NaN, and a signaling NaN operand additionally
// raises `invalidOperation` into the context (returning a quieted NaN) — the
// signalling behaviour is identical to the "Number" forms above; the families
// differ only in QUIET-NaN handling. See WrapperLayer.md §11.

/**
 * The lesser of `x` and `y`; NaN if either is NaN. Flag-tracked (a signaling NaN raises
 * `INVALID_OPERATION`).
 */
fun DecimalContext.minimum(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimum_ctx(x, y, core)

/** The greater of `x` and `y`; NaN if either is NaN. Flag-tracked. */
fun DecimalContext.maximum(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximum_ctx(x, y, core)

/** The lesser-magnitude operand; NaN if either is NaN. Flag-tracked. */
fun DecimalContext.minimumMagnitude(x: Decimal128, y: Decimal128): Decimal128 =
    d128_minimumMagnitude_ctx(x, y, core)

/** The greater-magnitude operand; NaN if either is NaN. Flag-tracked. */
fun DecimalContext.maximumMagnitude(x: Decimal128, y: Decimal128): Decimal128 =
    d128_maximumMagnitude_ctx(x, y, core)
