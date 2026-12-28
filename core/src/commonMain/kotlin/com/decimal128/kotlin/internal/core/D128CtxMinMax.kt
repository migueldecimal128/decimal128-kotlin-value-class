// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION

// Context-aware IEEE 754-2019 Section 5.3.1 min/max. The quiet forms (d128_minimum,
// d128_maximum, ...) raise no flags. The _ctx forms add flag observability: they check
// the inputs before dispatching to the quiet form and record invalidOperation on ctx
// when either operand is a signaling NaN, then return the quiet form's result (a
// quieted NaN per IEEE).

internal fun d128_minimum_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_minimum(x, y)
}

internal fun d128_maximum_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_maximum(x, y)
}

internal fun d128_minimumNumber_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_minimumNumber(x, y)
}

internal fun d128_maximumNumber_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_maximumNumber(x, y)
}

internal fun d128_minimumMagnitude_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_minimumMagnitude(x, y)
}

internal fun d128_maximumMagnitude_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_maximumMagnitude(x, y)
}

internal fun d128_minimumMagnitudeNumber_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_minimumMagnitudeNumber(x, y)
}

internal fun d128_maximumMagnitudeNumber_ctx(x: Decimal128, y: Decimal128, ctx: Context): Decimal128 {
    if (d128_isSignaling(x) || d128_isSignaling(y)) {
        ctx.flags.set(EXC754_INVALID_OPERATION)
    }
    return d128_maximumMagnitudeNumber(x, y)
}
