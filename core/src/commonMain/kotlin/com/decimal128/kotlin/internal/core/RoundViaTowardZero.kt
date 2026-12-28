// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT

// The cold route shared by the two rounding directions that never reach the rounding
// engine (Round.kt, Finalize.kt): ROUND_05_UP and ROUND_UNNECESSARY. Each operation's
// rounding entry recognizes both with one test (rounding >= ROUND_05_UP), re-enters
// itself with ROUND_TOWARD_ZERO and a local flag sink, then finishes here.
//
// - Round-05up fixes the last digit of the toward-zero result (Round05Up.kt).
// - Unnecessary asserts that no rounding happened: when the local inexact flag is
//   clear, the toward-zero result is the exact result, so it is returned with the
//   local flags merged; when it is set, the operation fails (roundingNecessary).
//   Overflow is inexact, so it fails too; an exact subnormal result does not.
//
// In Kotlin: the failure is an ArithmeticException with the message
// "Rounding necessary", the same exception and message as
// java.math.RoundingMode.UNNECESSARY. It is a documented failure of the operation,
// not an internal invariant, so it does not go through impossible (Verify.kt).

// Finishes the cold route for rounding (ROUND_05_UP or ROUND_UNNECESSARY) from the
// toward-zero result and its local flags.
internal fun roundViaTowardZero_finish_ctxnull(truncated: Decimal128, rounding: Int, local: Flags, ctxnull: Context?): Decimal128 {
    if (rounding == ROUND_UNNECESSARY) {
        roundUnnecessary_requireExact(local)
        round05Up_mergeFlags_ctxnull(local, ctxnull)
        return truncated
    }
    return round05Up_finish_ctxnull(truncated, local, ctxnull)
}

// Fails the operation when the local flag sink of a toward-zero re-entry recorded
// inexact, that is, when the result needed rounding.
internal fun roundUnnecessary_requireExact(local: Flags) {
    if (local.isSet(EXC754_INEXACT)) {
        roundingNecessary()
    }
}

// The failure for ROUND_UNNECESSARY when the result is not exact; never returns.
internal fun roundingNecessary(): Nothing {
    throw ArithmeticException("Rounding necessary")
}
