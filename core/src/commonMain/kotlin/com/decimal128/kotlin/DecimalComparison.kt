// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

/**
 * The outcome of an IEEE 754 comparison of two [Decimal128] values.
 *
 * [UNORDERED] arises only from the quiet/signaling numeric comparisons when an
 * operand is NaN; the total-order comparisons never produce it.
 */
enum class DecimalComparison {
    /** The receiver is less than the operand. */
    ASCENDING,

    /** The two compare equal (numerically, or -- for total order -- identically). */
    EQUAL,

    /** The receiver is greater than the operand. */
    DESCENDING,

    /** At least one operand is NaN, so the two are not numerically ordered. */
    UNORDERED,
}

// MARK: - Three-way numeric comparison (IEEE 754 compare)

/**
 * The quiet IEEE 754 partial comparison of `this` to `other`. NaN operands yield `UNORDERED`; a
 * signaling-NaN operand additionally raises `INVALID_OPERATION` -- use
 * `DecimalContext.comparePartial` to capture that flag.
 */
fun Decimal128.comparePartial(other: Decimal128): DecimalComparison =
    decimalComparison(d128_cmp754Quiet(this, other))

// MARK: - Context-receiver comparison (flag-tracking, modifier-as-receiver)
//
// The flag-raising comparisons move onto `DecimalContext`; the bare three-way
// `comparePartial` and the derived quiet predicates stay on `Decimal128`. No
// `comparePartial` on `Rounding` (rounding is irrelevant to ordering). See
// WrapperLayer.md §11.

/**
 * The quiet IEEE 754 comparison of [a] to [b], recording any raised flag
 * (`invalidOperation` on a signaling-NaN operand) into this context. NaN operands
 * yield [DecimalComparison.UNORDERED].
 */
fun DecimalContext.comparePartial(a: Decimal128, b: Decimal128): DecimalComparison =
    decimalComparison(d128_cmp754Quiet_ctx(a, b, core))

/**
 * The signaling IEEE 754 comparison of [a] to [b]: *any* NaN operand (quiet or
 * signaling) raises `invalidOperation` into this context. Returns
 * [DecimalComparison.UNORDERED] for NaN.
 */
fun DecimalContext.comparePartialSignaling(a: Decimal128, b: Decimal128): DecimalComparison =
    decimalComparison(d128_cmp754Signaling_ctx(a, b, core))

// MARK: - Signaling IEEE 754 predicates
//
// Each raises `invalidOperation` into this context on *any* NaN operand (quiet or
// signaling), mirroring the flag-tracking of `compareSignaling`.

/** `true` if `a == b`; any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isEqualSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isEqualSignaling_ctx(a, b, core)
/** `true` if `a != b`; any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isNotEqualSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isNotEqualSignaling_ctx(a, b, core)
/** `true` if `a < b`; any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isLessSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isLessSignaling_ctx(a, b, core)
/** `true` if `a <= b`; any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isLessThanOrEqualToSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isLessEqualSignaling_ctx(a, b, core)
/** `true` if `a > b`; any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isGreaterSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isGreaterSignaling_ctx(a, b, core)
/** `true` if `a >= b`; any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isGreaterThanOrEqualToSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isGreaterEqualSignaling_ctx(a, b, core)
/**
 * `true` if either operand is NaN; any NaN operand raises `INVALID_OPERATION` into this context.
 */
fun DecimalContext.isUnorderedSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isUnorderedSignaling_ctx(a, b, core)
/** `true` if NOT(`a > b`); any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isNotGreaterSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isNotGreaterSignaling_ctx(a, b, core)
/** `true` if NOT(`a < b`); any NaN operand raises `INVALID_OPERATION` into this context. */
fun DecimalContext.isNotLessSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isNotLessSignaling_ctx(a, b, core)
/**
 * `true` if neither operand is NaN; any NaN operand raises `INVALID_OPERATION` into this context.
 */
fun DecimalContext.isOrderedSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isOrderedSignaling_ctx(a, b, core)
/**
 * `true` if `a > b` or unordered; any NaN operand raises `INVALID_OPERATION` into this context.
 */
fun DecimalContext.isGreaterUnorderedSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isGreaterUnorderedSignaling_ctx(a, b, core)
/**
 * `true` if `a < b` or unordered; any NaN operand raises `INVALID_OPERATION` into this context.
 */
fun DecimalContext.isLessUnorderedSignaling(a: Decimal128, b: Decimal128): Boolean = d128_isLessUnorderedSignaling_ctx(a, b, core)

// MARK: - Total-order comparison (never unordered)

/**
 * The IEEE 754 total-ordering comparison: a reflexive ordering over *all* values -- NaNs, signed
 * zeros, and distinct cohorts included -- so it never returns `UNORDERED`.
 */
fun Decimal128.totalOrdering(other: Decimal128): DecimalComparison =
    totalThreeWay(
        this.isTotallyOrderedBelowOrEqualTo(other),
        other.isTotallyOrderedBelowOrEqualTo(this))

/** Total ordering of magnitudes (signs ignored). Never [DecimalComparison.UNORDERED]. */
fun Decimal128.totalMagnitudeOrdering(other: Decimal128): DecimalComparison =
    totalThreeWay(
        this.isTotallyOrderedByMagnitudeBelowOrEqualTo(other),
        other.isTotallyOrderedByMagnitudeBelowOrEqualTo(this))

/**
 * The IEEE 754 total-ordering predicate: a single, reflexive ordering over *all* values including
 * NaNs, signed zeros, and cohort members. Unlike `<`, this never returns "unordered".
 */
fun Decimal128.isTotallyOrderedBelowOrEqualTo(other: Decimal128): Boolean =
    d128_isTotallyOrdered(this, other)

/** The magnitude form of [isTotallyOrderedBelowOrEqualTo] (signs ignored). */
fun Decimal128.isTotallyOrderedByMagnitudeBelowOrEqualTo(other: Decimal128): Boolean =
    d128_isTotallyOrderedMag(this, other)

// MARK: - IEEE 754 quiet predicates
//
// Quiet: a quiet-NaN operand does not signal (these answer `false` rather than
// raising). They provide the named IEEE forms and `isUnordered`; the remaining
// unordered-composite forms (isNotLess, isOrdered, …) reduce to `compared(_)`.

/** `true` if `this == other` under IEEE rules (`+0 == -0`, NaN compares unequal). */
fun Decimal128.isEqual(other: Decimal128): Boolean = d128_isEqual(this, other)

/** `true` if `this != other` under IEEE rules (`true` if either operand is NaN). */
fun Decimal128.isNotEqual(other: Decimal128): Boolean = d128_isNotEqual(this, other)

/** `true` if `this < other` under IEEE rules (false if either is NaN). */
fun Decimal128.isLess(other: Decimal128): Boolean = d128_isLess(this, other)

/** `true` if `this <= other` under IEEE rules (false if either is NaN). */
fun Decimal128.isLessThanOrEqualTo(other: Decimal128): Boolean = d128_isLessEqual(this, other)

/** `true` if `this > other` under IEEE rules (false if either is NaN). */
fun Decimal128.isGreater(other: Decimal128): Boolean = d128_isGreater(this, other)

/** `true` if `this >= other` under IEEE rules (false if either is NaN). */
fun Decimal128.isGreaterThanOrEqualTo(other: Decimal128): Boolean = d128_isGreaterEqual(this, other)

/** `true` if either operand is NaN (so the two are not ordered). */
fun Decimal128.isUnordered(other: Decimal128): Boolean = d128_isUnordered(this, other)

/** `true` if `NOT(this > other)`: `this <= other` or the two are unordered. */
fun Decimal128.isNotGreater(other: Decimal128): Boolean = d128_isNotGreater(this, other)

/** `true` if `NOT(this < other)`: `this >= other` or the two are unordered. */
fun Decimal128.isNotLess(other: Decimal128): Boolean = d128_isNotLess(this, other)

/** `true` if neither operand is NaN (the two are ordered). */
fun Decimal128.isOrdered(other: Decimal128): Boolean = d128_isOrdered(this, other)

/** `true` if `this > other` or the two are unordered. */
fun Decimal128.isGreaterUnordered(other: Decimal128): Boolean = d128_isGreaterUnordered(this, other)

/** `true` if `this < other` or the two are unordered. */
fun Decimal128.isLessUnordered(other: Decimal128): Boolean = d128_isLessUnordered(this, other)

/** Map a `CMP754_*` Int code to the public enum. */
private fun decimalComparison(code: Int): DecimalComparison = when (code) {
    Comparison754.CMP754_LT -> DecimalComparison.ASCENDING
    Comparison754.CMP754_EQ -> DecimalComparison.EQUAL
    Comparison754.CMP754_GT -> DecimalComparison.DESCENDING
    else -> DecimalComparison.UNORDERED
}

/** Collapse the two directions of a total-order `≤` test to a three-way result. */
private fun totalThreeWay(leftBelowEqual: Boolean, rightBelowEqual: Boolean): DecimalComparison {
    if (leftBelowEqual && rightBelowEqual) return DecimalComparison.EQUAL
    return if (leftBelowEqual) DecimalComparison.ASCENDING else DecimalComparison.DESCENDING
}
