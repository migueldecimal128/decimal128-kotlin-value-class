// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.d128_bitwiseEQ
import com.decimal128.kotlin.internal.core.d128_isFinite
import com.decimal128.kotlin.internal.core.d128_isNormal
import com.decimal128.kotlin.internal.core.d128_scaleB_ctxnull
import com.decimal128.kotlin.internal.core.Context

// Rosetta — result + flag reconciliation, with the source-gated quirk steps
// isolated here (Rosetta.md §8). The uniform default (dectest, intel, native):
// value by kind, flags by exact canonical string. fptest layers its trap-unwrap
// / u-strip / `#`-result rules on top.
object RosettaCompare {

    // Non-null detail only on failure: a human-readable reason for diagnostics.
    data class Verdict(val pass: Boolean, val detail: String?)

    // The d128 trap-handler wrapping bias (3·Emax/2).
    private const val TRAP_WRAP_BIAS = 9216

    internal fun reconcile(tc: RosettaCase, observed: ResultValue, expected: ResultValue, ctx: Context): Verdict {
        val observedFlags = ctx.flags.exceptionLetters()
        return when (tc.source) {
            Source.DECTEST, Source.INTEL, Source.NATIVE -> plain(tc, observed, expected, observedFlags)
            Source.FPTEST -> fptest(tc, observed, expected, observedFlags, ctx)
            Source.CAIRO -> {
                val quirk = cairoQuirk(tc)
                if (quirk != null) Verdict(false, quirk) else plain(tc, observed, expected, observedFlags)
            }
        }
    }

    // Cairo has no trap column and no `#` result (CairoVectorsWorkOrder.md C-3).
    // A case that shows either is a failure, never an fptest-style un-wrap or
    // any-value pass. null = clean. Past this guard a cairo case reconciles on
    // the plain path: bitwise value, flags exact including `u` (C-6, D-2 (a)).
    fun cairoQuirk(tc: RosettaCase): String? {
        if (tc.traps != null) return "cairo: unexpected trap column '${tc.traps}'"
        if (tc.resultStr == "#") return "cairo: unexpected '#' result"
        return null
    }

    // dectest operations exercised through the legacy *Quiet* runner checked value
    // only — never flags. Rosetta matches that: for these ops from dectest, the
    // flag column is not compared. (The same canonical ops from Intel ARE
    // flag-checked — the leniency is the dectest quiet path's.)
    private val DECTEST_VALUE_ONLY: Set<CanonicalOp> = setOf(
        CanonicalOp.d128_abs, CanonicalOp.d128_copy, CanonicalOp.d128_negate, CanonicalOp.d128_copySign,
        CanonicalOp.d128_logB_ctxnull, CanonicalOp.d128_nextUp_ctxnull, CanonicalOp.d128_nextDown_ctxnull,
        CanonicalOp.d128_stripTrailingZeros, CanonicalOp.d128_sameQuantum, CanonicalOp.d128_scaleB_ctxnull,
        CanonicalOp.d128_compareTotal, CanonicalOp.d128_compareTotalMag, CanonicalOp.d128_apply_ctx
    )

    // ----- Plain path (value by kind, flags exact) -----

    private fun plain(tc: RosettaCase, observed: ResultValue, expected: ResultValue, observedFlags: String): Verdict {
        val invalid = observedFlags.contains("i")
        val valueOK = valueMatches(observed, expected, invalid)
        val checkFlags = !(tc.source == Source.DECTEST && DECTEST_VALUE_ONLY.contains(tc.canonicalOp))
        val flagsOK = !checkFlags || observedFlags == tc.expectedFlags
        if (valueOK && flagsOK) {
            return Verdict(true, null)
        }
        return Verdict(
            false,
            "value obs: " + observed.describe() + "  exp: " + expected.describe() + "   ok=" + valueOK +
                "\n  flags obs: '" + observedFlags + "'  exp: '" + tc.expectedFlags + "'   ok=" + flagsOK +
                " checked=" + checkFlags
        )
    }

    // By-kind value comparison with the invalid-sentinel allowance: an
    // Int-returning op that signals invalid returns an implementation-defined
    // sentinel. Signed ops use Int32.min (Intel) or Int64.min (this library);
    // the unsigned toUInt64 uses 0 (this library) or 2^63 = Int64.min bit-pattern
    // (Intel). Accept any of those pairings when invalid is signaled.
    private fun valueMatches(observed: ResultValue, expected: ResultValue, invalid: Boolean): Boolean {
        if (invalid && observed is ResultValue.IntVal && expected is ResultValue.IntVal) {
            if (isSentinel(observed.v) && isSentinel(expected.v)) {
                return true
            }
        }
        return ResultValue.equalsByKind(observed, expected)
    }

    private fun isSentinel(v: Long): Boolean {
        return v == Long.MIN_VALUE || v == Int.MIN_VALUE.toLong() || v == 0L
    }

    // ----- fptest path (§8 trap-unwrap + u-strip + `#`-result) -----

    private fun fptest(
        tc: RosettaCase, observed: ResultValue, expected: ResultValue,
        observedFlags: String, ctx: Context
    ): Verdict {
        if (!ResultValue.isDec(observed) || !ResultValue.isDec(expected)) {
            return Verdict(false, "fptest non-dec result: " + observed.describe())
        }
        val obs = ResultValue.decValue(observed)
        val exp = ResultValue.decValue(expected)

        // Value. `#` result = "any" → no value assertion (flags still checked).
        if (tc.resultStr != "#" && !d128_bitwiseEQ(obs, exp)) {
            // Trap-enabled overflow/underflow vector: un-wrap the 1985 trapped
            // result (scaleB by ∓bias) to recover our default value, assert it,
            // and skip the flag check.
            val delta = trapWrapDelta(tc, obs, ctx.isOverflow())
            if (delta != null) {
                val rounding = RosettaRender.round(tc.rounding)
                val unwrapped = d128_scaleB_ctxnull(exp, delta, Context(rounding))
                if (d128_bitwiseEQ(unwrapped, obs)) {
                    return Verdict(true, null)
                }
                return Verdict(false, "trap-unwrap mismatch")
            }
            return Verdict(false, "value obs: $obs  exp: $exp")
        }

        // Flags, with the tininess `u` divergence stripped from both sides.
        val expSinU = RosettaText.removingChar(tc.expectedFlags, 'u')
        val obsSinU = RosettaText.removingChar(observedFlags, 'u')
        if (observedFlags.contains("u") && !tc.expectedFlags.contains("u")) {
            return Verdict(false, "reported underflow but fptest did not: obs '$observedFlags'")
        }
        if (expSinU != obsSinU) {
            return Verdict(
                false,
                "flags obs: '$observedFlags'  exp: '" + tc.expectedFlags + "' (u-stripped)"
            )
        }
        return Verdict(true, null)
    }

    /// The fptest trap un-wrap for the public-API (wrapper) runner
    /// (WrapperSkipParityWorkOrder.md WS-2): the same delta and scaleB as the core
    /// path above. Returns the un-wrapped expected value, or null if the line is
    /// not a trapped overflow/underflow (then the value compares as written). On a
    /// non-null result the caller asserts the value only — trapped flags follow
    /// 1985 conventions. (Kotlin's public Decimal128 is the core value, so no
    /// interchange-encoding conversion is needed.)
    fun publicTrapUnwrap(tc: RosettaCase, observed: Decimal128, expected: Decimal128, overflowed: Boolean): Decimal128? {
        val delta = trapWrapDelta(tc, observed, overflowed) ?: return null
        val rounding = RosettaRender.round(tc.rounding)
        return d128_scaleB_ctxnull(expected, delta, Context(rounding))
    }

    // The scaleB exponent delta to un-wrap a trap-enabled fptest vector, or null
    // if it is not one.
    private fun trapWrapDelta(tc: RosettaCase, observed: Decimal128, overflowed: Boolean): Int? {
        val traps = tc.traps ?: ""
        if (traps.contains("o") && tc.expectedFlags.contains("o") && overflowed) {
            return TRAP_WRAP_BIAS
        }
        if (traps.contains("u") && tc.expectedFlags.contains("u") &&
            d128_isFinite(observed) && !d128_isNormal(observed)
        ) {
            return -TRAP_WRAP_BIAS
        }
        return null
    }
}
