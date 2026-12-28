// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

// Rounding-to-integral, neighbors, and quantum operations. Bare (quiet,
// ties-to-even) forms and the quantum predicates stay on `Decimal128`; the
// directed round-to-integral lives on `Rounding`, and the flag-tracking forms
// live on `DecimalContext` (modifier-as-receiver, WrapperLayer.md §11).

// MARK: - Round to integral (bare)

/**
 * This value rounded to an integral (no fractional digits), ties-to-even, quiet -- raises no flags.
 * For a different direction use a `Rounding` value's `roundToIntegral`; for flag tracking use
 * `DecimalContext.roundToIntegral`.
 */
fun Decimal128.round(): Decimal128 =
    // Unlike `Double.roundToLong` (ties away from zero), the decimal default is
    // ties-to-even, matching IEEE 754 decimal.
    d128_roundToIntegral_rnd(this, Rounding.TIES_TO_EVEN.code)

// MARK: - Adjacent values

/** The least representable value greater than this one (IEEE `nextUp`). */
fun Decimal128.nextUp(): Decimal128 =
    d128_nextUp_ctxnull(this, null)

/** The greatest representable value less than this one (IEEE `nextDown`). */
fun Decimal128.nextDown(): Decimal128 =
    d128_nextDown_ctxnull(this, null)

// MARK: - Scale by a power of ten (bare)

/**
 * This value multiplied by `10^n` by adjusting the exponent (IEEE `scaleB`), without changing the
 * coefficient when it stays in range.
 */
fun Decimal128.scaleB(byPowerOf10: Int): Decimal128 =
    d128_scaleB_ctxnull(this, byPowerOf10, null)

// MARK: - Quantum (bare)

/**
 * This value re-expressed to have the same quantum (exponent) as `other`, rounding the coefficient
 * as needed (IEEE `quantize`).
 */
fun Decimal128.quantized(to: Decimal128): Decimal128 =
    d128_quantize_tte(this, to)

/** `true` if this value and `other` already share the same quantum (exponent). */
fun Decimal128.hasSameQuantum(other: Decimal128): Boolean =
    d128_isSameQuantum(this, other)

/**
 * This value's quantum exponent `q` (its quantum is `1 * 10^q`), with no flag tracking.
 * NaN/infinite operands return an unspecified sentinel; use `DecimalContext.quantumExponent` to
 * capture `INVALID_OPERATION`.
 */
fun Decimal128.quantumExponent(): Int =
    d128_quantumInt_ctxnull(this, null)

// MARK: - Strip trailing zeros (bare)

/**
 * This value with all trailing decimal zeros removed from the coefficient
 * (exponent raised to match), preserving the numeric value (IEEE 754
 * `stripTrailingZeros`). Zeros collapse to canonical `0E+0`.
 */
fun Decimal128.strippingTrailingZeros(): Decimal128 =
    d128_stripTrailingZeros(this, 99)

// MARK: - Round to integral on the rounding direction (modifier-as-receiver)

/**
 * `x` rounded to an integral (no fractional digits) in this direction. Quiet -- raises no flags.
 */
fun Rounding.roundToIntegral(x: Decimal128): Decimal128 =
    d128_roundToIntegral_rnd(x, code)

// MARK: - Context-receiver rounding / quantum operations (modifier-as-receiver)

/**
 * `x` rounded to an integral by this context's direction, recording `INEXACT` into the context if
 * rounding discarded a fraction.
 */
fun DecimalContext.roundToIntegral(x: Decimal128): Decimal128 =
    d128_roundToIntegralSignalInexact(x, core)

/** `x` multiplied by `10^n` (IEEE `scaleB`), flag-tracked through this context. */
fun DecimalContext.scaleB(x: Decimal128, byPowerOf10: Int): Decimal128 =
    d128_scaleB_ctxnull(x, byPowerOf10, core)

/**
 * `x` re-expressed to share `other`'s quantum (IEEE `quantize`), flag-tracked through this context.
 */
fun DecimalContext.quantized(x: Decimal128, to: Decimal128): Decimal128 =
    d128_quantize_ctx(x, to, core)

/**
 * `x`'s quantum exponent `q` (its quantum is `1 * 10^q`). NaN/infinite operands raise
 * `INVALID_OPERATION` into this context and return an unspecified sentinel.
 */
fun DecimalContext.quantumExponent(x: Decimal128): Int =
    d128_quantumInt_ctxnull(x, core)

/**
 * [x] with trailing zeros stripped (IEEE `stripTrailingZeros`), flag-tracked
 * through this context.
 */
fun DecimalContext.strippingTrailingZeros(x: Decimal128): Decimal128 =
    d128_stripTrailingZeros_ctx(x, 99, core)
