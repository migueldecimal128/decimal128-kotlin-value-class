// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// Accumulating set of IEEE 754 exception flags: a packed Long bit word, bit positions
// per Exception754. Contexts derived from a common parent share a single flag sink, so
// mutations through any of them are visible through all, which is the intended
// behavior for chained calculations under varying rounding modes. Flags performs no
// internal synchronization: a Context (and therefore its Flags) is for use within a
// single task, so with concurrency, construct one context per task.
//
// In Kotlin: Flags is a reference type.

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.core.Exception754.EXC754_DIVISION_BY_ZERO
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import com.decimal128.kotlin.internal.core.Exception754.EXC754_OVERFLOW
import com.decimal128.kotlin.internal.core.Exception754.EXC754_UNDERFLOW
import com.decimal128.kotlin.internal.core.Exception754.exc754Mask

internal class Flags {

    var bits: Long = 0

    fun set(exception: Int) {
        bits = bits or exc754Mask(exception)
    }

    fun clear(exception: Int) {
        bits = bits and exc754Mask(exception).inv()
    }

    fun clearAll() {
        bits = 0
    }

    fun isSet(exception: Int): Boolean {
        return (bits and exc754Mask(exception)) != 0L
    }

    // Raw flag word. Provided for fast "any flags set?" checks
    // (`flags.raw() == 0`) and for serialization in test harnesses.
    fun raw(): Long {
        return bits
    }

    // Canonical letter rendering of the signaled exceptions.
    //
    // This is *the* standard flag representation across all three test
    // suites (fptest, Intel, dectest) -- fptest's letter string, promoted to
    // the lingua franca. Maps each flag to its single letter:
    //
    //   `x` = inexact, `u` = underflow, `o` = overflow,
    //   `z` = divisionByZero, `i` = invalidOperation
    //
    // Returned in `xuozi` order regardless of which combination is set.
    fun exceptionLetters(): String {
        var s = ""
        if (isSet(EXC754_INEXACT)) {
            s += "x"
        }
        if (isSet(EXC754_UNDERFLOW)) {
            s += "u"
        }
        if (isSet(EXC754_OVERFLOW)) {
            s += "o"
        }
        if (isSet(EXC754_DIVISION_BY_ZERO)) {
            s += "z"
        }
        if (isSet(EXC754_INVALID_OPERATION)) {
            s += "i"
        }
        return s
    }

    // Swift conforms Flags to Equatable, comparing the bit words. The regime
    // sanctions a named equals-style method (the Flags.== overload); this is
    // the Kotlin equivalent. hashCode is kept consistent with it.
    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (other !is Flags) {
            return false
        }
        return bits == other.bits
    }

    override fun hashCode(): Int {
        return bits.hashCode()
    }

    // Debug rendering uses the canonical `xuozi` letters (the lingua franca of
    // all three test suites) rather than a separate name form.
    override fun toString(): String {
        return "Flags[" + exceptionLetters() + "]"
    }
}
