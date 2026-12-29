// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.rosetta.CanonicalOp
import com.decimal128.kotlin.internal.core.rosetta.RosettaCase
import com.decimal128.kotlin.internal.core.rosetta.RosettaCompare
import com.decimal128.kotlin.internal.core.rosetta.RosettaDialect
import com.decimal128.kotlin.internal.core.rosetta.RosettaIntelNormalize
import com.decimal128.kotlin.internal.core.rosetta.RosettaShared
import com.decimal128.kotlin.internal.core.rosetta.Source

//
// Rosetta — public-wrapper variant.
//
// Drives the SAME corpora (dectest, fptest, Intel) through the public
// `Decimal128` API instead of the package-internal Core. Reuses the neutral
// `RosettaCase` + the existing corpus parsers (copied into this module's test
// set); only the dispatch + comparison differ:
//
//   - operands  -> public construction: Decimal128.fromBid128/fromDpd128 for hex,
//                  ctx.parseOrNaN for dectest decimals (round + flag on parse),
//                  String.toDecimal128OrNaN() elsewhere, + Q/S NaN literals.
//                  Expected-value compare uses String.toDecimal128OrNull().
//   - operation -> public `Decimal128` methods, flag-tracked via `DecimalContext`.
//   - result    -> compared by rendered string / cohort BID pattern / Long /
//                  DecimalComparison; flags via `DecimalFlags`.
//
// Intel expected values go through the core runner's Intel expectation-normalize
// (NaN payload, min/max Number cohort) by reference before the compare
// (WrapperIntelNormalizeWorkOrder.md WN-1/WN-2), so every Intel line is checked
// exactly. fptest trap-enabled lines are un-wrapped by the core runner's trap
// un-wrap by reference (WrapperSkipParityWorkOrder.md WS-1/WS-2), and every other
// line the core runner checks is checked here too, so the only skips are the
// shared dectest/Intel skip lists, counted, never failed.
//
object WrapperRosetta {

    class Outcome {
        var passed = 0
        var failed = 0
        var skipped = 0
        val failures = ArrayList<String>()
        val skipReasons = HashMap<String, Int>()
        // Every failure, counted by canonical op (not capped).
        val failedByOp = HashMap<String, Int>()

        fun fail(tc: RosettaCase) {
            failed += 1
            failedByOp[tc.canonicalOp.name] = (failedByOp[tc.canonicalOp.name] ?: 0) + 1
        }

        fun skip(reason: String) {
            skipped += 1
            skipReasons[reason] = (skipReasons[reason] ?: 0) + 1
        }
    }

    // MARK: - Run

    fun run(cases: List<RosettaCase>): Outcome {
        val out = Outcome()
        for (tc in cases) evaluate(tc, out)
        return out
    }

    private fun evaluate(tc: RosettaCase, out: Outcome) {
        // The shared per-line skips (resources/rosetta/<source>.skip), the same
        // ones the Core harness applies, counted by reason tag.
        val tag = RosettaShared.skipTag(tc)
        if (tag != null) {
            out.skip(tag); return
        }

        val rounding = roundingByName(tc.rounding)
        if (rounding == null) {
            out.skip("rounding:${tc.rounding}"); return
        }

        // Operands decode through `ctx.parseOrNaN` (see `decode`): an over-precision
        // literal rounds by `rounding` and raises its parse flags into `ctx`,
        // exactly as the IEEE convertFromDecimalCharacter step would.
        val ctx = DecimalContext(rounding)

        when (val plan = dispatch(tc, ctx, rounding)) {
            is Plan.Skip -> out.skip(plan.why)
            is Plan.Dec -> compareDec(tc, plan.v, plan.style, ctx, plan.checkFlags, out)
            is Plan.DecRnd -> compareDecRnd(tc, plan.ctxResult, plan.rndResult, ctx, plan.checkFlags, out)
            is Plan.BoolR -> compareBool(tc, plan.v, ctx, plan.checkFlags, out)
            is Plan.Cmp -> compareCmp(tc, plan.v, ctx, plan.checkFlags, out)
            is Plan.IntR -> compareInt(tc, plan.v, ctx, plan.checkFlags, out)
            is Plan.UIntR -> compareUInt(tc, plan.v, ctx, plan.checkFlags, out)
            is Plan.Fail -> {
                out.fail(tc)
                if (out.failures.size < 25) out.failures.add(plan.why)
            }
            is Plan.Pass -> out.passed += 1
        }
    }

    // MARK: - Dispatch result

    private sealed class Plan {
        class Dec(val v: Decimal128, val style: DecimalStyle, val checkFlags: Boolean) : Plan()
        // A rounding-bearing op evaluated through BOTH the `_ctx` (flag-tracking) and
        // the `_rnd` (flag-free, direction-on-`Rounding`) wrapper surfaces. The two
        // must be bit-identical (they forward to the same core body); the `_ctx` result
        // then carries the usual value/flags check against expected.
        class DecRnd(val ctxResult: Decimal128, val rndResult: Decimal128, val checkFlags: Boolean) : Plan()
        class BoolR(val v: Boolean, val checkFlags: Boolean) : Plan()
        class Cmp(val v: DecimalComparison, val checkFlags: Boolean) : Plan()
        class IntR(val v: Long, val checkFlags: Boolean) : Plan()
        // An unsigned int64 result. The value is the UNSIGNED bit pattern in a Long
        // (expected values reach 2^64-1 and Intel's 2^63 invalid sentinel).
        class UIntR(val v: Long, val checkFlags: Boolean) : Plan()
        class Skip(val why: String) : Plan()
        // A hard failure with a ready-made message (e.g. a wrapper predicate method
        // disagreeing with the three-way reduction it must equal).
        class Fail(val why: String) : Plan()
        // An unconditional pass — for ops (like a `FAIL`-expecting strict parse) whose
        // check is satisfied entirely inside `dispatch`, with nothing to compare.
        object Pass : Plan()
    }

    // MARK: - Operand decoding

    /** Decode an operand/value string to a `Decimal128`, or `null` to skip a form
     *  this MVP cannot express. With a `ctx`, decimal literals parse the IEEE way
     *  (`parseOrNaN`); without one (result/expected decoding) the parse is
     *  context-free. */
    private fun decode(s: String, ctx: DecimalContext? = null): Decimal128? {
        if (s == "Q") return Decimal128.NAN
        if (s == "S") return Decimal128.SIGNALING_NAN
        if (s.startsWith("#")) {                       // dectest DPD-hex operand
            val hl = hexToHiLo(s.substring(1)) ?: return null
            return Decimal128.fromDpd128(hl.first, hl.second)
        }
        if (s.startsWith("[")) {                       // Intel BID-hex operand
            val hl = bidHexToHiLo(s) ?: return null
            return Decimal128.fromBid128(hl.first, hl.second)
        }
        val t = stripQuotes(s)
        return if (ctx != null) ctx.parseOrNaN(t) else t.toDecimal128OrNaN()
    }

    /** Parse up to 32 hex digits (no prefix) to a (hi64, lo64) `Long` pair. */
    private fun hexToHiLo(hex: String): Pair<Long, Long>? {
        if (hex.isEmpty() || hex.length > 32) return null
        val padded = hex.padStart(32, '0')
        val hi = padded.substring(0, 16).toULongOrNull(16) ?: return null
        val lo = padded.substring(16, 32).toULongOrNull(16) ?: return null
        return Pair(hi.toLong(), lo.toLong())
    }

    /** Parse Intel's bracketed BID form — `[hi,lo]` (two 16-hex words) or
     *  `[hex32]` (one ≤32-hex value) — to a (hi64, lo64) `Long` pair. */
    private fun bidHexToHiLo(s: String): Pair<Long, Long>? {
        if (!(s.startsWith("[") && s.endsWith("]"))) return null
        val parts = s.substring(1, s.length - 1).split(",")
        return when (parts.size) {
            2 -> {
                val hi = parts[0].toULongOrNull(16) ?: return null
                val lo = parts[1].toULongOrNull(16) ?: return null
                Pair(hi.toLong(), lo.toLong())
            }
            1 -> hexToHiLo(parts[0])
            else -> null
        }
    }

    private fun stripQuotes(s: String): String =
        if (s.length >= 2 && s.startsWith("'") && s.endsWith("'")) s.substring(1, s.length - 1) else s

    /** Parse a decimal64 operand written as a 16-hex word (optionally bracketed)
     *  to its raw bits as a `Long`, or `null` if malformed. */
    private fun hex64(s: String): Long? = s.trim('[', ']').toULongOrNull(16)?.toLong()

    // MARK: - The op switch (public API only)

    private fun dispatch(tc: RosettaCase, ctx: DecimalContext, rnd: Rounding): Plan {
        val op = tc.canonicalOp

        // Binary arithmetic (flag-tracked) — modifier-as-receiver: the context is
        // the receiver, operands are parameters (WrapperLayer.md §11).
        if (op == CanonicalOp.d128_add_ctx) return bin(tc, ctx) { a, b -> ctx.add(a, b) }
        if (op == CanonicalOp.d128_subtract_ctx) return bin(tc, ctx) { a, b -> ctx.subtract(a, b) }
        if (op == CanonicalOp.d128_multiply_ctx) return bin(tc, ctx) { a, b -> ctx.multiply(a, b) }
        if (op == CanonicalOp.d128_divide_ctx) return bin(tc, ctx) { a, b -> ctx.divide(a, b) }

        // Ternary FMA: corpus order is fma(a, b, c) = a*b + c. Cross-checked through
        // the `_rnd` surface (`Rounding.fma`) as well as `_ctx`.
        if (op == CanonicalOp.d128_fma_ctx) {
            val a = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val b = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val c = decode(opAt(tc, 2), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.fma(a, b, c), rnd.fma(a, b, c), true)
        }
        // Cairo `*-` (a*b - c), test-only: composed from the public fma with -c,
        // except that a NaN c propagates unchanged (CairoVectorsWorkOrder.md C-4,
        // D-1 (a)). Cross-checked through `_rnd` as the fma arm is.
        if (op == CanonicalOp.d128_fms_ctx) {
            val a = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val b = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val c = decode(opAt(tc, 2), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val nc = if (c.isNaN()) c else -c
            return Plan.DecRnd(ctx.fma(a, b, nc), rnd.fma(a, b, nc), true)
        }

        // Unary math (flag-tracked `_ctx`, cross-checked against `_rnd`).
        if (op == CanonicalOp.d128_sqrt_ctx) return unRnd(tc, ctx, { ctx.sqrt(it) }, { rnd.sqrt(it) })
        if (op == CanonicalOp.d128_square_ctx) return unRnd(tc, ctx, { ctx.square(it) }, { rnd.square(it) })
        if (op == CanonicalOp.d128_exp_ctx) return unRnd(tc, ctx, { ctx.exp(it) }, { rnd.exp(it) })
        if (op == CanonicalOp.d128_exp10_ctx) return unRnd(tc, ctx, { ctx.exp10(it) }, { rnd.exp10(it) })
        if (op == CanonicalOp.d128_log_ctx) return unRnd(tc, ctx, { ctx.log(it) }, { rnd.log(it) })
        if (op == CanonicalOp.d128_log10_ctx) return unRnd(tc, ctx, { ctx.log10(it) }, { rnd.log10(it) })
        if (op == CanonicalOp.d128_logp1_ctx) return unRnd(tc, ctx, { ctx.logp1(it) }, { rnd.logp1(it) })
        if (op == CanonicalOp.d128_log2p1_ctx) return unRnd(tc, ctx, { ctx.log2p1(it) }, { rnd.log2p1(it) })
        if (op == CanonicalOp.d128_log10p1_ctx) return unRnd(tc, ctx, { ctx.log10p1(it) }, { rnd.log10p1(it) })
        if (op == CanonicalOp.d128_expm1_ctx) return unRnd(tc, ctx, { ctx.expm1(it) }, { rnd.expm1(it) })
        if (op == CanonicalOp.d128_exp10m1_ctx) return unRnd(tc, ctx, { ctx.exp10m1(it) }, { rnd.exp10m1(it) })
        if (op == CanonicalOp.d128_exp2_ctx) return unRnd(tc, ctx, { ctx.exp2(it) }, { rnd.exp2(it) })
        if (op == CanonicalOp.d128_exp2m1_ctx) return unRnd(tc, ctx, { ctx.exp2m1(it) }, { rnd.exp2m1(it) })
        if (op == CanonicalOp.d128_log2_ctx) return unRnd(tc, ctx, { ctx.log2(it) }, { rnd.log2(it) })
        if (op == CanonicalOp.d128_rSqrt_ctx) return unRnd(tc, ctx, { ctx.rSqrt(it) }, { rnd.rSqrt(it) })

        // Round-to-integral (flag-tracked on the context, then the quiet directed
        // forms on the Rounding direction).
        if (op == CanonicalOp.d128_roundToIntegralSignalInexact) return un(tc, ctx) { ctx.roundToIntegral(it) }
        if (op == CanonicalOp.d128_round_integral_nearest_even) return un(tc, ctx, false) { Rounding.TIES_TO_EVEN.roundToIntegral(it) }
        if (op == CanonicalOp.d128_round_integral_nearest_away) return un(tc, ctx, false) { Rounding.TIES_TO_AWAY.roundToIntegral(it) }
        if (op == CanonicalOp.d128_round_integral_zero) return un(tc, ctx, false) { Rounding.TOWARD_ZERO.roundToIntegral(it) }
        if (op == CanonicalOp.d128_round_integral_positive) return un(tc, ctx, false) { Rounding.TOWARD_POSITIVE.roundToIntegral(it) }
        if (op == CanonicalOp.d128_round_integral_negative) return un(tc, ctx, false) { Rounding.TOWARD_NEGATIVE.roundToIntegral(it) }

        // Remainder / integer division (flag-tracked).
        if (op == CanonicalOp.d128_remainderNear_ctx) return bin(tc, ctx, true) { a, b -> ctx.remainderNear(a, b) }
        if (op == CanonicalOp.d128_remainderTrunc_ctx) return bin(tc, ctx, true) { a, b -> ctx.remainderTrunc(a, b) }
        if (op == CanonicalOp.d128_divideInteger_ctx) return bin(tc, ctx, true) { a, b -> ctx.integerDivided(a, b) }

        // min/max "Number" forms (NaN-ignoring, flag-tracked).
        if (op == CanonicalOp.d128_minimumNumber_ctx) return bin(tc, ctx, true) { a, b -> ctx.minimumNumber(a, b) }
        if (op == CanonicalOp.d128_maximumNumber_ctx) return bin(tc, ctx, true) { a, b -> ctx.maximumNumber(a, b) }
        if (op == CanonicalOp.d128_minimumMagnitudeNumber_ctx) return bin(tc, ctx, true) { a, b -> ctx.minimumMagnitudeNumber(a, b) }
        if (op == CanonicalOp.d128_maximumMagnitudeNumber_ctx) return bin(tc, ctx, true) { a, b -> ctx.maximumMagnitudeNumber(a, b) }

        // min/max NaN-propagating forms (flag-tracked): a signaling NaN operand
        // raises invalidOperation into the context, identical to the "Number" forms.
        if (op == CanonicalOp.d128_minimum_ctx) return bin(tc, ctx, true) { a, b -> ctx.minimum(a, b) }
        if (op == CanonicalOp.d128_maximum_ctx) return bin(tc, ctx, true) { a, b -> ctx.maximum(a, b) }
        if (op == CanonicalOp.d128_minimumMagnitude_ctx) return bin(tc, ctx, true) { a, b -> ctx.minimumMagnitude(a, b) }
        if (op == CanonicalOp.d128_maximumMagnitude_ctx) return bin(tc, ctx, true) { a, b -> ctx.maximumMagnitude(a, b) }

        // stripTrailingZeros (quiet) and logB (flag-tracked).
        if (op == CanonicalOp.d128_stripTrailingZeros) return un(tc, ctx, false) { it.strippingTrailingZeros() }
        if (op == CanonicalOp.d128_logB_ctxnull) return un(tc, ctx, true) { ctx.logB(it) }

        // Classification (Int code) and quantum exponent (Int).
        if (op == CanonicalOp.d128_ieeeClass) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            if (tc.source == Source.DECTEST) {
                // dectest spells the class as a name ("+Normal", "sNaN", ...).
                val got = dectestClassName(x.decimalClass.code)
                return if (got == tc.resultStr) Plan.Pass else Plan.Fail("class: got $got want ${tc.resultStr}")
            }
            return Plan.IntR(x.decimalClass.code.toLong(), false)
        }
        if (op == CanonicalOp.d128_quantexp) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.IntR(ctx.quantumExponent(x).toLong(), true)
        }

        // Convert to Int64 — 5 directions × {quiet, signal-inexact}. Each op fixes
        // the direction; with flags wanted, that is a context whose `rounding` is
        // that direction (modifier-as-receiver — no rounding parameter, §11.2.3).
        if (op == CanonicalOp.d128_to_int64_rnint) { ctx.rounding = Rounding.TIES_TO_EVEN; return intOp(tc, ctx) { ctx.toInt64(it) } }
        if (op == CanonicalOp.d128_to_int64_rninta) { ctx.rounding = Rounding.TIES_TO_AWAY; return intOp(tc, ctx) { ctx.toInt64(it) } }
        if (op == CanonicalOp.d128_to_int64_ceil) { ctx.rounding = Rounding.TOWARD_POSITIVE; return intOp(tc, ctx) { ctx.toInt64(it) } }
        if (op == CanonicalOp.d128_to_int64_floor) { ctx.rounding = Rounding.TOWARD_NEGATIVE; return intOp(tc, ctx) { ctx.toInt64(it) } }
        if (op == CanonicalOp.d128_to_int64_int) { ctx.rounding = Rounding.TOWARD_ZERO; return intOp(tc, ctx) { ctx.toInt64(it) } }
        if (op == CanonicalOp.d128_to_int64_xrnint) { ctx.rounding = Rounding.TIES_TO_EVEN; return intOp(tc, ctx) { ctx.toInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_int64_xrninta) { ctx.rounding = Rounding.TIES_TO_AWAY; return intOp(tc, ctx) { ctx.toInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_int64_xceil) { ctx.rounding = Rounding.TOWARD_POSITIVE; return intOp(tc, ctx) { ctx.toInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_int64_xfloor) { ctx.rounding = Rounding.TOWARD_NEGATIVE; return intOp(tc, ctx) { ctx.toInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_int64_xint) { ctx.rounding = Rounding.TOWARD_ZERO; return intOp(tc, ctx) { ctx.toInt64SignalingInexact(it) } }

        // Convert to UInt64 — the unsigned twin of the above (5 directions ×
        // {quiet, signal-inexact}), driving the public Context.toUInt64 forms.
        if (op == CanonicalOp.d128_to_uint64_rnint) { ctx.rounding = Rounding.TIES_TO_EVEN; return uintOp(tc, ctx) { ctx.toUInt64(it) } }
        if (op == CanonicalOp.d128_to_uint64_rninta) { ctx.rounding = Rounding.TIES_TO_AWAY; return uintOp(tc, ctx) { ctx.toUInt64(it) } }
        if (op == CanonicalOp.d128_to_uint64_ceil) { ctx.rounding = Rounding.TOWARD_POSITIVE; return uintOp(tc, ctx) { ctx.toUInt64(it) } }
        if (op == CanonicalOp.d128_to_uint64_floor) { ctx.rounding = Rounding.TOWARD_NEGATIVE; return uintOp(tc, ctx) { ctx.toUInt64(it) } }
        if (op == CanonicalOp.d128_to_uint64_int) { ctx.rounding = Rounding.TOWARD_ZERO; return uintOp(tc, ctx) { ctx.toUInt64(it) } }
        if (op == CanonicalOp.d128_to_uint64_xrnint) { ctx.rounding = Rounding.TIES_TO_EVEN; return uintOp(tc, ctx) { ctx.toUInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_uint64_xrninta) { ctx.rounding = Rounding.TIES_TO_AWAY; return uintOp(tc, ctx) { ctx.toUInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_uint64_xceil) { ctx.rounding = Rounding.TOWARD_POSITIVE; return uintOp(tc, ctx) { ctx.toUInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_uint64_xfloor) { ctx.rounding = Rounding.TOWARD_NEGATIVE; return uintOp(tc, ctx) { ctx.toUInt64SignalingInexact(it) } }
        if (op == CanonicalOp.d128_to_uint64_xint) { ctx.rounding = Rounding.TOWARD_ZERO; return uintOp(tc, ctx) { ctx.toUInt64SignalingInexact(it) } }

        // Quantum.
        if (op == CanonicalOp.d128_quantize_ctx) return bin(tc, ctx, true) { a, b -> ctx.quantized(a, b) }
        if (op == CanonicalOp.d128_sameQuantum) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.BoolR(x.hasSameQuantum(y), false)
        }
        if (op == CanonicalOp.d128_scaleB_ctxnull) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            // Clamped to Int: Intel's scalbln passes n up to +-2^63; every |n|
            // beyond ~12,300 already overflows/underflows, so the result is the same.
            val n = stripQuotes(opAt(tc, 1)).toLongOrNull()
                ?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt()
                ?: return Plan.Skip("operand-form")
            return Plan.Dec(ctx.scaleB(x, byPowerOf10 = n), DecimalStyle.AUTOMATIC, true)
        }
        if (op == CanonicalOp.d128_pown_ctx) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val n = stripQuotes(opAt(tc, 1)).toIntOrNull() ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.pown(x, n), rnd.pown(x, n), true)
        }
        if (op == CanonicalOp.d128_pow_ctx) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.pow(x, y), rnd.pow(x, y), true)
        }
        if (op == CanonicalOp.d128_hypot_ctx) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.hypot(x, y), rnd.hypot(x, y), true)
        }
        if (op == CanonicalOp.d128_powr_ctx) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.powr(x, y), rnd.powr(x, y), true)
        }
        if (op == CanonicalOp.d128_rootn_ctx) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val n = stripQuotes(opAt(tc, 1)).toIntOrNull() ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.rootn(x, n), rnd.rootn(x, n), true)
        }
        if (op == CanonicalOp.d128_compound_ctx) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val n = stripQuotes(opAt(tc, 1)).toIntOrNull() ?: return Plan.Skip("operand-form")
            return Plan.DecRnd(ctx.compound(x, n), rnd.compound(x, n), true)
        }

        // Bit-level absolute value/negate — exactly the core's d128_abs/d128_negate.
        // The cases where these diverge from GDAS computational abs/minus are obsolete-
        // style and live in the shared resources/rosetta/dectest.skip, applied above.
        if (op == CanonicalOp.d128_abs) return un(tc, ctx, false) { it.absoluteValue }
        if (op == CanonicalOp.d128_negate) return un(tc, ctx, false) { -it }
        if (op == CanonicalOp.d128_copy) return un(tc, ctx, false) { it }
        // GDAS `apply` (round-to-context) is modelled as identity, as in the Core
        // harness: the rounding/flagging happens at parse time.
        if (op == CanonicalOp.d128_apply_ctx) return un(tc, ctx, false) { it }
        if (op == CanonicalOp.d128_nextUp_ctxnull) return un(tc, ctx, false) { it.nextUp() }
        if (op == CanonicalOp.d128_nextDown_ctxnull) return un(tc, ctx, false) { it.nextDown() }
        if (op == CanonicalOp.d128_copySign) {
            // copysign(x, y): magnitude of x, sign of y.
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.Dec(x.withSign(sign = y), DecimalStyle.AUTOMATIC, false)
        }

        // Classification predicates (no flags).
        if (op == CanonicalOp.d128_isFinite) return pred(tc, ctx) { it.isFinite() }
        if (op == CanonicalOp.d128_isInf) return pred(tc, ctx) { it.isInfinite() }
        if (op == CanonicalOp.d128_isNaN) return pred(tc, ctx) { it.isNaN() }
        if (op == CanonicalOp.d128_isQNaN) return pred(tc, ctx) { it.isNaN() && !it.isSignalingNaN }
        if (op == CanonicalOp.d128_isSignaling) return pred(tc, ctx) { it.isSignalingNaN }
        if (op == CanonicalOp.d128_isNormal) return pred(tc, ctx) { it.isNormal }
        if (op == CanonicalOp.d128_isSubnormal) return pred(tc, ctx) { it.isSubnormal }
        if (op == CanonicalOp.d128_isZero) return pred(tc, ctx) { it.isZero }
        if (op == CanonicalOp.d128_isSigned) return pred(tc, ctx) { it.isNegative }

        // Rounding-independent range predicates (no flags): does the value fit a
        // Long / ULong. Public `Decimal128.fitsInLong` / `fitsInULong`.
        if (op == CanonicalOp.d128_fitsInt64) return pred(tc, ctx) { it.fitsInLong }
        if (op == CanonicalOp.d128_fitsUInt64) return pred(tc, ctx) { it.fitsInULong }

        // decimal64 -> decimal128 widening decode (exact; no flags). The operand is
        // a 16-hex bid64/dpd64 word parsed op-specifically (not the generic operand
        // decode). Public `Decimal128.fromBid64` / `fromDpd64` take the raw Long bits.
        if (op == CanonicalOp.d128_from_bid64) {
            val bits = hex64(opAt(tc, 0)) ?: return Plan.Skip("operand-form")
            return Plan.Dec(Decimal128.fromBid64(bits), DecimalStyle.AUTOMATIC, false)
        }
        if (op == CanonicalOp.d128_from_dpd64) {
            val bits = hex64(opAt(tc, 0)) ?: return Plan.Skip("operand-form")
            return Plan.Dec(Decimal128.fromDpd64(bits), DecimalStyle.AUTOMATIC, false)
        }

        // Strict parse (decimal character sequence -> Decimal128) through the public
        // failable `Decimal128.parse`. Native-only; the operand is the RAW string (NOT
        // the generic `decode`), and a `FAIL` result asserts the parse returns null.
        // Intel-only conversions (RosettaCoveragePartitionWorkOrder.md Phase 1).
        // Integer operands are raw decimal strings, not the generic decode.
        if (op == CanonicalOp.d128_fromInt64) {
            val n = opAt(tc, 0).toLongOrNull() ?: return Plan.Skip("operand-form")
            return Plan.Dec(Decimal128(n), DecimalStyle.AUTOMATIC, false)
        }
        if (op == CanonicalOp.d128_fromUInt64) {
            val n = opAt(tc, 0).toULongOrNull() ?: return Plan.Skip("operand-form")
            return Plan.Dec(n.toDecimal128(), DecimalStyle.AUTOMATIC, false)
        }
        // Rounding parse: the context's direction, flags into the context.
        if (op == CanonicalOp.d128_parse_ctx) {
            return Plan.Dec(ctx.parseOrNaN(opAt(tc, 0)), DecimalStyle.AUTOMATIC, true)
        }
        // Quiet round-to-integral in the case's direction. The public quiet form
        // lives on Rounding and is flag-free, so only the value is checked.
        if (op == CanonicalOp.d128_roundToIntegral_ctx) { return un(tc, ctx, false) { rnd.roundToIntegral(it) } }
        // Convert to Int64, signaling inexact, in the case's direction (the
        // context already carries it).
        if (op == CanonicalOp.d128_toInt64SignalInexact_ctx) { return intOp(tc, ctx) { ctx.toInt64SignalingInexact(it) } }

        if (op == CanonicalOp.d128_parse) {
            val parsed = Decimal128.parse(opAt(tc, 0))
            if (tc.resultStr == "FAIL") {
                return if (parsed == null) Plan.Pass
                    else Plan.Fail("d128_parse: '${opAt(tc, 0)}' should have failed to parse")
            }
            val v = parsed
                ?: return Plan.Fail("d128_parse: '${opAt(tc, 0)}' unexpectedly failed to parse")
            return Plan.Dec(v, DecimalStyle.AUTOMATIC, false)
        }

        // Total order (no flags).
        if (op == CanonicalOp.d128_totalOrder) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.BoolR(x.isTotallyOrderedBelowOrEqualTo(y), false)
        }
        if (op == CanonicalOp.d128_totalOrderMag) {
            val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
            return Plan.BoolR(x.isTotallyOrderedByMagnitudeBelowOrEqualTo(y), false)
        }

        // IEEE comparison predicates (bool), derived from the three-way result.
        if (isQuietPredicateOp(op)) return predCmp(tc, false, ctx)
        if (isSignalingPredicateOp(op)) return predCmp(tc, true, ctx)

        // Three-way comparisons → DecimalComparison.
        if (op == CanonicalOp.d128_compare_ctx) return cmp(tc, ctx, true) { a, b -> ctx.comparePartial(a, b) }
        if (op == CanonicalOp.d128_compareSignaling_ctx) return cmp(tc, ctx, true) { a, b -> ctx.comparePartialSignaling(a, b) }
        if (op == CanonicalOp.d128_compareTotal) return cmp(tc, ctx, false) { a, b -> a.totalOrdering(b) }
        if (op == CanonicalOp.d128_compareTotalMag) return cmp(tc, ctx, false) { a, b -> a.totalMagnitudeOrdering(b) }

        // Formatting. The operand decode (parseOrNaN) already rounds an over-precision
        // literal and raises its flags into `ctx`, so these check flags too.
        if (op == CanonicalOp.d128_toString || op == CanonicalOp.d128_toEngString
            || op == CanonicalOp.d128_toExpString || op == CanonicalOp.d128_toRawString
            || op == CanonicalOp.d128_toIntelLibbidString) {
            val style = when (op) {
                CanonicalOp.d128_toEngString -> DecimalStyle.ENGINEERING
                CanonicalOp.d128_toExpString -> DecimalStyle.EXPONENTIAL
                CanonicalOp.d128_toRawString -> DecimalStyle.COEFFICIENT_EXPONENT
                CanonicalOp.d128_toIntelLibbidString -> DecimalStyle.INTEL_LIBBID
                else -> DecimalStyle.AUTOMATIC
            }
            return un(tc, ctx, true, style) { it }
        }

        return Plan.Skip("op:${op.name}")
    }

    // MARK: - Dispatch helpers

    /** The parse context for operands: only dectest follows GDAS
     *  convertFromDecimalCharacter (round + flag on parse). Intel/fptest operands
     *  use their source's own parse semantics, so they decode context-free. */
    private fun pctx(tc: RosettaCase, ctx: DecimalContext): DecimalContext? =
        if (tc.source == Source.DECTEST) ctx else null

    private fun opAt(tc: RosettaCase, i: Int): String =
        if (i < tc.operands.size) tc.operands[i] else ""

    private fun isFormatOp(op: CanonicalOp): Boolean =
        op == CanonicalOp.d128_toString || op == CanonicalOp.d128_toEngString ||
            op == CanonicalOp.d128_toExpString || op == CanonicalOp.d128_toRawString ||
            op == CanonicalOp.d128_toIntelLibbidString

    /// The case's operands decoded as the dispatch decodes Intel operands
    /// (context-free), for the Intel expectation-normalize.
    private fun intelOperands(tc: RosettaCase): List<Decimal128>? {
        val out = ArrayList<Decimal128>()
        var i = 0
        while (i < tc.operands.size) {
            val v = decode(opAt(tc, i)) ?: return null
            out.add(v)
            i += 1
        }
        return out
    }

    private fun un(
        tc: RosettaCase, ctx: DecimalContext, checkFlags: Boolean = true,
        style: DecimalStyle = DecimalStyle.AUTOMATIC, body: (Decimal128) -> Decimal128
    ): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        return Plan.Dec(body(x), style, checkFlags)
    }

    /**
     * A unary op evaluated through both wrapper surfaces: `_ctx` (flag-tracking) and
     * `_rnd` (flag-free, direction on `Rounding`). The two results must be
     * bit-identical; the `_ctx` result carries the value/flags check.
     */
    private fun unRnd(
        tc: RosettaCase, ctx: DecimalContext,
        body: (Decimal128) -> Decimal128, rndBody: (Decimal128) -> Decimal128
    ): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        return Plan.DecRnd(body(x), rndBody(x), true)
    }

    private fun bin(
        tc: RosettaCase, ctx: DecimalContext, checkFlags: Boolean = true,
        body: (Decimal128, Decimal128) -> Decimal128
    ): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        return Plan.Dec(body(x, y), DecimalStyle.AUTOMATIC, checkFlags)
    }

    private fun pred(tc: RosettaCase, ctx: DecimalContext, body: (Decimal128) -> Boolean): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        return Plan.BoolR(body(x), false)
    }

    /** Evaluate an IEEE comparison predicate two ways: (1) *derive* it from the
     *  three-way `comparePartial`/`comparePartialSignaling` result (the three-way call still runs so
     *  `ctx` accumulates flags — invalid on any NaN for the signaling family); and
     *  (2) *validate* the actual public wrapper predicate method (`x.isNotGreater(y)`,
     *  `ctx.isGreaterSignaling(x, y)`, …). The method must equal the derivation, and
     *  both are then checked against the corpus (value + flags). */
    private fun predCmp(tc: RosettaCase, signaling: Boolean, ctx: DecimalContext): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        val op = tc.canonicalOp
        val c = if (signaling) ctx.comparePartialSignaling(x, y) else ctx.comparePartial(x, y)
        val derived = predicateBool(c, op)
        val actual = if (signaling) signalingPredicate(op, ctx, x, y) else quietPredicate(op, x, y)
        if (actual != derived) {
            return Plan.Fail(
                "[${tc.source.label()}] ${op.name}: wrapper method = $actual but three-way reduction = $derived: ${tc.text}"
            )
        }
        return Plan.BoolR(actual, true)
    }

    /** The actual quiet wrapper predicate methods on the value type (flag-free). */
    private fun quietPredicate(op: CanonicalOp, x: Decimal128, y: Decimal128): Boolean = when (op) {
        CanonicalOp.d128_isEqual_ctx -> x.isEqual(y)
        CanonicalOp.d128_isNotEqual_ctx -> x.isNotEqual(y)
        CanonicalOp.d128_isLess_ctx -> x.isLess(y)
        CanonicalOp.d128_isLessEqual_ctx -> x.isLessThanOrEqualTo(y)
        CanonicalOp.d128_isGreater_ctx -> x.isGreater(y)
        CanonicalOp.d128_isGreaterEqual_ctx -> x.isGreaterThanOrEqualTo(y)
        CanonicalOp.d128_isUnordered_ctx -> x.isUnordered(y)
        CanonicalOp.d128_isNotGreater_ctx -> x.isNotGreater(y)
        CanonicalOp.d128_isNotLess_ctx -> x.isNotLess(y)
        CanonicalOp.d128_isOrdered_ctx -> x.isOrdered(y)
        CanonicalOp.d128_isGreaterUnordered_ctx -> x.isGreaterUnordered(y)
        CanonicalOp.d128_isLessUnordered_ctx -> x.isLessUnordered(y)
        else -> false
    }

    /** The actual signaling wrapper predicate methods on the context receiver (they
     *  raise invalidOperation into `ctx` on any NaN operand). */
    private fun signalingPredicate(op: CanonicalOp, ctx: DecimalContext, x: Decimal128, y: Decimal128): Boolean = when (op) {
        CanonicalOp.d128_isLessSignaling_ctx -> ctx.isLessSignaling(x, y)
        CanonicalOp.d128_isLessEqualSignaling_ctx -> ctx.isLessThanOrEqualToSignaling(x, y)
        CanonicalOp.d128_isGreaterSignaling_ctx -> ctx.isGreaterSignaling(x, y)
        CanonicalOp.d128_isGreaterEqualSignaling_ctx -> ctx.isGreaterThanOrEqualToSignaling(x, y)
        CanonicalOp.d128_isNotGreaterSignaling_ctx -> ctx.isNotGreaterSignaling(x, y)
        CanonicalOp.d128_isNotLessSignaling_ctx -> ctx.isNotLessSignaling(x, y)
        CanonicalOp.d128_isGreaterUnorderedSignaling_ctx -> ctx.isGreaterUnorderedSignaling(x, y)
        CanonicalOp.d128_isLessUnorderedSignaling_ctx -> ctx.isLessUnorderedSignaling(x, y)
        else -> false
    }

    private fun predicateBool(c: DecimalComparison, op: CanonicalOp): Boolean = when (op) {
        CanonicalOp.d128_isEqual_ctx -> c == DecimalComparison.EQUAL
        CanonicalOp.d128_isNotEqual_ctx -> c != DecimalComparison.EQUAL
        CanonicalOp.d128_isLess_ctx, CanonicalOp.d128_isLessSignaling_ctx -> c == DecimalComparison.ASCENDING
        CanonicalOp.d128_isLessEqual_ctx, CanonicalOp.d128_isLessEqualSignaling_ctx ->
            c == DecimalComparison.ASCENDING || c == DecimalComparison.EQUAL
        CanonicalOp.d128_isGreater_ctx, CanonicalOp.d128_isGreaterSignaling_ctx -> c == DecimalComparison.DESCENDING
        CanonicalOp.d128_isGreaterEqual_ctx, CanonicalOp.d128_isGreaterEqualSignaling_ctx ->
            c == DecimalComparison.DESCENDING || c == DecimalComparison.EQUAL
        CanonicalOp.d128_isNotGreater_ctx, CanonicalOp.d128_isNotGreaterSignaling_ctx -> c != DecimalComparison.DESCENDING
        CanonicalOp.d128_isNotLess_ctx, CanonicalOp.d128_isNotLessSignaling_ctx -> c != DecimalComparison.ASCENDING
        CanonicalOp.d128_isOrdered_ctx -> c != DecimalComparison.UNORDERED
        CanonicalOp.d128_isUnordered_ctx -> c == DecimalComparison.UNORDERED
        CanonicalOp.d128_isLessUnordered_ctx, CanonicalOp.d128_isLessUnorderedSignaling_ctx ->
            c == DecimalComparison.ASCENDING || c == DecimalComparison.UNORDERED
        CanonicalOp.d128_isGreaterUnordered_ctx, CanonicalOp.d128_isGreaterUnorderedSignaling_ctx ->
            c == DecimalComparison.DESCENDING || c == DecimalComparison.UNORDERED
        else -> false
    }

    private fun isQuietPredicateOp(op: CanonicalOp): Boolean = when (op) {
        CanonicalOp.d128_isEqual_ctx, CanonicalOp.d128_isNotEqual_ctx, CanonicalOp.d128_isGreater_ctx,
        CanonicalOp.d128_isGreaterEqual_ctx, CanonicalOp.d128_isGreaterUnordered_ctx, CanonicalOp.d128_isLess_ctx,
        CanonicalOp.d128_isLessEqual_ctx, CanonicalOp.d128_isLessUnordered_ctx, CanonicalOp.d128_isNotGreater_ctx,
        CanonicalOp.d128_isNotLess_ctx, CanonicalOp.d128_isOrdered_ctx, CanonicalOp.d128_isUnordered_ctx -> true
        else -> false
    }

    private fun isSignalingPredicateOp(op: CanonicalOp): Boolean = when (op) {
        CanonicalOp.d128_isGreaterSignaling_ctx, CanonicalOp.d128_isGreaterEqualSignaling_ctx,
        CanonicalOp.d128_isGreaterUnorderedSignaling_ctx, CanonicalOp.d128_isLessSignaling_ctx,
        CanonicalOp.d128_isLessEqualSignaling_ctx, CanonicalOp.d128_isLessUnorderedSignaling_ctx,
        CanonicalOp.d128_isNotGreaterSignaling_ctx, CanonicalOp.d128_isNotLessSignaling_ctx -> true
        else -> false
    }

    private fun cmp(
        tc: RosettaCase, ctx: DecimalContext, checkFlags: Boolean,
        body: (Decimal128, Decimal128) -> DecimalComparison
    ): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        val y = decode(opAt(tc, 1), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        return Plan.Cmp(body(x, y), checkFlags)
    }

    private fun intOp(tc: RosettaCase, ctx: DecimalContext, body: (Decimal128) -> Long): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        return Plan.IntR(body(x), true)
    }

    private fun uintOp(tc: RosettaCase, ctx: DecimalContext, body: (Decimal128) -> ULong): Plan {
        val x = decode(opAt(tc, 0), pctx(tc, ctx)) ?: return Plan.Skip("operand-form")
        // Carry the UNSIGNED bit pattern in a Long (compareUInt reparses expected
        // as ULong); values > Long.MAX_VALUE round-trip as negative Longs.
        return Plan.UIntR(body(x).toLong(), true)
    }

    // MARK: - Comparison

    /**
     * Verify the `_rnd` wrapper matches the `_ctx` wrapper bit-for-bit (they forward to
     * the same core `_rnd_ctxnull` body, so the flag-free result must equal the
     * flag-tracking one), then run the usual value/flags check on the `_ctx` result.
     * This is how the flag-free math surface is validated across every port from the
     * shared corpus — no new vectors required.
     */
    private fun compareDecRnd(
        tc: RosettaCase, ctxResult: Decimal128, rndResult: Decimal128, ctx: DecimalContext,
        checkFlags: Boolean, out: Outcome
    ) {
        if (!sameBid(ctxResult, rndResult)) {
            record(
                false, true, tc, ctx, out, "_rnd vs _ctx",
                rndResult.string(DecimalStyle.AUTOMATIC) + " (wrapper _rnd/_ctx diverge)",
                ctxResult.string(DecimalStyle.AUTOMATIC)
            )
            return
        }
        compareDec(tc, ctxResult, DecimalStyle.AUTOMATIC, ctx, checkFlags, out)
    }

    private fun compareDec(
        tc: RosettaCase, actual: Decimal128, style: DecimalStyle, ctx: DecimalContext,
        checkFlags: Boolean, out: Outcome
    ) {
        // fptest encodes results in a raw cohort form (`+coeff e exp`), not GDAS.
        if (tc.source == Source.FPTEST) {
            compareFptest(tc, actual, ctx, checkFlags, out); return
        }
        if (tc.source == Source.CAIRO) {
            compareCairo(tc, actual, ctx, out); return
        }

        val expected = stripQuotes(tc.resultStr)
        val shown = if (isFormatOp(tc.canonicalOp)) formatIntoChecked(actual, style) else actual.string(style)

        val valueOK: Boolean
        if (expected.startsWith("#") || expected.startsWith("[")) {
            // Hex-encoded result (dectest DPD / Intel BID). Compare by canonical
            // *value* (the canonical BID pattern), not raw bits.
            var want = decode(expected)
            if (want == null) { out.skip("result-form"); return }
            if (tc.source == Source.INTEL) {
                // Intel's first-NaN-wins payload and min/max Number cohort picks
                // → the library's, exactly as the core runner rewrites them.
                val operands = intelOperands(tc)
                if (operands == null) { out.skip("operand-form"); return }
                want = RosettaIntelNormalize.publicExpected(tc.canonicalOp, operands, want)
            }
            valueOK = sameBid(actual, want)
        } else if (expected == "Q") {
            valueOK = actual.isNaN() && !actual.isSignalingNaN
        } else if (expected == "S") {
            valueOK = actual.isSignalingNaN
        } else if (shown == expected) {
            valueOK = true
        } else if (isFormatOp(tc.canonicalOp)) {
            valueOK = false
        } else {
            val parsed = expected.toDecimal128OrNull()
            // Cohort fallback: some vectors echo the operand spelling rather than
            // canonical toString. Compare by cohort — value-exact, spelling-agnostic.
            valueOK = parsed != null &&
                parsed.string(DecimalStyle.COEFFICIENT_EXPONENT) == actual.string(DecimalStyle.COEFFICIENT_EXPONENT)
        }

        val flagsOK = !checkFlags || flagsMatch(tc, ctx)
        record(valueOK, flagsOK, tc, ctx, out, "value", shown, expected)
    }

    /** `x.string(style)`, after checking that `formatInto` writes the same text: with 64
     *  bytes of room (in place), with exactly the text's length (the scratch-and-copy
     *  branch), and with one byte too few (throws, buffer unchanged). Any difference
     *  returns the text prefixed with `INTO-MISMATCH:`, which fails the case. */
    private fun formatIntoChecked(x: Decimal128, style: DecimalStyle): String {
        val s = x.string(style)
        val len = s.encodeToByteArray().size
        val wide = ByteArray(5 + 64)
        val wideEnd = x.formatInto(style, wide, 5)
        var ok = wide.decodeToString(5, wideEnd) == s
        val exact = ByteArray(2 + len) { 0x7F }
        val exactEnd = x.formatInto(style, exact, 2)
        ok = ok && exactEnd == 2 + len && exact[0] == 0x7F.toByte() && exact[1] == 0x7F.toByte() &&
            exact.decodeToString(2, exactEnd) == s
        val short = ByteArray(2 + len - 1) { 0x7F }
        var threw = false
        try {
            x.formatInto(style, short, 2)
        } catch (e: IndexOutOfBoundsException) {
            threw = true
        }
        ok = ok && threw && short.all { it == 0x7F.toByte() }
        return if (ok) s else "INTO-MISMATCH:" + s
    }

    private fun compareCmp(
        tc: RosettaCase, actual: DecimalComparison, ctx: DecimalContext, checkFlags: Boolean, out: Outcome
    ) {
        val exp = stripQuotes(tc.resultStr)
        val want: DecimalComparison? = when {
            exp == "-1" -> DecimalComparison.ASCENDING
            exp == "0" -> DecimalComparison.EQUAL
            exp == "1" -> DecimalComparison.DESCENDING
            // GDAS `compare` returns "that NaN" for a NaN operand; the wrapper
            // reports `.unordered`. Match any NaN spelling, incl. DPD-hex NaN.
            exp.uppercase().contains("NAN") || exp.startsWith("Q") -> DecimalComparison.UNORDERED
            // dqCanonical spells the result as a DPD bit pattern (-1, 0, 1, or a
            // NaN): decode and classify by NaN / zero / sign, as the core does.
            exp.startsWith("#") -> {
                val hl = hexToHiLo(exp.substring(1))
                if (hl == null) {
                    null
                } else {
                    val d = Decimal128.fromDpd128(hl.first, hl.second)
                    when {
                        d.isNaN() -> DecimalComparison.UNORDERED
                        d.isZero -> DecimalComparison.EQUAL
                        d.isNegative -> DecimalComparison.ASCENDING
                        else -> DecimalComparison.DESCENDING
                    }
                }
            }
            else -> null
        }
        if (want == null) { out.skip("cmp-result:$exp"); return }

        val valueOK = actual == want
        val flagsOK = !checkFlags || flagsMatch(tc, ctx)
        record(valueOK, flagsOK, tc, ctx, out, "cmp", actual.toString(), "$exp→$want")
    }

    // MARK: - fptest comparison (raw cohort form)

    private fun compareFptest(
        tc: RosettaCase, actual: Decimal128, ctx: DecimalContext, checkFlags: Boolean, out: Outcome
    ) {
        val exp = stripQuotes(tc.resultStr)

        var valueOK: Boolean = when {
            exp == "#" -> true  // `#` = any value; flags still checked
            exp.startsWith("Q") -> actual.isNaN() && !actual.isSignalingNaN
            exp.startsWith("S") -> actual.isSignalingNaN
            exp == "+inf" -> actual.isInfinite() && !actual.isNegative
            exp == "-inf" -> actual.isInfinite() && actual.isNegative
            else -> fptestToCoefExp(exp) == actual.string(DecimalStyle.COEFFICIENT_EXPONENT)
        }

        var flagsOK = !checkFlags || flagsMatch(tc, ctx)  // flagsMatch u-strips for fptest

        // Trap-enabled overflow/underflow line: the expected value is the 1985
        // trap handler's (exponent offset by ±9216). Un-wrap it with the core
        // runner's un-wrap, assert the value, and skip the flag check (trapped
        // flags follow 1985 conventions) — exactly as the core runner does.
        if (!valueOK && exp != "#" && !tc.traps.isNullOrEmpty()) {
            val want = decode(fptestToCoefExp(exp))
            val unwrapped = if (want == null) null else RosettaCompare.publicTrapUnwrap(
                tc, actual, want, DecimalFlags.OVERFLOW in ctx.raisedFlags)
            if (unwrapped != null) {
                valueOK = sameBid(unwrapped, actual)
                flagsOK = true
            }
        }
        record(valueOK, flagsOK, tc, ctx, out, "value",
            actual.string(DecimalStyle.COEFFICIENT_EXPONENT), "$exp→${fptestToCoefExp(exp)}")
    }

    /** Convert an fptest finite result (`+coeff e exp`) to our `.coefficientExponent`
     *  spelling: drop the coefficient `+`, uppercase `e`→`E`, and sign a non-negative
     *  exponent with `+` (which our format always emits; fptest omits). */
    private fun fptestToCoefExp(s: String): String {
        var t = s.uppercase()
        if (t.startsWith("+")) t = t.substring(1)
        val eIdx = t.indexOf('E')
        if (eIdx >= 0) {
            val after = eIdx + 1
            if (after < t.length && t[after] != '-' && t[after] != '+') {
                t = t.substring(0, after) + "+" + t.substring(after)
            }
        }
        return t
    }

    private fun compareInt(
        tc: RosettaCase, actual: Long, ctx: DecimalContext, checkFlags: Boolean, out: Outcome
    ) {
        val exp = stripQuotes(tc.resultStr)
        val want = exp.toLongOrNull()
        if (want == null) { out.skip("int-result:$exp"); return }

        // An invalid conversion (NaN/∞/out-of-range) returns an unspecified
        // sentinel, so only the flag matters there; otherwise the value is exact.
        val valueOK = tc.expectedFlags.contains("i") || actual == want
        val flagsOK = !checkFlags || flagsMatch(tc, ctx)
        record(valueOK, flagsOK, tc, ctx, out, "int", actual.toString(), want.toString())
    }

    private fun compareUInt(
        tc: RosettaCase, actual: Long, ctx: DecimalContext, checkFlags: Boolean, out: Outcome
    ) {
        // Expected values can exceed Long.MAX_VALUE (up to 2^64-1, and Intel's 2^63
        // invalid sentinel), so parse as ULong. On an invalid conversion the
        // returned value is unspecified (our core returns 0, Intel a sentinel), so
        // only the flag matters there; otherwise the value is exact. `actual` and
        // `want` are both the UNSIGNED bit pattern in a Long, so `==` is bit-exact.
        val exp = stripQuotes(tc.resultStr)
        val want = exp.toULongOrNull()?.toLong()
        // Intel writes its 2^63 invalid sentinel signed (-9223372036854775808),
        // which isn't a ULong; once `i` is expected the value is don't-care.
        if (want == null && !tc.expectedFlags.contains("i")) { out.skip("uint-result:$exp"); return }

        val valueOK = tc.expectedFlags.contains("i") || actual == want
        val flagsOK = !checkFlags || flagsMatch(tc, ctx)
        record(valueOK, flagsOK, tc, ctx, out, "uint", actual.toULong().toString(), exp)
    }

    private fun compareBool(
        tc: RosettaCase, actual: Boolean, ctx: DecimalContext, checkFlags: Boolean, out: Outcome
    ) {
        val expected = stripQuotes(tc.resultStr)
        val want = when (expected) { "1" -> true; "0" -> false; else -> null }
        if (want == null) { out.skip("bool-result:$expected"); return }
        val valueOK = actual == want
        val flagsOK = !checkFlags || flagsMatch(tc, ctx)
        record(valueOK, flagsOK, tc, ctx, out, "bool", actual.toString(), want.toString())
    }

    private fun record(
        valueOK: Boolean, flagsOK: Boolean, tc: RosettaCase, ctx: DecimalContext, out: Outcome,
        kind: String, got: String, want: String
    ) {
        if (valueOK && flagsOK) {
            out.passed += 1
        } else {
            out.fail(tc)
            if (out.failures.size < 25) {
                out.failures.add(
                    "[${tc.source.label()}] ${tc.canonicalOp.name}: ${tc.text}\n" +
                        "    $kind: got $got want $want " + (if (valueOK) "(ok)" else "(MISMATCH)") + "\n" +
                        "    flags: got ${letters(ctx.raisedFlags)} want ${tc.expectedFlags} " +
                        (if (flagsOK) "(ok)" else "(MISMATCH)")
                )
            }
        }
    }

    // Cairo results are cohort-exact: compare the BID128 pattern against the core
    // runner's decode of the expected, and every flag including `u`
    // (CairoVectorsWorkOrder.md C-6, D-2 (a)). A trap column or `#` result is a
    // failure (C-3), as in the core runner.
    private fun compareCairo(tc: RosettaCase, actual: Decimal128, ctx: DecimalContext, out: Outcome) {
        val quirk = RosettaCompare.cairoQuirk(tc)
        val want = RosettaDialect.decodeExpectedDec(tc.resultStr, Source.CAIRO)
        val valueOK = (quirk == null) && sameBid(actual, want)
        val flagsOK = flagsMatch(tc, ctx)
        record(valueOK, flagsOK, tc, ctx, out, "value",
            actual.string(DecimalStyle.COEFFICIENT_EXPONENT) + (if (quirk != null) " [$quirk]" else ""), tc.resultStr)
    }

    private fun sameBid(a: Decimal128, b: Decimal128): Boolean {
        val ab = LongArray(2)
        val bb = LongArray(2)
        a.toBid128(ab)
        b.toBid128(bb)
        return ab[0] == bb[0] && ab[1] == bb[1]
    }

    // MARK: - Flags

    private fun flagsMatch(tc: RosettaCase, ctx: DecimalContext): Boolean {
        var expected = expectedFlags(tc.expectedFlags)
        var got = ctx.raisedFlags
        // fptest accommodates a tininess (underflow) divergence: strip `u` both
        // sides — but, as the core runner does, a `u` we raise that fptest
        // doesn't expect is a mismatch.
        if (tc.source == Source.FPTEST) {
            if (DecimalFlags.UNDERFLOW in got && DecimalFlags.UNDERFLOW !in expected) return false
            expected -= DecimalFlags.UNDERFLOW
            got -= DecimalFlags.UNDERFLOW
        }
        return got == expected
    }

    private fun expectedFlags(letters: String): DecimalFlags {
        var f = DecimalFlags.NONE
        for (ch in letters) {
            f += when (ch) {
                'x' -> DecimalFlags.INEXACT
                'u' -> DecimalFlags.UNDERFLOW
                'o' -> DecimalFlags.OVERFLOW
                'z' -> DecimalFlags.DIVISION_BY_ZERO
                'i' -> DecimalFlags.INVALID_OPERATION
                else -> DecimalFlags.NONE
            }
        }
        return f
    }

    private fun letters(f: DecimalFlags): String {
        val sb = StringBuilder()
        if (DecimalFlags.INEXACT in f) sb.append("x")
        if (DecimalFlags.UNDERFLOW in f) sb.append("u")
        if (DecimalFlags.OVERFLOW in f) sb.append("o")
        if (DecimalFlags.DIVISION_BY_ZERO in f) sb.append("z")
        if (DecimalFlags.INVALID_OPERATION in f) sb.append("i")
        return sb.toString()
    }

    // MARK: - Rounding names

    private fun roundingByName(name: String): Rounding? = when (name) {
        "TIES_TO_EVEN" -> Rounding.TIES_TO_EVEN
        "TIES_TO_AWAY" -> Rounding.TIES_TO_AWAY
        "TOWARD_ZERO" -> Rounding.TOWARD_ZERO
        "TOWARD_POSITIVE" -> Rounding.TOWARD_POSITIVE
        "TOWARD_NEGATIVE" -> Rounding.TOWARD_NEGATIVE
        "AWAY_FROM_ZERO" -> Rounding.AWAY_FROM_ZERO
        "05_UP" -> Rounding.ROUND_05_UP
        else -> null
    }

    // dectest's class names, indexed by the IEEE class code.
    private fun dectestClassName(code: Int): String = when (code) {
        0 -> "sNaN"
        1 -> "NaN"
        2 -> "-Infinity"
        3 -> "-Normal"
        4 -> "-Subnormal"
        5 -> "-Zero"
        6 -> "+Zero"
        7 -> "+Subnormal"
        8 -> "+Normal"
        else -> "+Infinity"
    }
}
