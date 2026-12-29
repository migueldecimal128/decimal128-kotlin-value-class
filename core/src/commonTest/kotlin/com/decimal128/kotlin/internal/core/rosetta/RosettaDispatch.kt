// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.math.d128_log_ctx
import com.decimal128.kotlin.internal.math.d128_log10_ctx
import com.decimal128.kotlin.internal.math.d128_logp1_ctx
import com.decimal128.kotlin.internal.math.d128_log2p1_ctx
import com.decimal128.kotlin.internal.math.d128_log10p1_ctx
import com.decimal128.kotlin.internal.math.d128_expm1_ctx
import com.decimal128.kotlin.internal.math.d128_exp10m1_ctx
import com.decimal128.kotlin.internal.math.d128_exp2_ctx
import com.decimal128.kotlin.internal.math.d128_exp2m1_ctx
import com.decimal128.kotlin.internal.math.d128_log2_ctx
import com.decimal128.kotlin.internal.math.d128_rSqrt_ctx
import com.decimal128.kotlin.internal.math.d128_hypot_ctx
import com.decimal128.kotlin.internal.math.d128_powr_ctx
import com.decimal128.kotlin.internal.math.d128_pow_ctx
import com.decimal128.kotlin.internal.math.d128_pown_ctx
import com.decimal128.kotlin.internal.math.d128_rootn_ctx
import com.decimal128.kotlin.internal.print.d128_format
import com.decimal128.kotlin.internal.print.d128_formatInto
import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.FORMAT_COEFFICIENT_QEXP
import com.decimal128.kotlin.internal.print.FORMAT_INTEL_LIBBID
import com.decimal128.kotlin.internal.print.FORMAT_ENGINEERING
import com.decimal128.kotlin.internal.print.FORMAT_EXPONENTIAL
import com.decimal128.kotlin.internal.math.d128_exp10_ctx
import com.decimal128.kotlin.internal.math.d128_exp_ctx
import com.decimal128.kotlin.internal.math.d128_compound_ctx
import com.decimal128.kotlin.internal.interchange.d128_from_bid64
import com.decimal128.kotlin.internal.interchange.d128_from_dpd64
import com.decimal128.kotlin.internal.core.*
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_EQ
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_GT
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_LT
import com.decimal128.kotlin.internal.core.Comparison754.CMP754_UNORDERED

// Rosetta — stage-2 dispatch (Rosetta.md §6, §7). One shared when whose entire
// vocabulary is CanonicalOp. Each arm decodes the operands it needs through the
// dialect, runs the library call, and builds a DispatchResult carrying BOTH
// observed and expected as a same-kind ResultValue. The when is an EXPRESSION
// over the enum, so a new canonical op without an arm is a compile error.
object RosettaDispatch {

    // ----- Operand decode (live ctx, left-to-right) -----

    // Decode operand `i` to Decimal128 on the LIVE ctx (dectest accumulates parse-time
    // flags in operand order, so arms call this left-to-right).
    private fun op(tc: RosettaCase, ctx: Context, i: Int): Decimal128 {
        return RosettaDialect.decodeOperand(tc.operands[i], tc.source, ctx)
    }

    // Decode operand `i` as an int (scaleB's second operand is a shift count).
    // Clamped to Int: Intel's scalbln passes n up to +-2^63, and every |n| beyond
    // ~12,300 already overflows or underflows, so clamping never changes a result.
    private fun opInt(tc: RosettaCase, i: Int): Int {
        val n = tc.operands[i].toLongOrNull() ?: return 0
        return n.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    // Parse a decimal64 operand written as a 16-hex word (optionally bracketed,
    // "[XXXXXXXXXXXXXXXX]") to its raw bits as a Long. This is OP-SPECIFIC: the
    // generic decoder expects a 32-hex/#dpd/decimal form and would misparse a
    // 16-hex word.
    private fun opHex64(tc: RosettaCase, i: Int): Long {
        return tc.operands[i].trim('[', ']').toULong(16).toLong()
    }

    // ----- Result builders (wrap observed + parse expected, by kind) -----

    private fun decUnary(tc: RosettaCase, observed: Decimal128): DispatchResult {
        return DispatchResult(
            ResultValue.Dec(observed),
            ResultValue.Dec(RosettaDialect.decodeExpectedDec(tc.resultStr, tc.source))
        )
    }

    private fun decBinary(tc: RosettaCase, observed: Decimal128, x: Decimal128, y: Decimal128): DispatchResult {
        var exp = RosettaDialect.decodeExpectedDec(tc.resultStr, tc.source)
        if (tc.source == Source.INTEL) {
            exp = RosettaIntelNormalize.nanBinary(x, y, exp)
        }
        return DispatchResult(ResultValue.Dec(observed), ResultValue.Dec(exp))
    }

    // The addend that makes fma compute the cairo `*-` (a*b - c): -c, except that
    // a NaN c propagates unchanged (CairoVectorsWorkOrder.md D-1 (a); 754-2019
    // §6.3 leaves a NaN result's sign unspecified, and the corpus expects the
    // operand's).
    fun fmsAddend(c: Decimal128): Decimal128 = if (d128_isNaN(c)) c else d128_negate(c)

    private fun decTernary(tc: RosettaCase, observed: Decimal128, x: Decimal128, y: Decimal128, z: Decimal128): DispatchResult {
        var exp = RosettaDialect.decodeExpectedDec(tc.resultStr, tc.source)
        if (tc.source == Source.INTEL) {
            exp = RosettaIntelNormalize.nanTernary(x, y, z, exp)
        }
        return DispatchResult(ResultValue.Dec(observed), ResultValue.Dec(exp))
    }

    private fun decNumber(tc: RosettaCase, observed: Decimal128, x: Decimal128, y: Decimal128, isMax: Boolean): DispatchResult {
        var exp = RosettaDialect.decodeExpectedDec(tc.resultStr, tc.source)
        if (tc.source == Source.INTEL) {
            exp = RosettaIntelNormalize.nanBinary(x, y, exp)
            exp = RosettaIntelNormalize.number(x, y, exp, isMax)
        }
        return DispatchResult(ResultValue.Dec(observed), ResultValue.Dec(exp))
    }

    private fun boolResult(tc: RosettaCase, observed: Boolean): DispatchResult {
        return DispatchResult(
            ResultValue.BoolVal(observed),
            ResultValue.BoolVal(tc.resultStr == "1")
        )
    }

    private fun intResult(tc: RosettaCase, observed: Long): DispatchResult {
        return DispatchResult(
            ResultValue.IntVal(observed),
            ResultValue.IntVal(parseLongOrMin(tc.resultStr))
        )
    }

    private fun parseLongOrMin(s: String): Long {
        return s.toLongOrNull() ?: Long.MIN_VALUE
    }

    // A UInt64-returning arm. Expected values can exceed Long.MAX_VALUE (e.g.
    // Intel's 2^63 invalid sentinel), so parse as ULong and carry the bit pattern
    // in the IntVal payload; equality is bit-exact. On an out-of-range/invalid
    // input our core returns 0 while Intel returns 2^63 (= Long.MIN_VALUE bit
    // pattern) -- the sentinel is implementation-defined, so RosettaCompare's
    // invalid allowance treats the value as don't-care once the 'i' flag is set.
    private fun uintResult(tc: RosettaCase, observed: Long): DispatchResult {
        return DispatchResult(
            ResultValue.IntVal(observed),
            ResultValue.IntVal(parseULongOrMin(tc.resultStr))
        )
    }

    private fun parseULongOrMin(s: String): Long {
        return s.toULongOrNull()?.toLong() ?: Long.MIN_VALUE
    }

    private fun cmpResult(tc: RosettaCase, observed: Int): DispatchResult {
        return DispatchResult(
            ResultValue.Cmp(observed),
            ResultValue.Cmp(parseCmp(tc.resultStr))
        )
    }

    private fun strResult(tc: RosettaCase, observed: String): DispatchResult {
        return DispatchResult(
            ResultValue.Str(observed),
            ResultValue.Str(tc.resultStr)
        )
    }

    // A format op: d128_format's text, after checking that d128_formatInto writes the same
    // bytes (at a non-zero offset, 64 bytes of room). A mismatch prefixes INTO-MISMATCH:,
    // which fails the case.
    private fun fmtResult(tc: RosettaCase, x: Decimal128, style: Int): DispatchResult {
        val s = d128_format(x, style)
        val buf = ByteArray(3 + 64)
        val end = d128_formatInto(buf, 3, x, style)
        val into = buf.decodeToString(3, end)
        return strResult(tc, if (into == s) s else "INTO-MISMATCH:" + s)
    }

    // Parse a compare-op result column to a Comparison754 code. dectest spells it
    // "-1"/"0"/"1" or a NaN form (→ unordered); the dqCanonical file encodes the
    // result as a #DPD bit pattern, which we decode and classify.
    private fun parseCmp(s: String): Int {
        val t = RosettaText.trim(s)
        if (RosettaText.hasPrefix(t, "#")) {
            val d = RosettaDialect.decodeExpectedDec(t, Source.DECTEST)
            if (d128_isNaN(d)) {
                return CMP754_UNORDERED
            }
            if (d128_isZero(d)) {
                return CMP754_EQ
            }
            return if (d128_isSignMinus(d)) CMP754_LT else CMP754_GT
        }
        return when (t) {
            "-1" -> CMP754_LT
            "0" -> CMP754_EQ
            "1" -> CMP754_GT
            else -> CMP754_UNORDERED // any NaN form
        }
    }

    // ----- Dispatch -----

    internal fun run(tc: RosettaCase, ctx: Context): DispatchResult {
        return when (tc.canonicalOp) {

            // Decimal128-returning arithmetic
            CanonicalOp.d128_add_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_add_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_subtract_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_subtract_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_multiply_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_multiply_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_divide_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_divide_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_fma_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                val z = op(tc, ctx, 2)
                decTernary(tc, d128_fma_ctx(x, y, z, ctx), x, y, z)
            }
            CanonicalOp.d128_fms_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                val z = fmsAddend(op(tc, ctx, 2))
                decTernary(tc, d128_fma_ctx(x, y, z, ctx), x, y, z)
            }
            CanonicalOp.d128_sqrt_ctx -> decUnary(tc, d128_sqrt_ctx(op(tc, ctx, 0), ctx))

            // Unary predicates → Bool (no ctx; quiet)
            CanonicalOp.d128_isFinite -> boolResult(tc, d128_isFinite(op(tc, ctx, 0)))
            CanonicalOp.d128_isInf -> boolResult(tc, d128_isInfinite(op(tc, ctx, 0)))
            CanonicalOp.d128_isNaN -> boolResult(tc, d128_isNaN(op(tc, ctx, 0)))
            CanonicalOp.d128_isQNaN -> boolResult(tc, d128_isQuietNaN(op(tc, ctx, 0)))
            CanonicalOp.d128_isNormal -> boolResult(tc, d128_isNormal(op(tc, ctx, 0)))
            CanonicalOp.d128_isSignaling -> boolResult(tc, d128_isSignaling(op(tc, ctx, 0)))
            CanonicalOp.d128_isSigned -> boolResult(tc, d128_isSignMinus(op(tc, ctx, 0)))
            CanonicalOp.d128_isSubnormal -> boolResult(tc, d128_isSubnormal(op(tc, ctx, 0)))
            CanonicalOp.d128_isZero -> boolResult(tc, d128_isZero(op(tc, ctx, 0)))

            // Binary compare predicates → Bool (ctx; quiet + signaling)
            CanonicalOp.d128_isEqual_ctx -> boolResult(tc, d128_isEqual_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isNotEqual_ctx -> boolResult(tc, d128_isNotEqual_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isGreater_ctx -> boolResult(tc, d128_isGreater_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isGreaterEqual_ctx -> boolResult(tc, d128_isGreaterEqual_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isGreaterUnordered_ctx ->
                boolResult(tc, d128_isGreaterUnordered_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isLess_ctx -> boolResult(tc, d128_isLess_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isLessEqual_ctx -> boolResult(tc, d128_isLessEqual_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isLessUnordered_ctx ->
                boolResult(tc, d128_isLessUnordered_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isNotGreater_ctx -> boolResult(tc, d128_isNotGreater_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isNotLess_ctx -> boolResult(tc, d128_isNotLess_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isOrdered_ctx -> boolResult(tc, d128_isOrdered_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isUnordered_ctx -> boolResult(tc, d128_isUnordered_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isGreaterSignaling_ctx ->
                boolResult(tc, d128_isGreaterSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isGreaterEqualSignaling_ctx ->
                boolResult(tc, d128_isGreaterEqualSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isGreaterUnorderedSignaling_ctx ->
                boolResult(tc, d128_isGreaterUnorderedSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isLessSignaling_ctx ->
                boolResult(tc, d128_isLessSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isLessEqualSignaling_ctx ->
                boolResult(tc, d128_isLessEqualSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isLessUnorderedSignaling_ctx ->
                boolResult(tc, d128_isLessUnorderedSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isNotGreaterSignaling_ctx ->
                boolResult(tc, d128_isNotGreaterSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_isNotLessSignaling_ctx ->
                boolResult(tc, d128_isNotLessSignaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))

            // Total order → Bool (no ctx)
            CanonicalOp.d128_totalOrder -> boolResult(tc, d128_isTotallyOrdered(op(tc, ctx, 0), op(tc, ctx, 1)))
            CanonicalOp.d128_totalOrderMag -> boolResult(tc, d128_isTotallyOrderedMag(op(tc, ctx, 0), op(tc, ctx, 1)))

            // Compare → Comparison754
            CanonicalOp.d128_compare_ctx -> cmpResult(tc, d128_cmp754Quiet_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))
            CanonicalOp.d128_compareSignaling_ctx ->
                cmpResult(tc, d128_cmp754Signaling_ctx(op(tc, ctx, 0), op(tc, ctx, 1), ctx))

            // Total-order compare → Int -1/0/1
            CanonicalOp.d128_compareTotal -> intResult(tc, d128_cmpTotal(op(tc, ctx, 0), op(tc, ctx, 1)).toLong())
            CanonicalOp.d128_compareTotalMag -> intResult(tc, d128_cmpTotalMag(op(tc, ctx, 0), op(tc, ctx, 1)).toLong())

            // Decimal128-returning unary (no ctx)
            CanonicalOp.d128_abs -> decUnary(tc, d128_abs(op(tc, ctx, 0)))
            CanonicalOp.d128_copy -> decUnary(tc, d128_copy(op(tc, ctx, 0)))
            CanonicalOp.d128_negate -> decUnary(tc, d128_negate(op(tc, ctx, 0)))
            CanonicalOp.d128_stripTrailingZeros -> decUnary(tc, d128_stripTrailingZeros(op(tc, ctx, 0), 99))
            CanonicalOp.d128_apply_ctx -> decUnary(tc, op(tc, ctx, 0)) // identity round-trip (parse re-encodes)

            // Decimal128-returning binary (no ctx)
            CanonicalOp.d128_copySign -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_copySign(x, y), x, y)
            }

            // Decimal128-returning unary (ctx / ctxnull)
            CanonicalOp.d128_exp_ctx -> decUnary(tc, d128_exp_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_exp10_ctx -> decUnary(tc, d128_exp10_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_log_ctx -> decUnary(tc, d128_log_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_log10_ctx -> decUnary(tc, d128_log10_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_logp1_ctx -> decUnary(tc, d128_logp1_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_log2p1_ctx -> decUnary(tc, d128_log2p1_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_log10p1_ctx -> decUnary(tc, d128_log10p1_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_expm1_ctx -> decUnary(tc, d128_expm1_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_exp10m1_ctx -> decUnary(tc, d128_exp10m1_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_exp2_ctx -> decUnary(tc, d128_exp2_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_exp2m1_ctx -> decUnary(tc, d128_exp2m1_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_log2_ctx -> decUnary(tc, d128_log2_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_rSqrt_ctx -> decUnary(tc, d128_rSqrt_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_hypot_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_hypot_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_powr_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_powr_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_logB_ctxnull -> decUnary(tc, d128_logB_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_nextUp_ctxnull -> decUnary(tc, d128_nextUp_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_nextDown_ctxnull -> decUnary(tc, d128_nextDown_ctxnull(op(tc, ctx, 0), ctx))

            // Round-to-integral → Decimal128 (ctx)
            CanonicalOp.d128_roundToIntegralSignalInexact ->
                decUnary(tc, d128_roundToIntegralSignalInexact(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_round_integral_nearest_even ->
                decUnary(tc, d128_roundToIntegralTiesToEven_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_round_integral_nearest_away ->
                decUnary(tc, d128_roundToIntegralTiesToAway_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_round_integral_zero ->
                decUnary(tc, d128_roundToIntegralTowardZero_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_round_integral_positive ->
                decUnary(tc, d128_roundToIntegralTowardPositive_ctx(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_round_integral_negative ->
                decUnary(tc, d128_roundToIntegralTowardNegative_ctx(op(tc, ctx, 0), ctx))

            // Decimal128-returning binary (ctx)
            CanonicalOp.d128_quantize_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_quantize_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_remainderNear_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_remainderNear_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_remainderTrunc_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_remainderTrunc_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_divideInteger_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_divideInteger_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_scaleB_ctxnull -> decUnary(tc, d128_scaleB_ctxnull(op(tc, ctx, 0), opInt(tc, 1), ctx))
            CanonicalOp.d128_pown_ctx -> decUnary(tc, d128_pown_ctx(op(tc, ctx, 0), opInt(tc, 1), ctx))
            CanonicalOp.d128_pow_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_pow_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_rootn_ctx -> decUnary(tc, d128_rootn_ctx(op(tc, ctx, 0), opInt(tc, 1), ctx))
            CanonicalOp.d128_compound_ctx -> decUnary(tc, d128_compound_ctx(op(tc, ctx, 0), opInt(tc, 1), ctx))

            // min/max — *Number forms (number-cohort normalize for Intel)
            CanonicalOp.d128_maximumNumber_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decNumber(tc, d128_maximumNumber_ctx(x, y, ctx), x, y, true)
            }
            CanonicalOp.d128_minimumNumber_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decNumber(tc, d128_minimumNumber_ctx(x, y, ctx), x, y, false)
            }
            CanonicalOp.d128_maximumMagnitudeNumber_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decNumber(tc, d128_maximumMagnitudeNumber_ctx(x, y, ctx), x, y, true)
            }
            CanonicalOp.d128_minimumMagnitudeNumber_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decNumber(tc, d128_minimumMagnitudeNumber_ctx(x, y, ctx), x, y, false)
            }

            // min/max — propagate (NaN-propagating) forms (native-only coverage)
            CanonicalOp.d128_minimum_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_minimum_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_maximum_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_maximum_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_minimumMagnitude_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_minimumMagnitude_ctx(x, y, ctx), x, y)
            }
            CanonicalOp.d128_maximumMagnitude_ctx -> {
                val x = op(tc, ctx, 0)
                val y = op(tc, ctx, 1)
                decBinary(tc, d128_maximumMagnitude_ctx(x, y, ctx), x, y)
            }

            // → Int64 conversions (ctx)
            CanonicalOp.d128_to_int64_rnint -> intResult(tc, d128_toInt64TiesToEven_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_rninta -> intResult(tc, d128_toInt64TiesToAway_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_ceil -> intResult(tc, d128_toInt64TowardPositive_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_floor -> intResult(tc, d128_toInt64TowardNegative_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_int -> intResult(tc, d128_toInt64TowardZero_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_xrnint -> intResult(tc, d128_toInt64TiesToEvenSignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_xrninta -> intResult(tc, d128_toInt64TiesToAwaySignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_xceil -> intResult(tc, d128_toInt64TowardPositiveSignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_xfloor -> intResult(tc, d128_toInt64TowardNegativeSignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_int64_xint -> intResult(tc, d128_toInt64TowardZeroSignalInexact_ctxnull(op(tc, ctx, 0), ctx))

            // → Int (quantum exponent / class)
            CanonicalOp.d128_quantexp -> intResult(tc, d128_quantumInt_ctxnull(op(tc, ctx, 0), ctx).toLong())
            CanonicalOp.d128_ieeeClass -> {
                // Intel spells the class as its 0..9 code; dectest as a name.
                val cls = d128_ieeeClass(op(tc, ctx, 0))
                if (tc.source == Source.DECTEST) strResult(tc, dectestClassName(cls))
                else intResult(tc, cls.toLong())
            }

            // → String formatting
            CanonicalOp.d128_toString -> fmtResult(tc, op(tc, ctx, 0), FORMAT_AUTO)
            CanonicalOp.d128_toEngString -> fmtResult(tc, op(tc, ctx, 0), FORMAT_ENGINEERING)
            CanonicalOp.d128_toExpString -> fmtResult(tc, op(tc, ctx, 0), FORMAT_EXPONENTIAL)
            CanonicalOp.d128_toRawString -> fmtResult(tc, op(tc, ctx, 0), FORMAT_COEFFICIENT_QEXP)
            CanonicalOp.d128_toIntelLibbidString -> fmtResult(tc, op(tc, ctx, 0), FORMAT_INTEL_LIBBID)

            // sameQuantum → Bool
            CanonicalOp.d128_sameQuantum -> boolResult(tc, d128_isSameQuantum(op(tc, ctx, 0), op(tc, ctx, 1)))

            // decimal → unsigned int64 — the full directed family (5 directions ×
            // {quiet, signal-inexact}), mirroring the signed → int64 arms.
            CanonicalOp.d128_to_uint64_rnint -> uintResult(tc, d128_toUInt64TiesToEven_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_rninta -> uintResult(tc, d128_toUInt64TiesToAway_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_ceil -> uintResult(tc, d128_toUInt64TowardPositive_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_floor -> uintResult(tc, d128_toUInt64TowardNegative_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_int -> uintResult(tc, d128_toUInt64TowardZero_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_xrnint -> uintResult(tc, d128_toUInt64TiesToEvenSignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_xrninta -> uintResult(tc, d128_toUInt64TiesToAwaySignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_xceil -> uintResult(tc, d128_toUInt64TowardPositiveSignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_xfloor -> uintResult(tc, d128_toUInt64TowardNegativeSignalInexact_ctxnull(op(tc, ctx, 0), ctx))
            CanonicalOp.d128_to_uint64_xint -> uintResult(tc, d128_toUInt64TowardZeroSignalInexact_ctxnull(op(tc, ctx, 0), ctx))

            // Range predicates (quiet Bool, no ctx) + square (unary ctx). Native-corpus only.
            CanonicalOp.d128_fitsInt64 -> boolResult(tc, d128_fitsInt64(op(tc, ctx, 0)))
            CanonicalOp.d128_fitsUInt64 -> boolResult(tc, d128_fitsUInt64(op(tc, ctx, 0)))
            CanonicalOp.d128_square_ctx -> decUnary(tc, d128_square_ctx(op(tc, ctx, 0), ctx))

            // decimal64 -> decimal128 widening decode (exact). The operand is a
            // 16-hex bid64/dpd64 word parsed op-specifically (not the generic decode).
            CanonicalOp.d128_from_bid64 -> decUnary(tc, d128_from_bid64(opHex64(tc, 0)))
            CanonicalOp.d128_from_dpd64 -> decUnary(tc, d128_from_dpd64(opHex64(tc, 0)))

            // decimal character sequence -> decimal128 (strict parse). Native-only.
            // The operand is the RAW string — taken verbatim, NOT through the dialect
            // decoder (a failure case is deliberately un-decodable). A `FAIL` result
            // token asserts d128_parse rejects it (observed "did it parse" must be
            // false, i.e. expected resultStr != "1"); otherwise the parsed value is
            // compared bitwise against the decoded expected. A null on a success line
            // is an impl error that mismatches the (finite/non-finite) expected via
            // the sNaN0 poison, which never collides with an authored expected except
            // a literal sNaN, which is acceptable.
            CanonicalOp.d128_parse -> {
                val parsed = d128_parse(tc.operands[0])
                if (tc.resultStr == "FAIL") boolResult(tc, parsed != null)
                else decUnary(tc, parsed ?: D128_SNAN0)
            }

            // Intel-only conversions (RosettaCoveragePartitionWorkOrder.md Phase 1).
            CanonicalOp.d128_fromInt64 -> decUnary(tc, d128_fromInt64(tc.operands[0].toLong()))
            CanonicalOp.d128_fromUInt64 -> decUnary(tc, d128_fromUInt64(tc.operands[0].toULong().toLong()))
            CanonicalOp.d128_parse_ctx -> {
                // Rounding parse: rounds to 34 digits in the case's mode, raises
                // flags. A rejected string yields NaN (+ invalid).
                val parsed = d128_parse_ctx(tc.operands[0], ctx)
                decUnary(tc, parsed ?: D128_QNAN0)
            }
            CanonicalOp.d128_roundToIntegral_ctx -> {
                val x = op(tc, ctx, 0)
                when (RosettaRender.round(tc.rounding)) {
                    ROUND_TOWARD_NEGATIVE -> decUnary(tc, d128_roundToIntegralTowardNegative_ctx(x, ctx))
                    ROUND_TOWARD_POSITIVE -> decUnary(tc, d128_roundToIntegralTowardPositive_ctx(x, ctx))
                    ROUND_TOWARD_ZERO -> decUnary(tc, d128_roundToIntegralTowardZero_ctx(x, ctx))
                    ROUND_TIES_TO_AWAY -> decUnary(tc, d128_roundToIntegralTiesToAway_ctx(x, ctx))
                    ROUND_TIES_TO_EVEN -> decUnary(tc, d128_roundToIntegralTiesToEven_ctx(x, ctx))
                    else -> decUnary(tc, d128_roundToIntegralSignalInexact(x, ctx))
                }
            }
            CanonicalOp.d128_toInt64SignalInexact_ctx -> {
                val x = op(tc, ctx, 0)
                when (RosettaRender.round(tc.rounding)) {
                    ROUND_TOWARD_NEGATIVE -> intResult(tc, d128_toInt64TowardNegativeSignalInexact_ctxnull(x, ctx))
                    ROUND_TOWARD_POSITIVE -> intResult(tc, d128_toInt64TowardPositiveSignalInexact_ctxnull(x, ctx))
                    ROUND_TOWARD_ZERO -> intResult(tc, d128_toInt64TowardZeroSignalInexact_ctxnull(x, ctx))
                    ROUND_TIES_TO_AWAY -> intResult(tc, d128_toInt64TiesToAwaySignalInexact_ctxnull(x, ctx))
                    ROUND_TIES_TO_EVEN -> intResult(tc, d128_toInt64TiesToEvenSignalInexact_ctxnull(x, ctx))
                    else -> intResult(tc, d128_toInt64SignalInexact_rnd_ctxnull(x, ctx.round, ctx))
                }
            }
        }
    }

    // dectest's class names, indexed by the IEEE class code (Intel's
    // bid128_class numbering: 0 sNaN ... 9 +Infinity).
    private fun dectestClassName(cls: Int): String = when (cls) {
        0 -> "sNaN"
        1 -> "NaN"
        2 -> "-Infinity"
        3 -> "-Normal"
        4 -> "-Subnormal"
        5 -> "-Zero"
        6 -> "+Zero"
        7 -> "+Subnormal"
        8 -> "+Normal"
        9 -> "+Infinity"
        else -> "?class $cls"
    }
}
