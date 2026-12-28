// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.d128_format
import com.decimal128.kotlin.internal.core.*
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.ushr_64_64
import com.decimal128.kotlin.internal.primitive.isLt_pow10_34_bool_128
import com.decimal128.kotlin.internal.primitive.verify

/**
 * An IEEE 754-2019 decimal128 floating-point value.
 *
 * `Decimal128` is the public face of the library: it wraps the internal engine value and adapts it
 * to the language's conventions.
 *
 * The bare arithmetic operations (`+ - * /`) round ties-to-even with no flag tracking. For an
 * explicit rounding direction use the `Rounding` methods; to also record IEEE 754 exception flags
 * use the `DecimalContext` methods.
 */
value class Decimal128 internal constructor(
    // MARK: - Representation (UBD.md §3.2)
    //
    // The two dword limbs (lo first, per D23/D24). `internal` so the engine in
    // `internal.*` (same module) can read the layout while consumers cannot.
    // A value class holds its state only in primary-constructor properties, so the
    // raw (lo, hi) constructor is the primary one and every other constructor
    // delegates to it.
    internal val ubdLo64: Long,
    internal val ubdHi64: Long,
) {

    // Kotlin: Decimal128 is the value itself -- it holds the UBD representation
    // directly as two Longs (ubdLo64/ubdHi64, UBD.md §3.2); there is no separate
    // wrapped core object, and the methods are thin dispatches to the
    // package-internal d128_* engine (internal.*). IEEE comparison is exposed through
    // named methods (isEqual, isLess, comparePartial) rather than `==`/`<`: in Kotlin
    // those bind to equals/compareTo, which cannot honor IEEE NaN semantics lawfully.
    // equals is key equality -- IEEE equality, except that every NaN equals every
    // NaN -- and hashCode hashes the same canonical key, so `==` is key equality and
    // both obey the Any contract (WrapperLayer.md §4.2). Comparable is not conformed.
    //
    // This repo: Decimal128 is a Kotlin `value class`. On the JVM it compiles (with
    // -Xvalhalla-value-classes) to a JEP 401 value class: no identity, and the JIT
    // passes and returns it as two longs in registers. Kotlin `==` still calls
    // equals (key equality above); `===` is rejected by the compiler for value
    // classes. On native and wasm the declaration has no Valhalla counterpart.

    // coeff < 10^34 < 2^113, so coeff.dw1 < 2^49 and the qExp/sign bits land
    // clear of it. The checks run after delegation: their inputs are the
    // parameters alone, so the order does not change what they test.
    internal constructor(qExpAndSignBit: Long, coeff: U128) :
        this(coeff.dw0, (qExpAndSignBit shl 49) or coeff.dw1) {
        verify("") { ushr_64_64(qExpAndSignBit, 15) == 0L }
        verify("") { isLt_pow10_34_bool_128(coeff.dw0, coeff.dw1) }
    }

    internal constructor(sign: Boolean, qExp: Int, coeff: U128) :
        this(coeff.dw0, (qExp.toLong() shl 50) or ((if (sign) 1L else 0L) shl 49) or coeff.dw1) {
        if (qExp < -6176 || qExp > 6111) {
            println("out of range qExp:$qExp")
            println("kilroy was here!")
        }
        verify("") { qExp >= -6176 && qExp <= 6111 }
        verify("") { isLt_pow10_34_bool_128(coeff.dw0, coeff.dw1) }
    }

    // Copies the two limbs out of an engine-produced value. Lets the idiomatic
    // factory constructors below delegate to a `d128_*` factory result.
    internal constructor(value: Decimal128) : this(value.ubdLo64, value.ubdHi64)

    // MARK: - Construction

    /** Creates a value exactly equal to the given integer. */
    constructor(value: Long) : this(d128_fromInt64(value))

    /** Creates a value exactly equal to the given 32-bit integer. */
    constructor(value: Int) : this(d128_fromInt64(value.toLong()))

    // MARK: - Classification

    /** `true` if this value is a quiet or signaling NaN. */
    fun isNaN(): Boolean = d128_isNaN(this)

    // MARK: - Equality and hashing (WrapperLayer.md §4.2)

    /**
     * Key equality: `true` if [other] is a `Decimal128` equal to this value under IEEE rules, or if
     * both are NaN. Every member of a cohort (`1.0`, `1.00`, `100E-2`) and both zeros are equal;
     * every NaN, whatever its sign, payload or signaling bit, equals every NaN. This is also `==`.
     * Unlike [isEqual], it is reflexive, as the `Any` contract requires; it differs from [isEqual]
     * on NaN alone.
     */
    override fun equals(other: Any?): Boolean =
        (other is Decimal128) && (d128_isEqual(this, other) || (d128_isNaN(this) && d128_isNaN(other)))

    /**
     * A hash consistent with key equality: every member of a cohort (`1.0`, `1.00`, `100E-2`) and
     * both zeros hash alike, and every NaN, whatever its sign, payload or signaling bit, hashes
     * alike. The hash is over the canonical key (WrapperLayer.md Section 4.2), never over the
     * stored words, and is a fixed function of the value, the same in every process.
     */
    override fun hashCode(): Int {
        val h = d128_hash64(this)
        return (h xor (h ushr 32)).toInt()
    }

    /** `true` if this value is a signaling NaN. */
    val isSignalingNaN: Boolean get() = d128_isSignaling(this)

    /** `true` if this value is finite (neither infinite nor NaN). */
    fun isFinite(): Boolean = d128_isFinite(this)

    /** `true` if this value is positive or negative infinity. */
    fun isInfinite(): Boolean = d128_isInfinite(this)

    /** `true` if this value is positive or negative zero. */
    val isZero: Boolean get() = d128_isZero(this)

    /** `true` if the sign of this value is negative. NaN and zero carry a sign like any other value. */
    val isNegative: Boolean get() = d128_isSignMinus(this)

    /**
     * `true` if this value is finite and lies in `Long.MIN_VALUE...Long.MAX_VALUE` -- the
     * rounding-independent guarantee that an `Long` conversion under any direction cannot overflow.
     * This is a *range* test only; it does not check integrality (`3.7` fits). NaN and infinity are
     * `false`.
     */
    val fitsInLong: Boolean get() = d128_fitsInt64(this)

    /**
     * `true` if this value is finite, non-negative in value, and lies in `0...ULong.MAX_VALUE`.
     * `-0` fits (it converts to `0`); a negative nonzero value does not. Like `fitsInLong`, a range
     * test only -- it does not check integrality. NaN and infinity are `false`.
     */
    val fitsInULong: Boolean get() = d128_fitsUInt64(this)

    /** The magnitude (absolute value). */
    val absoluteValue: Decimal128 get() = d128_abs(this)

    // MARK: - Operators (ties-to-even, quiet — like Double)

    /** The sum of the operands, rounded ties-to-even, with no flag tracking. */
    operator fun plus(other: Decimal128): Decimal128 = d128_add_tte(this, other)
    /** The difference of the operands, rounded ties-to-even, with no flag tracking. */
    operator fun minus(other: Decimal128): Decimal128 = d128_subtract_tte(this, other)
    /** The product of the operands, rounded ties-to-even, with no flag tracking. */
    operator fun times(other: Decimal128): Decimal128 = d128_multiply_tte(this, other)
    /** The quotient of the operands, rounded ties-to-even, with no flag tracking. */
    operator fun div(other: Decimal128): Decimal128 = d128_divide_tte(this, other)

    /**
     * The truncating remainder (`this` rem `other`), matching `Double`'s `%`:
     * the quotient is truncated toward zero. Binds `%` to [remainderTrunc]
     * semantics (not the IEEE round-to-nearest [remainderNear]).
     */
    operator fun rem(other: Decimal128): Decimal128 = d128_remainderTrunc(this, other)

    /**
     * Bit-level negation: the operand with its sign flipped. Never rounds and raises no flags.
     */
    operator fun unaryMinus(): Decimal128 = d128_negate(this)

    // MARK: - CustomStringConvertible

    /**
     * The GDAS "to-scientific-string" rendering (plain when the adjusted exponent allows,
     * scientific otherwise) -- the form `BigDecimal.toString` and Python's `decimal.Decimal`
     * produce.
     */
    override fun toString(): String = d128_format(this, FORMAT_AUTO)

    companion object {
        // These are eager, self-contained constants: each is built here directly
        // from a raw constructor (ZERO/ONE/TEN) or a `const`-only encoding helper
        // (d128_nan_64x64/d128_infinity read only `const val`s), and NONE reads the
        // engine's `D128Kt` caches or `val` constants. That is deliberate — it keeps
        // them plain eager reads (no `by lazy` delegate, no per-access call) while
        // avoiding a JVM class-init cycle: the engine's `D128Kt` top-level vals build
        // `Decimal128` instances, so code that touches `D128Kt` first triggers
        // `Decimal128.<clinit>` *while `D128Kt` is still initializing* — a companion
        // initializer that read a still-null `D128Kt` cache (e.g. via `d128_fromInt64`)
        // would NPE. Building the values without touching `D128Kt` state breaks that.
        // Consequence: these are distinct instances from the engine's `D128_*`/cache
        // values — same bits; compare with isEqual/isZero, never identity (§4.2).

        /** Positive zero with a quantum exponent of 0. */
        val ZERO: Decimal128 = Decimal128(0L, 0L)

        /** The value one (`1E+0`). */
        val ONE: Decimal128 = Decimal128(1L, 0L)

        /** The value ten (`10E+0`). */
        val TEN: Decimal128 = Decimal128(10L, 0L)

        /** A quiet NaN with no payload. */
        val NAN: Decimal128 = d128_nan_64x64(false, false, 0, 0)

        /** A signaling NaN with no payload. */
        val SIGNALING_NAN: Decimal128 = d128_nan_64x64(false, true, 0, 0)

        /** Positive infinity. */
        val POSITIVE_INFINITY: Decimal128 = d128_infinity(false)

        /** Negative infinity. */
        val NEGATIVE_INFINITY: Decimal128 = d128_infinity(true)

        /**
         * Parses a decimal string (e.g. `"3.14"`, `"-1E+10"`, `"Infinity"`, `"NaN"`). Returns
         * `null` if the text is not a valid decimal128 string.
         */
        fun parse(text: String): Decimal128? = d128_parse(text)

        /**
         * Parses a decimal string, returning a quiet NaN instead of `null` when the text is not a
         * valid decimal128 string. Rounds ties-to-even and raises no flags -- the only difference
         * from `parse` is that failure is reported in-band as a NaN rather than as `null`. For
         * IEEE/GDAS parse semantics (rounding + flags) use `DecimalContext.parseOrNaN`.
         */
        fun parseOrNaN(text: String): Decimal128 = d128_parseOrNaN(text)

        /**
         * Returns `n * 10^qExp`, with [n] the signed coefficient and [qExp] the quantum exponent:
         * `fromInt64QExp(1234, -2)` is 12.34 with quantum 0.01. A DECIMAL(p, s) column gives
         * `qExp = -s`. For a [qExp] in -6176..6111 the result is exact and keeps [qExp] as its
         * quantum; outside that range it is `scaleB` of [n], ties to even, with no flag tracking.
         * A zero [n] gives +0. For flag tracking and other rounding directions use
         * `DecimalContext.fromInt64QExp`.
         */
        fun fromInt64QExp(n: Long, qExp: Int): Decimal128 = d128_fromInt64QExp_ctxnull(n, qExp, null)
    }
}

// MARK: - Idiomatic String conversions
//
// The Kotlin-conventional `String.toX()` family (cf. `toInt`/`toIntOrNull`,
// `toBigDecimal`), delegating to the [Decimal128] companion parses. The suffix
// follows the failure-encoding axis: bare throws, `OrNull` is nullable, `OrNaN`
// returns a quiet NaN.

/**
 * Parses this string to a [Decimal128], throwing [NumberFormatException] if it is
 * not a valid decimal128 string. Mirrors [String.toInt]. Rounds ties-to-even and
 * raises no flags; use [DecimalContext.parseOrNaN] for IEEE/GDAS semantics.
 */
fun String.toDecimal128(): Decimal128 =
    Decimal128.parse(this) ?: throw NumberFormatException("For input string: \"$this\"")

/**
 * Parses this string to a [Decimal128], or `null` if it is not a valid decimal128
 * string. Idiomatic alias for [Decimal128.parse] (cf. [String.toIntOrNull]).
 */
fun String.toDecimal128OrNull(): Decimal128? = Decimal128.parse(this)

/**
 * Parses this string to a [Decimal128], returning a quiet **NaN** if it is not a
 * valid decimal128 string. Idiomatic alias for [Decimal128.parseOrNaN].
 */
fun String.toDecimal128OrNaN(): Decimal128 = Decimal128.parseOrNaN(this)

// MARK: - Idiomatic integer conversions
//
// The Kotlin-conventional `Number.toX()` family (cf. `toDouble`/`toBigDecimal`).
// Every 32- and 64-bit integer is exactly representable in decimal128, so these
// never round or fail.

/** Returns the [Decimal128] value exactly equal to this 32-bit signed integer. */
fun Int.toDecimal128(): Decimal128 = d128_fromInt64(this.toLong())

/** Returns the [Decimal128] value exactly equal to this 64-bit signed integer. */
fun Long.toDecimal128(): Decimal128 = d128_fromInt64(this)

/** Returns the [Decimal128] value exactly equal to this 64-bit unsigned integer. */
fun ULong.toDecimal128(): Decimal128 = d128_fromUInt64(this.toLong())
