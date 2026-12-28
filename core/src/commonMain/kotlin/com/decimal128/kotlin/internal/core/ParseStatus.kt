// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// Internal status returned by the numeric parser, mapped to an InvalidCause / result
// by the caller. A diagnostic tag only; the integer values are not load-bearing.
//
// In Kotlin: like InvalidCause, an internal, qualified-access status (ParseStatus.SUCCESS),
// not bare-int currency, so the member names stay unprefixed; the values are
// sequential in declared order. Swift's raw-value-less enum maps to an Int holder
// (CrossPlatformArchitecture.md Section 6.3).

package com.decimal128.kotlin.internal.core

internal object ParseStatus {

    const val EMPTY_STRING = 0
    const val FAILURE_PARSING_INFINITY = 1
    const val FAILURE_PARSING_NAN = 2
    const val DOUBLE_DOT = 3
    const val NO_COEFFICIENT_DIGIT = 4
    const val NO_EXPONENT_DIGIT = 5
    const val UNEXPECTED_CHAR = 6
    const val INVALID_UNDERSCORE_LOCATION = 7
    const val INVALID_FORMAT = 8
    const val SUCCESS = 9
}
