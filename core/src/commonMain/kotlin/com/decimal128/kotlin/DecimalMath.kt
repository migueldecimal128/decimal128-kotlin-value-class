// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.math.d128_exp_tte
import com.decimal128.kotlin.internal.math.d128_exp10_ctx
import com.decimal128.kotlin.internal.math.d128_exp10_tte
import com.decimal128.kotlin.internal.math.d128_log_ctx
import com.decimal128.kotlin.internal.math.d128_log_tte
import com.decimal128.kotlin.internal.math.d128_log10_ctx
import com.decimal128.kotlin.internal.math.d128_logp1_ctx
import com.decimal128.kotlin.internal.math.d128_logp1_rnd
import com.decimal128.kotlin.internal.math.d128_logp1_tte
import com.decimal128.kotlin.internal.math.d128_log2p1_ctx
import com.decimal128.kotlin.internal.math.d128_log2p1_rnd
import com.decimal128.kotlin.internal.math.d128_log2p1_tte
import com.decimal128.kotlin.internal.math.d128_log10p1_ctx
import com.decimal128.kotlin.internal.math.d128_log10p1_rnd
import com.decimal128.kotlin.internal.math.d128_log10p1_tte
import com.decimal128.kotlin.internal.math.d128_expm1_ctx
import com.decimal128.kotlin.internal.math.d128_expm1_rnd
import com.decimal128.kotlin.internal.math.d128_expm1_tte
import com.decimal128.kotlin.internal.math.d128_exp10m1_ctx
import com.decimal128.kotlin.internal.math.d128_exp10m1_rnd
import com.decimal128.kotlin.internal.math.d128_exp10m1_tte
import com.decimal128.kotlin.internal.math.d128_log10_tte
import com.decimal128.kotlin.internal.math.d128_pow_ctx
import com.decimal128.kotlin.internal.math.d128_pow_tte
import com.decimal128.kotlin.internal.math.d128_pown_ctx
import com.decimal128.kotlin.internal.math.d128_pown_tte
import com.decimal128.kotlin.internal.math.d128_rootn_ctx
import com.decimal128.kotlin.internal.math.d128_rootn_tte
import com.decimal128.kotlin.internal.math.d128_exp_ctx
import com.decimal128.kotlin.internal.math.d128_compound_tte
import com.decimal128.kotlin.internal.math.d128_compound_ctx
import com.decimal128.kotlin.internal.math.d128_exp_rnd
import com.decimal128.kotlin.internal.math.d128_exp10_rnd
import com.decimal128.kotlin.internal.math.d128_log_rnd
import com.decimal128.kotlin.internal.math.d128_log10_rnd
import com.decimal128.kotlin.internal.math.d128_pow_rnd
import com.decimal128.kotlin.internal.math.d128_pown_rnd
import com.decimal128.kotlin.internal.math.d128_rootn_rnd
import com.decimal128.kotlin.internal.math.d128_compound_rnd
import com.decimal128.kotlin.internal.math.d128_exp2_ctx
import com.decimal128.kotlin.internal.math.d128_exp2_rnd
import com.decimal128.kotlin.internal.math.d128_exp2_tte
import com.decimal128.kotlin.internal.math.d128_exp2m1_ctx
import com.decimal128.kotlin.internal.math.d128_exp2m1_rnd
import com.decimal128.kotlin.internal.math.d128_exp2m1_tte
import com.decimal128.kotlin.internal.math.d128_sinh_ctx
import com.decimal128.kotlin.internal.math.d128_sinh_rnd
import com.decimal128.kotlin.internal.math.d128_sinh_tte
import com.decimal128.kotlin.internal.math.d128_cosh_ctx
import com.decimal128.kotlin.internal.math.d128_cosh_rnd
import com.decimal128.kotlin.internal.math.d128_cosh_tte
import com.decimal128.kotlin.internal.math.d128_tanh_ctx
import com.decimal128.kotlin.internal.math.d128_tanh_rnd
import com.decimal128.kotlin.internal.math.d128_tanh_tte
import com.decimal128.kotlin.internal.math.d128_asinh_ctx
import com.decimal128.kotlin.internal.math.d128_asinh_rnd
import com.decimal128.kotlin.internal.math.d128_asinh_tte
import com.decimal128.kotlin.internal.math.d128_acosh_ctx
import com.decimal128.kotlin.internal.math.d128_acosh_rnd
import com.decimal128.kotlin.internal.math.d128_acosh_tte
import com.decimal128.kotlin.internal.math.d128_atanh_ctx
import com.decimal128.kotlin.internal.math.d128_atanh_rnd
import com.decimal128.kotlin.internal.math.d128_atanh_tte
import com.decimal128.kotlin.internal.math.d128_hypot_ctx
import com.decimal128.kotlin.internal.math.d128_hypot_rnd
import com.decimal128.kotlin.internal.math.d128_hypot_tte
import com.decimal128.kotlin.internal.math.d128_log2_ctx
import com.decimal128.kotlin.internal.math.d128_log2_rnd
import com.decimal128.kotlin.internal.math.d128_log2_tte
import com.decimal128.kotlin.internal.math.d128_powr_ctx
import com.decimal128.kotlin.internal.math.d128_powr_rnd
import com.decimal128.kotlin.internal.math.d128_powr_tte
import com.decimal128.kotlin.internal.math.d128_rSqrt_ctx
import com.decimal128.kotlin.internal.math.d128_rSqrt_rnd
import com.decimal128.kotlin.internal.math.d128_rSqrt_tte
import com.decimal128.kotlin.internal.core.*

// Computational operations beyond the four basic operators, at all three rung
// levels: the bare forms (ties-to-even, quiet) stay on `Decimal128`; the
// rounding-direction forms (round in a given direction, no flags) live on
// `Rounding`; and the context forms (round by the context's direction and record
// raised flags) live on `DecimalContext` — the modifier-as-receiver model
// (WrapperLayer.md §11).

// MARK: - Square root (bare)

/** The square root, rounded ties-to-even. */
fun Decimal128.sqrt(): Decimal128 =
    d128_sqrt_tte(this)

/**
 * The reciprocal square root (`1 / sqrt x`), rounded ties-to-even (IEEE 754 `rSqrt`). Correctly
 * rounded in every rounding direction.
 */
fun Decimal128.rSqrt(): Decimal128 = d128_rSqrt_tte(this)

/**
 * `sqrt(this^2 + other^2)` without overflow or underflow in between, rounded ties-to-even (IEEE 754
 * `hypot`). Correctly rounded in every rounding direction.
 */
fun Decimal128.hypot(other: Decimal128): Decimal128 = d128_hypot_tte(this, other)

// MARK: - Square (bare)

/** This value squared (`this * this`), rounded ties-to-even. */
fun Decimal128.square(): Decimal128 =
    d128_square_tte(this)

// MARK: - Fused multiply-add (bare, static)

/** `a * b + c` computed with a single rounding (ties-to-even). */
fun Decimal128.Companion.fma(a: Decimal128, b: Decimal128, c: Decimal128): Decimal128 =
    // Static -- matching `Math.fma(a, b, c)`; Kotlin's `kotlin.math` has no receiver
    // fused-multiply-add form.
    d128_fma_tte(a, b, c)

// MARK: - Transcendentals (bare)

/**
 * e raised to this value (`e^x`), rounded ties-to-even. Correctly rounded in every rounding
 * direction.
 */
fun Decimal128.exp(): Decimal128 = d128_exp_tte(this)

/**
 * 10 raised to this value (`10^x`), rounded ties-to-even. Correctly rounded in every rounding
 * direction.
 */
fun Decimal128.exp10(): Decimal128 = d128_exp10_tte(this)

/**
 * 2 raised to this value (`2^x`), rounded ties-to-even (IEEE 754 `exp2`). Correctly rounded in
 * every rounding direction.
 */
fun Decimal128.exp2(): Decimal128 = d128_exp2_tte(this)

/**
 * The natural logarithm (`ln x`), rounded ties-to-even. Correctly rounded in every rounding
 * direction.
 */
fun Decimal128.log(): Decimal128 = d128_log_tte(this)

/**
 * The base-10 logarithm (`log10 x`), rounded ties-to-even. Correctly rounded in every rounding
 * direction.
 */
fun Decimal128.log10(): Decimal128 = d128_log10_tte(this)

/**
 * The base-2 logarithm (`log2 x`), rounded ties-to-even (IEEE 754 `log2`). Correctly rounded in
 * every rounding direction.
 */
fun Decimal128.log2(): Decimal128 = d128_log2_tte(this)

/**
 * The natural logarithm of one plus this value (`ln(1 + x)`), accurate for x near 0 where computing
 * `ln` of `1 + x` would lose digits, rounded ties-to-even (IEEE 754 `logp1`). Correctly rounded in
 * every rounding direction.
 */
fun Decimal128.logp1(): Decimal128 = d128_logp1_tte(this)

/**
 * The base-2 logarithm of one plus this value (`log2(1 + x)`), rounded ties-to-even (IEEE 754
 * `log2p1`). Correctly rounded in every rounding direction.
 */
fun Decimal128.log2p1(): Decimal128 = d128_log2p1_tte(this)

/**
 * The base-10 logarithm of one plus this value (`log10(1 + x)`), rounded ties-to-even (IEEE 754
 * `log10p1`). Correctly rounded in every rounding direction.
 */
fun Decimal128.log10p1(): Decimal128 = d128_log10p1_tte(this)

/**
 * `e` raised to this value, minus one (`e^x - 1`), accurate for x near 0 where computing `exp(x) -
 * 1` would cancel, rounded ties-to-even (IEEE 754 `expm1`). Correctly rounded in every rounding
 * direction.
 */
fun Decimal128.expm1(): Decimal128 = d128_expm1_tte(this)

/**
 * 10 raised to this value, minus one (`10^x - 1`), rounded ties-to-even (IEEE 754 `exp10m1`).
 * Correctly rounded in every rounding direction.
 */
fun Decimal128.exp10m1(): Decimal128 = d128_exp10m1_tte(this)

/**
 * 2 raised to this value, minus one (`2^x - 1`), rounded ties-to-even (IEEE 754 `exp2m1`).
 * Correctly rounded in every rounding direction.
 */
fun Decimal128.exp2m1(): Decimal128 = d128_exp2m1_tte(this)

// MARK: - Hyperbolic (bare)

/**
 * The hyperbolic sine of this value, rounded ties-to-even (IEEE 754 `sinh`). Correctly rounded in
 * every rounding direction.
 */
fun Decimal128.sinh(): Decimal128 = d128_sinh_tte(this)

/**
 * The hyperbolic cosine of this value, rounded ties-to-even (IEEE 754 `cosh`). Correctly rounded in
 * every rounding direction.
 */
fun Decimal128.cosh(): Decimal128 = d128_cosh_tte(this)

/**
 * The hyperbolic tangent of this value, rounded ties-to-even (IEEE 754 `tanh`). Correctly rounded
 * in every rounding direction.
 */
fun Decimal128.tanh(): Decimal128 = d128_tanh_tte(this)

/**
 * The inverse hyperbolic sine of this value, rounded ties-to-even (IEEE 754 `asinh`). Correctly
 * rounded in every rounding direction.
 */
fun Decimal128.asinh(): Decimal128 = d128_asinh_tte(this)

/**
 * The inverse hyperbolic cosine of this value, rounded ties-to-even (IEEE 754 `acosh`). Correctly
 * rounded in every rounding direction.
 */
fun Decimal128.acosh(): Decimal128 = d128_acosh_tte(this)

/**
 * The inverse hyperbolic tangent of this value, rounded ties-to-even (IEEE 754 `atanh`). Correctly
 * rounded in every rounding direction.
 */
fun Decimal128.atanh(): Decimal128 = d128_atanh_tte(this)

// MARK: - Power (integer exponent, bare)

/**
 * This value raised to the integer power `n` (`this^n`), rounded ties-to-even (IEEE 754 `pown`).
 * Correctly rounded in every rounding direction.
 */
fun Decimal128.pown(n: Int): Decimal128 = d128_pown_tte(this, n)

/**
 * This value raised to the decimal power `exponent` (`this^exponent`), rounded ties-to-even (IEEE
 * 754 `pow`). A negative base with a non-integer exponent yields NaN (`INVALID_OPERATION`).
 * Correctly rounded in every rounding direction.
 */
fun Decimal128.pow(exponent: Decimal128): Decimal128 = d128_pow_tte(this, exponent)

/**
 * This value raised to the decimal power `exponent` as `exp(exponent * log(this))`, rounded
 * ties-to-even (IEEE 754 `powr`): a negative base yields NaN (`INVALID_OPERATION`), as do `powr(0,
 * 0)`, `powr(inf, 0)` and `powr(1, inf)`. Correctly rounded in every rounding direction.
 */
fun Decimal128.powr(exponent: Decimal128): Decimal128 = d128_powr_tte(this, exponent)

// MARK: - Root (integer degree, bare)

/**
 * The `n`th root of this value (`this^(1/n)`), rounded ties-to-even (IEEE 754 `rootn`). An
 * even-degree root of a negative value yields NaN (`INVALID_OPERATION`); `n` must be non-zero.
 * Correctly rounded in every rounding direction.
 */
fun Decimal128.rootn(n: Int): Decimal128 = d128_rootn_tte(this, n)

// MARK: - Compound (bare)

/**
 * `(1 + this)` raised to the integer power `n` (IEEE 754 `compound`), rounded ties-to-even -- the
 * compound growth of a rate `this` over `n` periods. `this` must be >= -1 (else NaN,
 * `INVALID_OPERATION`).
 */
fun Decimal128.compound(times: Int): Decimal128 = d128_compound_tte(this, times)

// MARK: - Remainder (bare)

/**
 * The truncating remainder of `this / other` -- quotient truncated toward zero (fmod / C `%`
 * semantics).
 */
fun Decimal128.remainderTrunc(dividingBy: Decimal128): Decimal128 =
    // This is the semantics the `%` (`rem`) operator binds to.
    d128_remainderTrunc(this, dividingBy)

/**
 * The IEEE 754 near remainder of `this / other` -- quotient rounded to nearest, ties to even.
 */
fun Decimal128.remainderNear(dividingBy: Decimal128): Decimal128 =
    d128_remainderNear(this, dividingBy)

// MARK: - Integer division (bare)

/**
 * The integer part of `this / other`, truncated toward zero (IEEE 754
 * `divideInteger` / GDAS divide-integer), rounded ties-to-even.
 */
fun Decimal128.integerDivided(dividingBy: Decimal128): Decimal128 =
    d128_divideInteger(this, dividingBy)

// MARK: - logB (bare)

/**
 * The adjusted (scientific) exponent of this value as a `Decimal128` (IEEE 754 `logB`):
 * `floor(log10|this|)` for finite nonzero values, `-inf` for zero, `+inf` for infinity, NaN for
 * NaN.
 */
fun Decimal128.logB(): Decimal128 =
    d128_logB_ctxnull(this, null)

// MARK: - Context-receiver computational operations
//
// The flag-tracking counterparts of the bare functions above: the context is the
// receiver, the operand(s) are parameters, rounding is `this.rounding`, and
// raised flags accumulate into this context. See WrapperLayer.md §11.

/** The square root of [x], rounded and flag-tracked through this context. */
fun DecimalContext.sqrt(x: Decimal128): Decimal128 =
    d128_sqrt_ctx(x, core)

/**
 * `1 / sqrt x` (IEEE 754 `rSqrt`), flag-tracked through this context. Correctly rounded in every
 * rounding direction.
 */
fun DecimalContext.rSqrt(x: Decimal128): Decimal128 = d128_rSqrt_ctx(x, core)

/**
 * `sqrt(x^2 + y^2)` (IEEE 754 `hypot`), flag-tracked through this context. Correctly rounded in
 * every rounding direction.
 */
fun DecimalContext.hypot(x: Decimal128, y: Decimal128): Decimal128 = d128_hypot_ctx(x, y, core)

/** `x^2` (`x * x`), rounded and flag-tracked through this context. */
fun DecimalContext.square(x: Decimal128): Decimal128 =
    d128_square_ctx(x, core)

/**
 * `a * b + c` (fused multiply-add) with a single rounding, flag-tracked through this context.
 * Matches Python `decimal.Context.fma` / GDAS `fusedMultiplyAdd`.
 */
fun DecimalContext.fma(a: Decimal128, b: Decimal128, c: Decimal128): Decimal128 =
    d128_fma_ctx(a, b, c, core)

/**
 * `e^x`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.exp(x: Decimal128): Decimal128 = d128_exp_ctx(x, core)

/**
 * `10^x`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.exp10(x: Decimal128): Decimal128 = d128_exp10_ctx(x, core)

/**
 * `2^x`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.exp2(x: Decimal128): Decimal128 = d128_exp2_ctx(x, core)

/**
 * `ln x`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.log(x: Decimal128): Decimal128 = d128_log_ctx(x, core)

/**
 * `log10 x`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.log10(x: Decimal128): Decimal128 = d128_log10_ctx(x, core)

/**
 * `log2 x`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.log2(x: Decimal128): Decimal128 = d128_log2_ctx(x, core)

/**
 * `ln(1 + x)`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.logp1(x: Decimal128): Decimal128 = d128_logp1_ctx(x, core)

/**
 * `log2(1 + x)`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.log2p1(x: Decimal128): Decimal128 = d128_log2p1_ctx(x, core)

/**
 * `log10(1 + x)`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.log10p1(x: Decimal128): Decimal128 = d128_log10p1_ctx(x, core)

/**
 * `e^x - 1`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.expm1(x: Decimal128): Decimal128 = d128_expm1_ctx(x, core)

/**
 * `10^x - 1`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.exp10m1(x: Decimal128): Decimal128 = d128_exp10m1_ctx(x, core)

/**
 * `2^x - 1`, flag-tracked through this context. Correctly rounded in every rounding direction.
 */
fun DecimalContext.exp2m1(x: Decimal128): Decimal128 = d128_exp2m1_ctx(x, core)

/**
 * The hyperbolic sine `sinh x` (IEEE 754 `sinh`), flag-tracked through this context. Correctly
 * rounded in every rounding direction.
 */
fun DecimalContext.sinh(x: Decimal128): Decimal128 = d128_sinh_ctx(x, core)

/**
 * The hyperbolic cosine `cosh x` (IEEE 754 `cosh`), flag-tracked through this context. Correctly
 * rounded in every rounding direction.
 */
fun DecimalContext.cosh(x: Decimal128): Decimal128 = d128_cosh_ctx(x, core)

/**
 * The hyperbolic tangent `tanh x` (IEEE 754 `tanh`), flag-tracked through this context. Correctly
 * rounded in every rounding direction.
 */
fun DecimalContext.tanh(x: Decimal128): Decimal128 = d128_tanh_ctx(x, core)

/**
 * The inverse hyperbolic sine `asinh x` (IEEE 754 `asinh`), flag-tracked through this context.
 * Correctly rounded in every rounding direction.
 */
fun DecimalContext.asinh(x: Decimal128): Decimal128 = d128_asinh_ctx(x, core)

/**
 * The inverse hyperbolic cosine `acosh x` (IEEE 754 `acosh`), flag-tracked through this context.
 * Correctly rounded in every rounding direction.
 */
fun DecimalContext.acosh(x: Decimal128): Decimal128 = d128_acosh_ctx(x, core)

/**
 * The inverse hyperbolic tangent `atanh x` (IEEE 754 `atanh`), flag-tracked through this context.
 * Correctly rounded in every rounding direction.
 */
fun DecimalContext.atanh(x: Decimal128): Decimal128 = d128_atanh_ctx(x, core)

/**
 * `x^n` for an integer power `n` (IEEE 754 `pown`), flag-tracked. Correctly rounded in every
 * rounding direction.
 */
fun DecimalContext.pown(x: Decimal128, n: Int): Decimal128 = d128_pown_ctx(x, n, core)

/**
 * `x^exponent` for a decimal power `exponent` (IEEE 754 `pow`), flag-tracked. Correctly rounded in
 * every rounding direction.
 */
fun DecimalContext.pow(x: Decimal128, exponent: Decimal128): Decimal128 =
    d128_pow_ctx(x, exponent, core)

/**
 * `x^exponent` as `exp(exponent * log(x))` (IEEE 754 `powr`), flag-tracked. Correctly rounded in
 * every rounding direction.
 */
fun DecimalContext.powr(x: Decimal128, exponent: Decimal128): Decimal128 =
    d128_powr_ctx(x, exponent, core)

/**
 * The `n`th root of `x` (IEEE 754 `rootn`), flag-tracked. Correctly rounded in every rounding
 * direction.
 */
fun DecimalContext.rootn(x: Decimal128, n: Int): Decimal128 = d128_rootn_ctx(x, n, core)

/** `(1 + x)^n` (IEEE 754 `compound`), flag-tracked. */
fun DecimalContext.compound(x: Decimal128, times: Int): Decimal128 =
    d128_compound_ctx(x, times, core)

/**
 * The remainder of `a / b` with the quotient truncated toward zero, flag-tracked
 * (e.g. `invalidOperation` for a zero divisor).
 */
fun DecimalContext.remainderTrunc(a: Decimal128, dividingBy: Decimal128): Decimal128 =
    d128_remainderTrunc_ctx(a, dividingBy, core)

/** The IEEE 754 remainder of `a / b` (quotient to nearest, ties to even), flag-tracked. */
fun DecimalContext.remainderNear(a: Decimal128, dividingBy: Decimal128): Decimal128 =
    d128_remainderNear_ctx(a, dividingBy, core)

/**
 * The integer part of `a / b`, truncated toward zero (IEEE 754 `divideInteger`),
 * flag-tracked.
 */
fun DecimalContext.integerDivided(a: Decimal128, dividingBy: Decimal128): Decimal128 =
    d128_divideInteger_ctx(a, dividingBy, core)

/**
 * The adjusted (scientific) exponent of [x] as a [Decimal128] (IEEE 754 `logB`),
 * flag-tracked (`divisionByZero` for a zero operand, `invalidOperation` for a
 * signaling NaN).
 */
fun DecimalContext.logB(x: Decimal128): Decimal128 =
    d128_logB_ctxnull(x, core)

// MARK: - Rounding-direction computational operations
//
// The flag-free directed counterparts of the bare functions above: the rounding
// direction is the receiver, the operand(s) are parameters, rounding is `this`'s
// direction, and no flags are raised. The `_rnd` core rungs exist for the whole
// family (parallel to the `_ctx` forms). See WrapperLayer.md §11.

/** The square root of [x], rounded in this direction. */
fun Rounding.sqrt(x: Decimal128): Decimal128 =
    d128_sqrt_rnd(x, code)

/**
 * `1 / sqrt x` (IEEE 754 `rSqrt`), rounded in this direction. Correctly rounded in every rounding
 * direction.
 */
fun Rounding.rSqrt(x: Decimal128): Decimal128 = d128_rSqrt_rnd(x, code)

/**
 * `sqrt(x^2 + y^2)` (IEEE 754 `hypot`), rounded in this direction. Correctly rounded in every
 * rounding direction.
 */
fun Rounding.hypot(x: Decimal128, y: Decimal128): Decimal128 = d128_hypot_rnd(x, y, code)

/** `a * b + c` (fused multiply-add) with a single rounding in this direction. */
fun Rounding.fma(a: Decimal128, b: Decimal128, c: Decimal128): Decimal128 =
    d128_fma_rnd(a, b, c, code)

/** `x^2` (`x * x`), rounded in this direction. */
fun Rounding.square(x: Decimal128): Decimal128 =
    d128_square_rnd(x, code)

/**
 * `e^x`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.exp(x: Decimal128): Decimal128 = d128_exp_rnd(x, code)

/**
 * `10^x`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.exp10(x: Decimal128): Decimal128 = d128_exp10_rnd(x, code)

/**
 * `2^x`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.exp2(x: Decimal128): Decimal128 = d128_exp2_rnd(x, code)

/**
 * `ln x`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.log(x: Decimal128): Decimal128 = d128_log_rnd(x, code)

/**
 * `log10 x`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.log10(x: Decimal128): Decimal128 = d128_log10_rnd(x, code)

/**
 * `log2 x`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.log2(x: Decimal128): Decimal128 = d128_log2_rnd(x, code)

/**
 * `ln(1 + x)`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.logp1(x: Decimal128): Decimal128 = d128_logp1_rnd(x, code)

/**
 * `log2(1 + x)`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.log2p1(x: Decimal128): Decimal128 = d128_log2p1_rnd(x, code)

/**
 * `log10(1 + x)`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.log10p1(x: Decimal128): Decimal128 = d128_log10p1_rnd(x, code)

/**
 * `e^x - 1`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.expm1(x: Decimal128): Decimal128 = d128_expm1_rnd(x, code)

/**
 * `10^x - 1`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.exp10m1(x: Decimal128): Decimal128 = d128_exp10m1_rnd(x, code)

/**
 * `2^x - 1`, rounded in this direction. Correctly rounded in every rounding direction.
 */
fun Rounding.exp2m1(x: Decimal128): Decimal128 = d128_exp2m1_rnd(x, code)

/**
 * The hyperbolic sine `sinh x` (IEEE 754 `sinh`), rounded in this direction. Correctly rounded in
 * every rounding direction.
 */
fun Rounding.sinh(x: Decimal128): Decimal128 = d128_sinh_rnd(x, code)

/**
 * The hyperbolic cosine `cosh x` (IEEE 754 `cosh`), rounded in this direction. Correctly rounded in
 * every rounding direction.
 */
fun Rounding.cosh(x: Decimal128): Decimal128 = d128_cosh_rnd(x, code)

/**
 * The hyperbolic tangent `tanh x` (IEEE 754 `tanh`), rounded in this direction. Correctly rounded
 * in every rounding direction.
 */
fun Rounding.tanh(x: Decimal128): Decimal128 = d128_tanh_rnd(x, code)

/**
 * The inverse hyperbolic sine `asinh x` (IEEE 754 `asinh`), rounded in this direction. Correctly
 * rounded in every rounding direction.
 */
fun Rounding.asinh(x: Decimal128): Decimal128 = d128_asinh_rnd(x, code)

/**
 * The inverse hyperbolic cosine `acosh x` (IEEE 754 `acosh`), rounded in this direction. Correctly
 * rounded in every rounding direction.
 */
fun Rounding.acosh(x: Decimal128): Decimal128 = d128_acosh_rnd(x, code)

/**
 * The inverse hyperbolic tangent `atanh x` (IEEE 754 `atanh`), rounded in this direction. Correctly
 * rounded in every rounding direction.
 */
fun Rounding.atanh(x: Decimal128): Decimal128 = d128_atanh_rnd(x, code)

/**
 * `x^n` for an integer power `n` (IEEE 754 `pown`), rounded in this direction. Correctly rounded in
 * every rounding direction.
 */
fun Rounding.pown(x: Decimal128, n: Int): Decimal128 = d128_pown_rnd(x, n, code)

/**
 * `x^exponent` for a decimal power `exponent` (IEEE 754 `pow`), rounded in this direction.
 * Correctly rounded in every rounding direction.
 */
fun Rounding.pow(x: Decimal128, exponent: Decimal128): Decimal128 =
    d128_pow_rnd(x, exponent, code)

/**
 * `x^exponent` as `exp(exponent * log(x))` (IEEE 754 `powr`), rounded in this direction.
 * Correctly rounded in every rounding direction.
 */
fun Rounding.powr(x: Decimal128, exponent: Decimal128): Decimal128 =
    d128_powr_rnd(x, exponent, code)

/**
 * The `n`th root of `x` (IEEE 754 `rootn`), rounded in this direction. Correctly rounded in every
 * rounding direction.
 */
fun Rounding.rootn(x: Decimal128, n: Int): Decimal128 = d128_rootn_rnd(x, n, code)

/** `(1 + x)^n` (IEEE 754 `compound`), rounded in this direction. */
fun Rounding.compound(x: Decimal128, times: Int): Decimal128 =
    d128_compound_rnd(x, times, code)
