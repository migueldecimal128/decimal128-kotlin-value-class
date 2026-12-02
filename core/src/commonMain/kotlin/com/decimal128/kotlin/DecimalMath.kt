// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.math.d128_exp_tte
import com.decimal128.kotlin.internal.math.d128_exp10_ctx
import com.decimal128.kotlin.internal.math.d128_exp10_tte
import com.decimal128.kotlin.internal.math.d128_ln_ctx
import com.decimal128.kotlin.internal.math.d128_ln_tte
import com.decimal128.kotlin.internal.math.d128_log10_ctx
import com.decimal128.kotlin.internal.math.d128_lnp1_ctx
import com.decimal128.kotlin.internal.math.d128_lnp1_rnd
import com.decimal128.kotlin.internal.math.d128_lnp1_tte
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
import com.decimal128.kotlin.internal.math.d128_ln_rnd
import com.decimal128.kotlin.internal.math.d128_log10_rnd
import com.decimal128.kotlin.internal.math.d128_pow_rnd
import com.decimal128.kotlin.internal.math.d128_pown_rnd
import com.decimal128.kotlin.internal.math.d128_rootn_rnd
import com.decimal128.kotlin.internal.math.d128_compound_rnd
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
 * e raised to this value (`e^x`), rounded ties-to-even. Correctly rounded, except that for
 * arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off,
 * almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun Decimal128.exp(): Decimal128 = d128_exp_tte(this)

/**
 * 10 raised to this value (`10^x`), rounded ties-to-even. Correctly rounded, except that for
 * arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off,
 * almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun Decimal128.exp10(): Decimal128 = d128_exp10_tte(this)

/**
 * The natural logarithm (`ln x`), rounded ties-to-even. Correctly rounded, except that for
 * arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off,
 * almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun Decimal128.ln(): Decimal128 = d128_ln_tte(this)

/**
 * The base-10 logarithm (`log10 x`), rounded ties-to-even. Correctly rounded, except that for
 * arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off,
 * almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun Decimal128.log10(): Decimal128 = d128_log10_tte(this)

/**
 * The natural logarithm of one plus this value (`ln(1 + x)`), accurate for x near 0 where computing
 * `ln` of `1 + x` would lose digits, rounded ties-to-even (IEEE 754 `logp1`). Correctly rounded,
 * except that a result very close to a rounding boundary can be 1 ulp off in a directed rounding
 * mode (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Decimal128.lnp1(): Decimal128 = d128_lnp1_tte(this)

/**
 * The base-2 logarithm of one plus this value (`log2(1 + x)`), rounded ties-to-even (IEEE 754
 * `log2p1`). Correctly rounded, except that a result very close to a rounding boundary can be 1 ulp
 * off in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy";
 * LogP1ExpM1WorkOrder.md).
 */
fun Decimal128.log2p1(): Decimal128 = d128_log2p1_tte(this)

/**
 * The base-10 logarithm of one plus this value (`log10(1 + x)`), rounded ties-to-even (IEEE 754
 * `log10p1`). Correctly rounded, except that a result very close to a rounding boundary can be 1
 * ulp off in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy";
 * LogP1ExpM1WorkOrder.md).
 */
fun Decimal128.log10p1(): Decimal128 = d128_log10p1_tte(this)

/**
 * `e` raised to this value, minus one (`e^x - 1`), accurate for x near 0 where computing `exp(x) -
 * 1` would cancel, rounded ties-to-even (IEEE 754 `expm1`). Correctly rounded, except that a result
 * very close to a rounding boundary can be 1 ulp off in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Decimal128.expm1(): Decimal128 = d128_expm1_tte(this)

/**
 * 10 raised to this value, minus one (`10^x - 1`), rounded ties-to-even (IEEE 754 `exp10m1`).
 * Correctly rounded, except that a result very close to a rounding boundary can be 1 ulp off in a
 * directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy";
 * LogP1ExpM1WorkOrder.md).
 */
fun Decimal128.exp10m1(): Decimal128 = d128_exp10m1_tte(this)

// MARK: - Power (integer exponent, bare)

/**
 * This value raised to the integer power `n` (`this^n`), rounded ties-to-even (IEEE 754 `pown`).
 * Correctly rounded, except that for arguments very close to 1 (for `exp` and `exp10`, very close
 * to 0) the result can be 1 ulp off, almost always in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Decimal128.pow(n: Int): Decimal128 = d128_pown_tte(this, n)

/**
 * This value raised to the decimal power `exponent` (`this^exponent`), rounded ties-to-even (IEEE
 * 754 `pow`). A negative base with a non-integer exponent yields NaN (`INVALID_OPERATION`).
 * Correctly rounded, except that for arguments very close to 1 (for `exp` and `exp10`, very close
 * to 0) the result can be 1 ulp off, almost always in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Decimal128.pow(exponent: Decimal128): Decimal128 = d128_pow_tte(this, exponent)

// MARK: - Root (integer degree, bare)

/**
 * The `n`th root of this value (`this^(1/n)`), rounded ties-to-even (IEEE 754 `rootn`). An
 * even-degree root of a negative value yields NaN (`INVALID_OPERATION`); `n` must be non-zero.
 * Correctly rounded, except that for arguments very close to 1 (for `exp` and `exp10`, very close
 * to 0) the result can be 1 ulp off, almost always in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Decimal128.root(n: Int): Decimal128 = d128_rootn_tte(this, n)

// MARK: - Compound (bare)

/**
 * `(1 + this)` raised to the integer power `n` (IEEE 754 `compound`), rounded ties-to-even -- the
 * compound growth of a rate `this` over `n` periods. `this` must be >= -1 (else NaN,
 * `INVALID_OPERATION`).
 */
fun Decimal128.compounded(times: Int): Decimal128 = d128_compound_tte(this, times)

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
 * `e^x`, flag-tracked through this context. Correctly rounded, except that for arguments very close
 * to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in a
 * directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun DecimalContext.exp(x: Decimal128): Decimal128 = d128_exp_ctx(x, core)

/**
 * `10^x`, flag-tracked through this context. Correctly rounded, except that for arguments very
 * close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in
 * a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun DecimalContext.exp10(x: Decimal128): Decimal128 = d128_exp10_ctx(x, core)

/**
 * `ln x`, flag-tracked through this context. Correctly rounded, except that for arguments very
 * close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in
 * a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun DecimalContext.ln(x: Decimal128): Decimal128 = d128_ln_ctx(x, core)

/**
 * `log10 x`, flag-tracked through this context. Correctly rounded, except that for arguments very
 * close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in
 * a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun DecimalContext.log10(x: Decimal128): Decimal128 = d128_log10_ctx(x, core)

/**
 * `ln(1 + x)`, flag-tracked through this context. Correctly rounded, except that a result very
 * close to a rounding boundary can be 1 ulp off in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun DecimalContext.lnp1(x: Decimal128): Decimal128 = d128_lnp1_ctx(x, core)

/**
 * `log2(1 + x)`, flag-tracked through this context. Correctly rounded, except that a result very
 * close to a rounding boundary can be 1 ulp off in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun DecimalContext.log2p1(x: Decimal128): Decimal128 = d128_log2p1_ctx(x, core)

/**
 * `log10(1 + x)`, flag-tracked through this context. Correctly rounded, except that a result very
 * close to a rounding boundary can be 1 ulp off in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun DecimalContext.log10p1(x: Decimal128): Decimal128 = d128_log10p1_ctx(x, core)

/**
 * `e^x - 1`, flag-tracked through this context. Correctly rounded, except that a result very close
 * to a rounding boundary can be 1 ulp off in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun DecimalContext.expm1(x: Decimal128): Decimal128 = d128_expm1_ctx(x, core)

/**
 * `10^x - 1`, flag-tracked through this context. Correctly rounded, except that a result very close
 * to a rounding boundary can be 1 ulp off in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun DecimalContext.exp10m1(x: Decimal128): Decimal128 = d128_exp10m1_ctx(x, core)

/**
 * `x^n` for an integer power `n` (IEEE 754 `pown`), flag-tracked. Correctly rounded, except that
 * for arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp
 * off, almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun DecimalContext.pow(x: Decimal128, n: Int): Decimal128 = d128_pown_ctx(x, n, core)

/**
 * `x^exponent` for a decimal power `exponent` (IEEE 754 `pow`), flag-tracked. Correctly rounded,
 * except that for arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can
 * be 1 ulp off, almost always in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy").
 */
fun DecimalContext.pow(x: Decimal128, exponent: Decimal128): Decimal128 =
    d128_pow_ctx(x, exponent, core)

/**
 * The `n`th root of `x` (IEEE 754 `rootn`), flag-tracked. Correctly rounded, except that for
 * arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off,
 * almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun DecimalContext.root(x: Decimal128, n: Int): Decimal128 = d128_rootn_ctx(x, n, core)

/** `(1 + x)^n` (IEEE 754 `compound`), flag-tracked. */
fun DecimalContext.compounded(x: Decimal128, times: Int): Decimal128 =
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

/** `a * b + c` (fused multiply-add) with a single rounding in this direction. */
fun Rounding.fma(a: Decimal128, b: Decimal128, c: Decimal128): Decimal128 =
    d128_fma_rnd(a, b, c, code)

/** `x^2` (`x * x`), rounded in this direction. */
fun Rounding.square(x: Decimal128): Decimal128 =
    d128_square_rnd(x, code)

/**
 * `e^x`, rounded in this direction. Correctly rounded, except that for arguments very close to 1
 * (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in a directed
 * rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Rounding.exp(x: Decimal128): Decimal128 = d128_exp_rnd(x, code)

/**
 * `10^x`, rounded in this direction. Correctly rounded, except that for arguments very close to 1
 * (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in a directed
 * rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Rounding.exp10(x: Decimal128): Decimal128 = d128_exp10_rnd(x, code)

/**
 * `ln x`, rounded in this direction. Correctly rounded, except that for arguments very close to 1
 * (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in a directed
 * rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Rounding.ln(x: Decimal128): Decimal128 = d128_ln_rnd(x, code)

/**
 * `log10 x`, rounded in this direction. Correctly rounded, except that for arguments very close to
 * 1 (for `exp` and `exp10`, very close to 0) the result can be 1 ulp off, almost always in a
 * directed rounding mode (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Rounding.log10(x: Decimal128): Decimal128 = d128_log10_rnd(x, code)

/**
 * `ln(1 + x)`, rounded in this direction. Correctly rounded, except that a result very close to a
 * rounding boundary can be 1 ulp off in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Rounding.lnp1(x: Decimal128): Decimal128 = d128_lnp1_rnd(x, code)

/**
 * `log2(1 + x)`, rounded in this direction. Correctly rounded, except that a result very close to a
 * rounding boundary can be 1 ulp off in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Rounding.log2p1(x: Decimal128): Decimal128 = d128_log2p1_rnd(x, code)

/**
 * `log10(1 + x)`, rounded in this direction. Correctly rounded, except that a result very close to
 * a rounding boundary can be 1 ulp off in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Rounding.log10p1(x: Decimal128): Decimal128 = d128_log10p1_rnd(x, code)

/**
 * `e^x - 1`, rounded in this direction. Correctly rounded, except that a result very close to a
 * rounding boundary can be 1 ulp off in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Rounding.expm1(x: Decimal128): Decimal128 = d128_expm1_rnd(x, code)

/**
 * `10^x - 1`, rounded in this direction. Correctly rounded, except that a result very close to a
 * rounding boundary can be 1 ulp off in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy"; LogP1ExpM1WorkOrder.md).
 */
fun Rounding.exp10m1(x: Decimal128): Decimal128 = d128_exp10m1_rnd(x, code)

/**
 * `x^n` for an integer power `n` (IEEE 754 `pown`), rounded in this direction. Correctly rounded,
 * except that for arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can
 * be 1 ulp off, almost always in a directed rounding mode (CrossPlatformArchitecture.md,
 * "Transcendental accuracy").
 */
fun Rounding.pow(x: Decimal128, n: Int): Decimal128 = d128_pown_rnd(x, n, code)

/**
 * `x^exponent` for a decimal power `exponent` (IEEE 754 `pow`), rounded in this direction.
 * Correctly rounded, except that for arguments very close to 1 (for `exp` and `exp10`, very close
 * to 0) the result can be 1 ulp off, almost always in a directed rounding mode
 * (CrossPlatformArchitecture.md, "Transcendental accuracy").
 */
fun Rounding.pow(x: Decimal128, exponent: Decimal128): Decimal128 =
    d128_pow_rnd(x, exponent, code)

/**
 * The `n`th root of `x` (IEEE 754 `rootn`), rounded in this direction. Correctly rounded, except
 * that for arguments very close to 1 (for `exp` and `exp10`, very close to 0) the result can be 1
 * ulp off, almost always in a directed rounding mode (CrossPlatformArchitecture.md, "Transcendental
 * accuracy").
 */
fun Rounding.root(x: Decimal128, n: Int): Decimal128 = d128_rootn_rnd(x, n, code)

/** `(1 + x)^n` (IEEE 754 `compound`), rounded in this direction. */
fun Rounding.compounded(x: Decimal128, times: Int): Decimal128 =
    d128_compound_rnd(x, times, code)
