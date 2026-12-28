// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.print.FORMAT_ENGINEERING
import com.decimal128.kotlin.internal.print.FORMAT_EXPONENTIAL
import com.decimal128.kotlin.internal.print.FORMAT_COEFFICIENT_QEXP
import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.FORMAT_INTEL_LIBBID
import com.decimal128.kotlin.internal.print.d128_format
import com.decimal128.kotlin.internal.core.*

/**
 * A textual-rendering style for `Decimal128.string`.
 *
 * The wrapper face of the core's `FORMAT_*` codes (CrossPlatformArchitecture.md Section 6.4, where
 * the concept is named `FormatStyle`); the raw values mirror the core ordering.
 */
enum class DecimalStyle(
    /** The core `FORMAT_*` code this style maps to (0-4). */
    val code: Int,
) {
    /**
     * GDAS "to-scientific-string": plain decimal when the adjusted exponent
     * allows, scientific otherwise. This is what [Decimal128.toString] uses.
     */
    AUTOMATIC(FORMAT_AUTO),

    /** Always exponential notation. */
    EXPONENTIAL(FORMAT_EXPONENTIAL),

    /** GDAS "to-engineering-string": exponent constrained to a multiple of 3. */
    ENGINEERING(FORMAT_ENGINEERING),

    /** Raw cohort form, `coefficient * 10^qExp` -- preserves exact internal state. */
    COEFFICIENT_EXPONENT(FORMAT_COEFFICIENT_QEXP),

    /**
     * The text of Intel libbid's `bid128_to_string`: the raw cohort form with a sign
     * always (`+123E-2`, `-0E+0`), and `+Inf`, `-Inf`, `+NaN`, `-NaN`, `+SNaN`, `-SNaN`
     * with no NaN payload.
     */
    INTEL_LIBBID(FORMAT_INTEL_LIBBID),
}

/** Renders this value in the given style. */
fun Decimal128.string(style: DecimalStyle = DecimalStyle.AUTOMATIC): String =
    d128_format(this, style.code)
