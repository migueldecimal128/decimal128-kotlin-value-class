// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.jvm.JvmInline

/**
 * The set of IEEE 754-2019 exceptions raised by an operation.
 *
 * A value-type snapshot read from a `DecimalContext`. The bit positions are identical to the
 * core's `Exception754` ordering, so a snapshot crosses the wrapper/core boundary as a single
 * integer with no translation (CrossPlatformArchitecture.md Section 6.4).
 *
 * @constructor Creates a flag set from its raw bitset.
 */
@JvmInline
value class DecimalFlags(
    /** The raw bitset, with the same bit positions as the core's `Exception754`. */
    val rawValue: Int,
) {

    /** `true` if every flag in [other] is also set in this set. */
    operator fun contains(other: DecimalFlags): Boolean =
        (rawValue and other.rawValue) == other.rawValue

    /** The union of two flag sets. */
    operator fun plus(other: DecimalFlags): DecimalFlags =
        DecimalFlags(rawValue or other.rawValue)

    /** This set with the flags in [other] removed. */
    operator fun minus(other: DecimalFlags): DecimalFlags =
        DecimalFlags(rawValue and other.rawValue.inv())

    /** `true` if no flags are set. */
    val isEmpty: Boolean get() = rawValue == 0

    /**
     * The set flags as a bracketed, comma-separated list of their names (e.g.
     * `DecimalFlags[overflow, inexact]`), or `DecimalFlags[]` when empty.
     */
    override fun toString(): String {
        if (isEmpty) return "DecimalFlags[]"
        val parts = buildList {
            if (INVALID_OPERATION in this@DecimalFlags) add("invalidOperation")
            if (DIVISION_BY_ZERO in this@DecimalFlags) add("divisionByZero")
            if (OVERFLOW in this@DecimalFlags) add("overflow")
            if (UNDERFLOW in this@DecimalFlags) add("underflow")
            if (INEXACT in this@DecimalFlags) add("inexact")
        }
        return "DecimalFlags[${parts.joinToString(", ")}]"
    }

    companion object {
        /** No exceptions raised. */
        val NONE = DecimalFlags(0)

        /**
         * An operand or operation was mathematically undefined (e.g. `0/0`, `inf - inf`, a
         * signaling NaN operand).
         */
        val INVALID_OPERATION = DecimalFlags(1 shl 0)

        /** A finite nonzero value was divided by zero. */
        val DIVISION_BY_ZERO = DecimalFlags(1 shl 1)

        /** The result's magnitude exceeded the largest representable finite value. */
        val OVERFLOW = DecimalFlags(1 shl 2)

        /** The result was tiny and lost precision to subnormal representation. */
        val UNDERFLOW = DecimalFlags(1 shl 3)

        /** The result had to be rounded; it is not exactly the true value. */
        val INEXACT = DecimalFlags(1 shl 4)
    }
}
