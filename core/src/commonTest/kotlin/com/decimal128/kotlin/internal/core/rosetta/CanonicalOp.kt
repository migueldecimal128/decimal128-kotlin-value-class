// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

// Rosetta — the canonical operation enum (stage-2 dispatch key; Rosetta.md §6, §13).
//
// Stage-1 (the per-source include maps) resolves a native operator token to one
// CanonicalOp; stage-2 (RosettaDispatch) switches on the enum. The exhaustive
// when makes a new op without a dispatch arm a COMPILE error, not a runtime
// "no arm".
//
// The case identifiers ARE the canonical function-name mnemonics; `name` is the
// identity map and `byName` is the inverse, used by the native parser. The
// integer ordinals are NOT load-bearing.
enum class CanonicalOp {

    // Decimal128-returning arithmetic (ctx)
    d128_add_ctx,
    d128_subtract_ctx,
    d128_multiply_ctx,
    d128_divide_ctx,
    d128_fma_ctx,
    d128_sqrt_ctx,

    // Unary predicates → Bool (quiet, no ctx)
    d128_isFinite,
    d128_isInf,
    d128_isNaN,
    d128_isQNaN,
    d128_isNormal,
    d128_isSignaling,
    d128_isSigned,
    d128_isSubnormal,
    d128_isZero,

    // Binary compare predicates → Bool (ctx)
    d128_isEqual_ctx,
    d128_isNotEqual_ctx,
    d128_isGreater_ctx,
    d128_isGreaterEqual_ctx,
    d128_isGreaterUnordered_ctx,
    d128_isLess_ctx,
    d128_isLessEqual_ctx,
    d128_isLessUnordered_ctx,
    d128_isNotGreater_ctx,
    d128_isNotLess_ctx,
    d128_isOrdered_ctx,
    d128_isUnordered_ctx,
    d128_isGreaterSignaling_ctx,
    d128_isGreaterEqualSignaling_ctx,
    d128_isGreaterUnorderedSignaling_ctx,
    d128_isLessSignaling_ctx,
    d128_isLessEqualSignaling_ctx,
    d128_isLessUnorderedSignaling_ctx,
    d128_isNotGreaterSignaling_ctx,
    d128_isNotLessSignaling_ctx,

    // Total order → Bool (no ctx)
    d128_totalOrder,
    d128_totalOrderMag,

    // Compare → Comparison754 / Int
    d128_compare_ctx,
    d128_compareSignaling_ctx,
    d128_compareTotal,
    d128_compareTotalMag,

    // Decimal128-returning unary (no ctx)
    d128_abs,
    d128_copy,
    d128_negate,
    d128_stripTrailingZeros,
    d128_apply_ctx,

    // Decimal128-returning binary (no ctx)
    d128_copySign,

    // Decimal128-returning unary (ctx)
    d128_exp_ctx,
    d128_exp10_ctx,
    d128_log_ctx,
    d128_log10_ctx,
    d128_logp1_ctx,
    d128_log2p1_ctx,
    d128_log10p1_ctx,
    d128_expm1_ctx,
    d128_exp10m1_ctx,
    d128_exp2_ctx,
    d128_exp2m1_ctx,
    d128_log2_ctx,
    d128_rSqrt_ctx,
    d128_hypot_ctx,
    d128_powr_ctx,
    d128_logB_ctxnull,
    d128_nextUp_ctxnull,
    d128_nextDown_ctxnull,

    // Round-to-integral → Decimal128 (ctx)
    d128_roundToIntegralSignalInexact,
    d128_round_integral_nearest_even,
    d128_round_integral_nearest_away,
    d128_round_integral_zero,
    d128_round_integral_positive,
    d128_round_integral_negative,

    // Decimal128-returning binary (ctx)
    d128_quantize_ctx,
    d128_remainderNear_ctx,
    d128_remainderTrunc_ctx,
    d128_divideInteger_ctx,
    d128_scaleB_ctxnull,
    d128_pown_ctx,
    d128_pow_ctx,
    d128_rootn_ctx,
    d128_compound_ctx,

    // min/max — *Number forms (number-cohort)
    d128_maximumNumber_ctx,
    d128_minimumNumber_ctx,
    d128_maximumMagnitudeNumber_ctx,
    d128_minimumMagnitudeNumber_ctx,

    // min/max — propagate (NaN-propagating) forms
    d128_minimum_ctx,
    d128_maximum_ctx,
    d128_minimumMagnitude_ctx,
    d128_maximumMagnitude_ctx,

    // → Int64 conversions (ctx)
    d128_to_int64_rnint,
    d128_to_int64_rninta,
    d128_to_int64_ceil,
    d128_to_int64_floor,
    d128_to_int64_int,
    d128_to_int64_xrnint,
    d128_to_int64_xrninta,
    d128_to_int64_xceil,
    d128_to_int64_xfloor,
    d128_to_int64_xint,

    // → Int (quantum exponent / class)
    d128_quantexp,
    d128_ieeeClass,

    // → String formatting
    d128_toString,
    d128_toEngString,
    d128_toExpString,
    d128_toRawString,
    d128_toIntelLibbidString,

    // sameQuantum → Bool
    d128_sameQuantum,

    // → UInt64 conversions (ctx) — the full directed unsigned family, mirroring
    // the signed → Int64 set one-to-one
    d128_to_uint64_rnint,
    d128_to_uint64_rninta,
    d128_to_uint64_ceil,
    d128_to_uint64_floor,
    d128_to_uint64_int,
    d128_to_uint64_xrnint,
    d128_to_uint64_xrninta,
    d128_to_uint64_xceil,
    d128_to_uint64_xfloor,
    d128_to_uint64_xint,

    // Range predicates (quiet Bool) + square (unary ctx). Native-corpus only.
    d128_fitsInt64,
    d128_fitsUInt64,
    d128_square_ctx,

    // decimal64 -> decimal128 widening decode (exact). Native-corpus only; the
    // operand is a 16-hex decimal64 word parsed op-specifically (not the generic
    // decoder, which expects a 32-hex/#dpd/decimal form).
    d128_from_bid64,
    d128_from_dpd64,

    // decimal character sequence -> decimal128 (strict parse). Native-corpus only.
    // The operand is the RAW string; a `FAIL` result asserts the strict parser
    // (d128_parse / Decimal128.parse) rejects it.
    d128_parse,

    // Intel-only conversions (RosettaCoveragePartitionWorkOrder.md Phase 1):
    // fromInt64/fromUInt64 exact; parse_ctx = rounding parse with flags;
    // roundToIntegral_ctx / toInt64SignalInexact_ctx take their direction from
    // the case's rounding mode.
    d128_fromInt64,
    d128_fromUInt64,
    d128_parse_ctx,
    d128_roundToIntegral_ctx,
    d128_toInt64SignalInexact_ctx,
    // Cairo `*-`, the fused a*b - c. Test-only: not a core or wrapper entry
    // point. The arms compose it from fma (CairoVectorsWorkOrder.md C-4, D-1).
    d128_fms_ctx;

    // Operand count every case of this op must carry (Rosetta.md §9, R-7).
    // An explicit `when` so it ports verbatim.
    fun arity(): Int = when (this) {
        d128_fma_ctx, d128_fms_ctx -> 3
        d128_add_ctx, d128_subtract_ctx, d128_multiply_ctx, d128_divide_ctx,
        d128_isEqual_ctx, d128_isNotEqual_ctx, d128_isGreater_ctx, d128_isGreaterEqual_ctx,
        d128_isGreaterUnordered_ctx, d128_isLess_ctx, d128_isLessEqual_ctx,
        d128_isLessUnordered_ctx, d128_isNotGreater_ctx, d128_isNotLess_ctx,
        d128_isOrdered_ctx, d128_isUnordered_ctx, d128_isGreaterSignaling_ctx,
        d128_isGreaterEqualSignaling_ctx, d128_isGreaterUnorderedSignaling_ctx,
        d128_isLessSignaling_ctx, d128_isLessEqualSignaling_ctx,
        d128_isLessUnorderedSignaling_ctx, d128_isNotGreaterSignaling_ctx,
        d128_isNotLessSignaling_ctx,
        d128_totalOrder, d128_totalOrderMag,
        d128_compare_ctx, d128_compareSignaling_ctx, d128_compareTotal, d128_compareTotalMag,
        d128_copySign,
        d128_quantize_ctx, d128_remainderNear_ctx, d128_remainderTrunc_ctx,
        d128_divideInteger_ctx, d128_scaleB_ctxnull,
        d128_pown_ctx, d128_pow_ctx, d128_rootn_ctx, d128_compound_ctx,
        d128_hypot_ctx, d128_powr_ctx,
        d128_maximumNumber_ctx, d128_minimumNumber_ctx,
        d128_maximumMagnitudeNumber_ctx, d128_minimumMagnitudeNumber_ctx,
        d128_minimum_ctx, d128_maximum_ctx, d128_minimumMagnitude_ctx, d128_maximumMagnitude_ctx,
        d128_sameQuantum -> 2
        else -> 1
    }

    companion object {
        private val BY_NAME: Map<String, CanonicalOp> = entries.associateBy { it.name }

        // Resolve a canonical-name string to its CanonicalOp, or null if unknown.
        // Used by the native parser, whose tokens are canonical names.
        fun byName(name: String): CanonicalOp? = BY_NAME[name]
    }
}
