// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.Context

// Rosetta — the runner loop (Rosetta.md §7). The uniform core: for each
// RosettaCase, build the operation context from the canonical rounding name,
// dispatch to the right arm, compare the result by kind and the flags by
// canonical string. Source-specific quirks are layered in as needed.
object RosettaRunner {

    class Outcome {
        var passed = 0
        var failed = 0
        // Cases dropped by a per-line vector filter (§8).
        var skipped = 0
        // Skipped cases by reason tag (the <source>.skip tag).
        val skipReasons = HashMap<String, Int>()
        // Up to `failureCap` human-readable failure diagnostics.
        val failures = ArrayList<String>()
        // Every failure, counted by canonical op (not capped).
        val failedByOp = HashMap<String, Int>()
    }

    private const val FAILURE_CAP = 40

    // Run every case, returning pass/fail/skip counts and capped diagnostics.
    fun run(cases: List<RosettaCase>): Outcome {
        val out = Outcome()
        for (tc in cases) {
            // if/else rather than skip-and-continue, so the loop body is uniform.
            val tag = RosettaShared.skipTag(tc)
            if (tag != null) {
                out.skipped += 1
                out.skipReasons[tag] = (out.skipReasons[tag] ?: 0) + 1
            } else if (!operandCountOK(tc)) {
                // R-7: a malformed line is a failure naming it, never a crash or
                // a silent drop. Skip-list it (with a reason) to accept it.
                out.failed += 1
                out.failedByOp[tc.canonicalOp.name] = (out.failedByOp[tc.canonicalOp.name] ?: 0) + 1
                if (out.failures.size < FAILURE_CAP) {
                    out.failures.add(
                        "[" + tc.source.label() + "] " + tc.canonicalOp.name + ": " + tc.text +
                            "\n  operand count " + tc.operands.size + " does not fit arity " + tc.canonicalOp.arity()
                    )
                }
            } else {
                val ctx = Context(RosettaRender.round(tc.rounding))
                val result = RosettaDispatch.run(tc, ctx)
                val observed = result.observed
                val verdict = RosettaCompare.reconcile(tc, observed, result.expected, ctx)

                // Ladder-sibling consistency (§8): for Decimal128-returning ops, the
                // no-flag-sink siblings must be bit-identical to the `_ctx` result.
                var siblingFails: List<String> = emptyList()
                if (observed is ResultValue.Dec) {
                    siblingFails = RosettaSiblings.check(tc, observed.v)
                }

                if (verdict.pass && siblingFails.isEmpty()) {
                    out.passed += 1
                } else {
                    out.failed += 1
                    out.failedByOp[tc.canonicalOp.name] = (out.failedByOp[tc.canonicalOp.name] ?: 0) + 1
                    if (out.failures.size < FAILURE_CAP) {
                        val detail = if (verdict.pass) {
                            siblingFails.joinToString("\n  ")
                        } else {
                            verdict.detail ?: "(no detail)"
                        }
                        out.failures.add(
                            "[" + tc.source.label() + "] " + tc.canonicalOp.name + ": " + tc.text +
                                "\n  " + detail
                        )
                    }
                }
            }
        }
        return out
    }

    // R-7 operand-count rule. Too few operands is always an error. Intel's own
    // runner (readtest.c) splits a line by token count and passes each function
    // only the operands it takes, so an Intel line may carry extra operands the
    // op ignores (18 nextup/nextdown lines do). Every other source must match.
    fun operandCountOK(tc: RosettaCase): Boolean {
        val n = tc.operands.size
        val arity = tc.canonicalOp.arity()
        if (tc.source == Source.INTEL) {
            return n >= arity
        }
        return n == arity
    }
}
