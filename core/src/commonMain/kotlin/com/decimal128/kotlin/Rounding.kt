// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

/**
 * A rounding direction for inexact results: the five IEEE 754-2019 directions, two from the
 * General Decimal Arithmetic Specification (GDAS), round-up ([AWAY_FROM_ZERO]) and round-05up
 * ([ROUND_05_UP]), and [UNNECESSARY], which asserts that no rounding is needed.
 *
 * The wrapper face of the core's `Round` codes (CrossPlatformArchitecture.md Section 6.4); the raw
 * values mirror the core ordering exactly.
 */
enum class Rounding(
    /** The core rounding code this direction maps to (0-7). */
    val code: Int,
) {
    /** Round to nearest, ties to even. */
    TIES_TO_EVEN(ROUND_TIES_TO_EVEN),
    /** Round to nearest, ties away from zero. */
    TIES_TO_AWAY(ROUND_TIES_TO_AWAY),
    /** Round toward zero (truncate). */
    TOWARD_ZERO(ROUND_TOWARD_ZERO),
    /** Round toward positive infinity (ceiling). */
    TOWARD_POSITIVE(ROUND_TOWARD_POSITIVE),
    /** Round toward negative infinity (floor). */
    TOWARD_NEGATIVE(ROUND_TOWARD_NEGATIVE),
    /** Round away from zero whenever any discarded digit is nonzero (GDAS round-up). */
    AWAY_FROM_ZERO(com.decimal128.kotlin.internal.core.ROUND_AWAY_FROM_ZERO),
    /**
     * Round away from zero only when the kept last digit is 0 or 5, otherwise truncate (GDAS
     * round-05up). Rounding at a longer precision this way and then rounding again to a shorter
     * one gives the same result as rounding once, without double rounding.
     */
    ROUND_05_UP(com.decimal128.kotlin.internal.core.ROUND_05_UP),
    /**
     * Assert that the result is exact: an operation whose result would need rounding throws
     * [ArithmeticException] ("Rounding necessary") instead, as with
     * `java.math.RoundingMode.UNNECESSARY`. Overflow needs rounding, so it throws too; an exact
     * subnormal result does not. Conversions to integers throw on a fractional input and, as in
     * every direction, return the invalid sentinel for an integral value out of range.
     */
    UNNECESSARY(com.decimal128.kotlin.internal.core.ROUND_UNNECESSARY),
}

// MARK: - Arithmetic on the rounding direction (modifier-as-receiver)
//
// The rounding direction is the receiver; the operands are parameters. Each
// rounds in this direction and raises no flags (the no-flag counterpart of the
// `DecimalContext` arithmetic). See WrapperLayer.md §11. The `_ctx` forms that
// *also* track flags live on `DecimalContext`; the bare ties-to-even forms and
// the operators stay on `Decimal128`.

/** `a + b`, rounded in this direction. */
fun Rounding.add(a: Decimal128, b: Decimal128): Decimal128 =
    d128_add_rnd(a, b, code)

/** `a - b`, rounded in this direction. */
fun Rounding.subtract(a: Decimal128, b: Decimal128): Decimal128 =
    d128_subtract_rnd(a, b, code)

/** `a * b`, rounded in this direction. */
fun Rounding.multiply(a: Decimal128, b: Decimal128): Decimal128 =
    d128_multiply_rnd(a, b, code)

/** `a / b`, rounded in this direction. */
fun Rounding.divide(a: Decimal128, b: Decimal128): Decimal128 =
    d128_divide_rnd(a, b, code)

/**
 * `x` re-expressed to share `other`'s quantum (IEEE `quantize`), rounding the coefficient in this
 * direction. Quiet -- raises no flags.
 */
fun Rounding.quantized(x: Decimal128, to: Decimal128): Decimal128 =
    d128_quantize_rnd(x, to, code)
