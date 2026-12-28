// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.*

/**
 * The IEEE 754 class of a [Decimal128] value.
 *
 * Kotlin's standard library has no `FloatingPointClassification` analog (the type
 * the Swift reference reuses), so the wrapper defines its own enum. [code]
 * mirrors the core's `CLASS_*` codes exactly -- and since they equal the ordinals,
 * the mapping is a direct index, no `when` (WrapperLayer.md Section 4.9).
 */
enum class DecimalClass(val code: Int) {
    SIGNALING_NAN(CLASS_SIGNALING_NAN),
    QUIET_NAN(CLASS_QUIET_NAN),
    NEGATIVE_INFINITY(CLASS_NEGATIVE_INFINITY),
    NEGATIVE_NORMAL(CLASS_NEGATIVE_NORMAL),
    NEGATIVE_SUBNORMAL(CLASS_NEGATIVE_SUBNORMAL),
    NEGATIVE_ZERO(CLASS_NEGATIVE_ZERO),
    POSITIVE_ZERO(CLASS_POSITIVE_ZERO),
    POSITIVE_SUBNORMAL(CLASS_POSITIVE_SUBNORMAL),
    POSITIVE_NORMAL(CLASS_POSITIVE_NORMAL),
    POSITIVE_INFINITY(CLASS_POSITIVE_INFINITY);

    companion object {
        /** The class whose [code] equals [code] (codes are dense 0-9 = ordinal). */
        fun fromCode(code: Int): DecimalClass = entries[code]
    }
}

/** The IEEE 754 class of this value. */
val Decimal128.decimalClass: DecimalClass
    get() = DecimalClass.fromCode(d128_ieeeClass(this))
