// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.d128_bitwiseEQ
import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.d128_format
import com.decimal128.kotlin.internal.primitive.impossible

// Rosetta — a result without generics, the portable tagged union (Rosetta.md §7).
// Every dispatch arm returns BOTH observed and expected as a ResultValue of the
// same kind, and the runner compares by kind: Dec → d128_bitwiseEQ, everything
// else → value equality.
//
// In Swift this is an enum; here a sealed interface with one data class per kind.
// The compare currency Comparison754 is a bare int (CMP754_*), so Cmp wraps an int.
sealed interface ResultValue {
    data class Dec(val v: Decimal128) : ResultValue
    data class IntVal(val v: Long) : ResultValue
    data class BoolVal(val v: Boolean) : ResultValue
    data class Cmp(val v: Int) : ResultValue
    data class Str(val v: String) : ResultValue

    companion object {
        // By-kind equality, as a NAMED function. Dec uses bitwise equality
        // (Rosetta P3); all other kinds use value equality; mismatched kinds are
        // never equal.
        fun equalsByKind(a: ResultValue, b: ResultValue): Boolean {
            if (a is Dec && b is Dec) {
                return d128_bitwiseEQ(a.v, b.v)
            }
            if (a is IntVal && b is IntVal) {
                return a.v == b.v
            }
            if (a is BoolVal && b is BoolVal) {
                return a.v == b.v
            }
            if (a is Cmp && b is Cmp) {
                return a.v == b.v
            }
            if (a is Str && b is Str) {
                return a.v == b.v
            }
            return false
        }

        // Tagged-union accessors: isDec is the kind check, decValue pulls the
        // payload and is an invariant violation on any other kind.
        fun isDec(v: ResultValue): Boolean = v is Dec

        fun decValue(v: ResultValue): Decimal128 {
            if (v is Dec) {
                return v.v
            }
            impossible("decValue on a non-Dec ResultValue")
        }
    }
}

// Human-readable rendering for failure diagnostics.
fun ResultValue.describe(): String = when (this) {
    is ResultValue.Dec -> d128_format(v, FORMAT_AUTO)
    is ResultValue.IntVal -> v.toString()
    is ResultValue.BoolVal -> v.toString()
    is ResultValue.Cmp -> v.toString()
    is ResultValue.Str -> v
}
