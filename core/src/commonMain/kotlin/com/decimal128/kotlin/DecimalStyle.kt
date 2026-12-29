// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.print.FORMAT_ENGINEERING
import com.decimal128.kotlin.internal.print.FORMAT_EXPONENTIAL
import com.decimal128.kotlin.internal.print.FORMAT_COEFFICIENT_QEXP
import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.FORMAT_INTEL_LIBBID
import com.decimal128.kotlin.internal.print.d128_format
import com.decimal128.kotlin.internal.print.d128_formatInto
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

/**
 * Writes this value's text in the given style into [dst] from [off] as ASCII bytes, and
 * returns the end index (`off` plus the text length). The text is the same as
 * [string]`(style)`; no terminator is written and nothing is allocated when [dst] has
 * 64 bytes of room.
 *
 * With at least 64 bytes of room from [off], the text is rendered in place, and bytes
 * between the returned index and `off + 64` may be overwritten. With less room it is
 * rendered into a 64-byte scratch and copied out, and nothing past the text is touched.
 *
 * @throws IndexOutOfBoundsException if [off] is outside `0..dst.size`, or the text does
 *   not fit in `dst.size - off` bytes; [dst] is then unchanged.
 */
fun Decimal128.formatInto(style: DecimalStyle, dst: ByteArray, off: Int): Int {
    if ((off < 0) || (off > dst.size)) {
        throw IndexOutOfBoundsException("offset " + off + " out of bounds for length " + dst.size)
    }
    if (dst.size - off >= 64) {
        return d128_formatInto(dst, off, this, style.code)
    }
    val scratch = ByteArray(64)
    val len = d128_formatInto(scratch, 0, this, style.code)
    if (len > dst.size - off) {
        throw IndexOutOfBoundsException("text of length " + len + " does not fit in " + (dst.size - off) + " bytes")
    }
    scratch.copyInto(dst, off, 0, len)
    return off + len
}
