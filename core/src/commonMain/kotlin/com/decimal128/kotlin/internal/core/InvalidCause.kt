// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// The cause carried with a signaled INVALID_OPERATION: a diagnostic tag that lets
// callers (and the test harness) tell causes apart. The engine sets the
// INVALID_OPERATION flag regardless of the cause; the integer values are not
// load-bearing (no wire or bit encoding depends on them).
//
// In Kotlin: Swift's raw-value-less enum maps to an Int holder (CrossPlatformArchitecture.md
// Section 6.3). These are not bare-int currency across the cores (unlike
// EXC754_/CMP754_/RESIDUE_): they are accessed qualified, as InvalidCause.NAN_OPERAND,
// so the member names stay unprefixed. The values are sequential in declared order.

package com.decimal128.kotlin.internal.core

internal object InvalidCause {

    const val NAN_OPERAND = 0       // an operand was a NaN
    const val SNAN_OPERAND = 1      // an operand was an sNaN
    const val MAGNITUDE_SUBTRACTION_OF_INFINITIES = 2 // e.g., (+inf) + (-inf)
    const val MUL_ZERO_BY_INFINITY = 3 // e.g., 0 * inf
    const val DIV_ZERO_BY_ZERO = 4
    const val DIV_INF_BY_INF = 5
    const val DIV_BY_ZERO_IN_REMAINDER_OP = 6
    const val INF_NUMERATOR_IN_REMAINDER_OP = 7
    const val UNABLE_TO_SCALE = 8
    const val PARSE_MALFORMED = 9
    const val PARSE_EMPTY_STRING = 10
    const val PARSE_DOUBLE_DOT = 11
    const val PARSE_INVALID_UNDERSCORE_LOCATION = 12
    const val PARSE_NO_EXPONENT_DIGIT = 13
    const val PARSE_UNEXPECTED_CHAR = 14
    const val PARSE_NO_COEFFICIENT_DIGIT = 15
    const val PARSE_COEFFICIENT_EXCEEDS_MAX_PRECISION = 16
    const val PARSE_VALUE_OUT_OF_RANGE = 17
    const val PARSE_NON_DIGIT_AFTER_NAN = 18
    const val PARSE_NAN_PAYLOAD_TOO_LONG = 19
    const val SQUARE_ROOT_OF_NEG_FINITE_NON_ZERO = 20 // e.g., sqrt(-1)
    const val SQUARE_ROOT_OF_NEG_INFINITY = 21
    const val LOG_OF_NEG_VALUE = 22
    const val LOG_OF_NEG_NUMBER = 23
    const val POWER_OF_NEG_BASE_NON_INTEGER_EXPONENT = 24
    const val COMPOUND_X_LT_NEG_ONE = 25
    const val COMPOUND_ARGS_INVALID = 26
    const val ROOTN_BAD_ARGS = 27
    const val QUANTUM_SCALE_OUT_OF_RANGE = 28
    const val QUANTIZE_RESULT_WOULD_EXCEED_PRECISION = 29
    const val QUANTIZE_EXACTLY_ONE_OPERAND_IS_INFINITE = 30
    const val QUANTUM_OF_NON_FINITE = 31
    const val DIV_INT_OVERFLOWS_COEFFICIENT = 32 // e.g. 10^34 / 10^-16
    const val CONVERT_NON_FINITE_TO_INTEGER = 33
    const val OUTSIDE_DOMAIN = 34 // e.g. acosh(0.5), atanh(2)
    const val OTHER = 35
}
