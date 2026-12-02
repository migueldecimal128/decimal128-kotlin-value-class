// SPDX-License-Identifier: MIT

// Configuration and flag-accumulation context for decimal128 arithmetic. A Context
// carries a rounding direction that governs how inexact results are rounded, and a
// shared Flags sink that accumulates the IEEE 754 exception flags raised by operations
// performed through it. Operations without a context round ties-to-even and track no
// flags.
//
// Reference semantics: passing a context hands over a shared reference; a change to
// its rounding or its flags sink is visible to every holder. withRounding returns a new
// context that shares the same Flags sink, so a sequence of operations under different
// rounding modes accumulates every raised flag into one sink; withRoundingAndNewFlags
// starts a fresh sink.
//
// Concurrency: a context and its Flags are for use within a single task. To use
// contexts from several tasks, construct one per task and aggregate the flags at the
// end.

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Exception754.EXC754_DIVISION_BY_ZERO
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import com.decimal128.kotlin.internal.core.Exception754.EXC754_OVERFLOW
import com.decimal128.kotlin.internal.core.Exception754.EXC754_UNDERFLOW
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.U128

// IEEE 754 default context. Equivalent to Context().
internal fun ieee754(): Context {
    return Context()
}

// Configuration and flag-accumulation context for decimal128 arithmetic.
//
// Context carries a rounding direction (a ROUND_ code) that governs how inexact
// results are rounded, and a shared Flags sink that accumulates exception flags
// raised by operations performed through this context.
//
// Reference semantics: Context is a reference type. Builder methods such as
// withRounding return a *new* context that shares the same Flags sink, so a
// sequence of operations under different rounding modes accumulates all raised
// flags into one sink. To start fresh, use withRoundingAndNewFlags.
//
// Concurrency: Context (and its Flags) is for use within a single task. To use
// it from multiple tasks, construct one context per task and aggregate flags
// manually at the end.
//
// The designated initializer is (rounding, flags); the convenience constructors
// supply the IEEE 754 defaults (tiesToEven rounding and an empty Flags sink).
internal class Context(
    // The rounding direction (ROUND_ code) applied to inexact results.
    var round: Int,
    // Shared, mutable flag accumulator. Operations performed through this
    // context set bits in flags when they raise IEEE 754 exceptions. Contexts
    // derived via builder methods share the same Flags reference; mutations are
    // visible through any of them.
    val flags: Flags
) {

    val scratch = arrayOf(U128(), U128(), U128())

    constructor(rounding: Int) : this(rounding, Flags())

    constructor() : this(ROUND_TIES_TO_EVEN)

    // Returns a new context with the given rounding direction.
    // The returned context shares the same `flags` reference as `self`.
    fun withRounding(newRounding: Int): Context {
        return Context(newRounding, flags)
    }

    // Returns a new context with the given rounding direction and a fresh, empty
    // Flags sink.
    fun withRoundingAndNewFlags(newRounding: Int): Context {
        return Context(newRounding, Flags())
    }

    // Whether the given exception flag is currently set.
    fun isSet(exception: Int): Boolean {
        return flags.isSet(exception)
    }

    // Convenience predicate for the overflow flag.
    fun isOverflow(): Boolean {
        return isSet(EXC754_OVERFLOW)
    }

    // Convenience predicate for the underflow flag.
    fun isUnderflow(): Boolean {
        return isSet(EXC754_UNDERFLOW)
    }

    // Canonical letter rendering of the signaled exceptions (see Flags).
    fun exceptionLetters(): String {
        return flags.exceptionLetters()
    }

    // The raised exception flags as the raw `Int` bit word, bit positions per
    // `Exception754` (`INVALID_OPERATION=0 ... INEXACT=4`). This is the Int-typed
    // boundary the wrapper reads to build its public `DecimalFlags` OptionSet
    // (CrossPlatformArchitecture.md Section 6.4); only the low 5 bits are ever set.
    fun exceptionFlagsInt(): Int {
        return flags.raw().toInt()
    }
}

// ----- Core free functions (Context.swift top-level) -----

// Whether this context's rounding direction is towardNegative.
internal fun isRoundTowardNegative(ctx: Context): Boolean {
    return ctx.round == ROUND_TOWARD_NEGATIVE
}

// The context-free counterpart of isRoundTowardNegative, used where no context
// is threaded: always false (the default rounding is ties-to-even).
internal fun isRoundTowardNegative_quiet(): Boolean {
    return false
}

// ----- Signal family (Context.swift top-level; Decimal128-dependent) -----

// Signals inexact and returns d.
internal fun ctxSignalInexact_ctxnull(ctx: Context, d: Decimal128): Decimal128 {
    ctx.flags.set(EXC754_INEXACT)
    return d
}

// Signals overflow and inexact, and returns d.
internal fun ctxSignalInexactOverflow_ctxnull(ctx: Context, d: Decimal128): Decimal128 {
    ctx.flags.set(EXC754_OVERFLOW)
    ctx.flags.set(EXC754_INEXACT)
    return d
}

internal fun ctxSignalInexactUnderflow_ctxnull(ctx: Context, d: Decimal128): Decimal128 {
    ctx.flags.set(EXC754_UNDERFLOW)
    ctx.flags.set(EXC754_INEXACT)
    return d
}

// Signals divisionByZero (when ctxnull is non-nil) and returns the infinity of
// the given sign.
internal fun ctxSignalDivByZero_ctxnull(ctxnull: Context?, sign: Boolean): Decimal128 {
    if (ctxnull != null) {
        ctxnull.flags.set(EXC754_DIVISION_BY_ZERO)
    }
    return if (sign) D128_NEG_INFINITY else D128_POS_INFINITY
}

// Signals invalidOperation (when ctxnull is non-nil) and returns result.
internal fun ctxSignalInvalidOperation_ctxnull(ctxnull: Context?, cause: Int, result: Decimal128): Decimal128 {
    if (ctxnull != null) {
        ctxnull.flags.set(EXC754_INVALID_OPERATION)
    }
    return result
}

// Swift default param result = D128_QNAN0.
internal fun ctxSignalInvalidOperation_ctxnull(ctxnull: Context?, cause: Int): Decimal128 {
    return ctxSignalInvalidOperation_ctxnull(ctxnull, cause, D128_QNAN0)
}

// Returns nan quieted and signals invalidOperation (when ctxnull is non-nil).
// The operand must be a NaN; callers pass one only when an operand was
// signaling.
internal fun ctxSignalSNanOperandFound_ctxnull(ctxnull: Context?, nan: Decimal128): Decimal128 {
    verify("") { d128_isNAN(nan) }
    val quietedNaN = if (d128_isSNAN(nan)) d128_quieted(nan) else nan
    if (ctxnull != null) {
        ctxnull.flags.set(EXC754_INVALID_OPERATION)
    }
    return quietedNaN
}

// Selects and propagates the NaN of a two-operand operation: x's, unless only
// y is a NaN or only y is signaling. If either operand is signaling, the
// result is quieted and invalidOperation is signaled.
internal fun ctxNanOperand2_ctxnull(ctxnull: Context?, x: Decimal128, y: Decimal128): Decimal128 {
    verify("") { d128_isNAN(x) || d128_isNAN(y) }
    val takeY = !d128_isNAN(x) || (d128_isSNAN(y) && !d128_isSNAN(x))
    val theNaN = if (takeY) y else x
    verify("") { d128_isNAN(theNaN) }
    val isSignaling = d128_isSNAN(x) || d128_isSNAN(y)
    if (!isSignaling) {
        return theNaN
    }
    return ctxSignalSNanOperandFound_ctxnull(ctxnull, theNaN)
}

// Propagates a single NaN operand: a quiet NaN unchanged; a signaling NaN
// quieted, with invalidOperation signaled.
internal fun ctxNanOperand1_ctxnull(ctxnull: Context?, x: Decimal128): Decimal128 {
    verify("") { d128_isNAN(x) }
    if (d128_isQNAN(x)) {
        return x
    }
    return ctxSignalSNanOperandFound_ctxnull(ctxnull, x)
}

// ----- Quiet variants (no context, no flag side effects) -----

internal fun signalDivByZero_quiet(resultSign: Boolean): Decimal128 {
    return if (resultSign) D128_NEG_INFINITY else D128_POS_INFINITY
}

internal fun signalInexactOverflow_quiet(dec: Decimal128): Decimal128 {
    return dec
}

internal fun signalInexactUnderflow_quiet(dec: Decimal128): Decimal128 {
    return dec
}

internal fun signalInvalidCompare_quiet() {
}

internal fun signalSNanOperandFound_quiet(theNaN: Decimal128): Decimal128 {
    verify("") { d128_isNAN(theNaN) }
    return d128_quieted(theNaN)
}
