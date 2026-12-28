// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

/**
 * An IEEE 754 arithmetic context: a rounding direction plus an accumulating sink of raised
 * exception flags.
 *
 * An operation called on a context (a) rounds by the context's `rounding` and (b) records any IEEE
 * exceptions into `raisedFlags`. Flags accumulate across operations until `clearFlags`.
 *
 * A `DecimalContext` is a mutable reference type and is not thread-safe: it is for use within a
 * single task, matching the core's contract. `Decimal128` values themselves are immutable and safe
 * to share; only the flag-tracking context is not. Use one context per task and read `raisedFlags`
 * (a value snapshot) when done.
 *
 * @constructor Creates a context with the given rounding (default ties-to-even) and an empty flag
 * sink.
 */
class DecimalContext(rounding: Rounding = Rounding.TIES_TO_EVEN) {

    /**
     * The package-internal core context this drives. `var` because changing
     * [rounding] rebuilds it (sharing the same flag sink) and [clearFlags] swaps
     * in a fresh sink.
     */
    internal var core: Context = Context().withRounding(rounding.code)

    /**
     * The rounding direction applied to inexact results.
     *
     * Setting it preserves any flags already accumulated (the underlying sink is
     * shared across the rounding change).
     */
    var rounding: Rounding = rounding
        set(value) {
            field = value
            core = core.withRounding(value.code)
        }

    /** A snapshot of the exception flags raised so far through this context. */
    val raisedFlags: DecimalFlags
        get() = DecimalFlags(core.flags.raw().toInt())

    /** Resets the accumulated flags to empty, keeping the rounding direction. */
    fun clearFlags() {
        core = core.withRoundingAndNewFlags(rounding.code)
    }

    /**
     * Parses a decimal string the IEEE 754 / GDAS way: an over-precision literal is rounded to 34
     * digits by this context's `rounding` (raising `INEXACT`), and a malformed string yields a
     * quiet NaN with `INVALID_OPERATION` raised -- never a trap or `null`. Flags accumulate into
     * this context.
     *
     * Contrast `parse`, which is context-free and reports unparseable input as a failure rather
     * than a NaN. Use `parseOrNaN` when you want IEEE conversion semantics and flag visibility.
     */
    fun parseOrNaN(text: String): Decimal128 {
        // d128_parse_ctx already raises invalidOperation on `core` for malformed
        // input; the IEEE result of a failed conversion is a quiet NaN.
        val d = d128_parse_ctx(text, core) ?: return Decimal128.NAN
        return d
    }

    /**
     * Returns `n * 10^qExp`, with [n] the signed coefficient and [qExp] the quantum exponent, as
     * `Decimal128.fromInt64QExp` does. A [qExp] outside -6176..6111 is `scaleB` of [n]: rounded
     * by this context's direction, with `OVERFLOW`, `UNDERFLOW` and `INEXACT` recorded into this
     * context as `scaleB` records them. In range nothing is recorded.
     */
    fun fromInt64QExp(n: Long, qExp: Int): Decimal128 = d128_fromInt64QExp_ctxnull(n, qExp, core)
}

// MARK: - Arithmetic on the context (modifier-as-receiver)
//
// The context is the receiver; the operands are parameters. Each rounds by
// `this.rounding` and records raised exceptions into this context's flag sink.
// This is the Python `decimal.Context` / GDAS model. The no-flag `(_, rounding)`
// counterparts live on `Rounding`; the bare ties-to-even forms and the operators
// stay on `Decimal128`. See WrapperLayer.md §11.

/** `a + b`, rounded and flag-tracked through this context. */
fun DecimalContext.add(a: Decimal128, b: Decimal128): Decimal128 =
    d128_add_ctx(a, b, core)

/** `a - b`, rounded and flag-tracked through this context. */
fun DecimalContext.subtract(a: Decimal128, b: Decimal128): Decimal128 =
    d128_subtract_ctx(a, b, core)

/** `a * b`, rounded and flag-tracked through this context. */
fun DecimalContext.multiply(a: Decimal128, b: Decimal128): Decimal128 =
    d128_multiply_ctx(a, b, core)

/** `a / b`, rounded and flag-tracked through this context. */
fun DecimalContext.divide(a: Decimal128, b: Decimal128): Decimal128 =
    d128_divide_ctx(a, b, core)
