// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.primitive.verify

// The cold route for GDAS round-05up. The rounding engine (Round.kt, Finalize.kt)
// never sees ROUND_05_UP. Instead, each operation's rounding entry recognizes it and
// re-enters itself with ROUND_TOWARD_ZERO and a local flag sink, then finishes here:
// when the truncated result is inexact and its last digit is 0 or 5, add one unit in
// the last place.
//
// That gives the round-05up result because the two directions agree on everything
// but that one digit:
// - Round-05up truncates, then moves away from zero only when the discarded digits
//   are nonzero and the kept last digit is 0 or 5.
// - Adding one to a last digit of 0 or 5 never carries, so the exponent and the
//   digit count are those of the truncated result.
// - On overflow, toward-zero gives the largest finite value, whose last digit is 9,
//   so it is unchanged; round-05up also gives the largest finite value.
// - A result that toward-zero collapses to zero is inexact with last digit 0, so it
//   becomes one unit at the result's exponent (for underflow, the smallest
//   subnormal), the round-05up result.
// - The flags are the same: the increment never crosses into or out of the
//   subnormal range, and never reaches the overflow threshold.
//
// In Kotlin: no closures in the core (CrossPlatformArchitecture.md Section 4), so
// each entry spells the re-entry itself:
//
//     if (rounding == ROUND_05_UP) {
//         val tz = Context(ROUND_TOWARD_ZERO)
//         return round05Up_finish_ctxnull(op_rnd_ctxnull(..., ROUND_TOWARD_ZERO, tz),
//                                         tz.flags, ctxnull)
//     }

// Round-05up from the toward-zero result: adds one unit in the last place when
// inexact is set and the finite result's last digit is 0 or 5; otherwise returns
// truncated unchanged.
internal fun round05Up_fromTowardZero(truncated: Decimal128, inexact: Boolean): Decimal128 {
    if (!inexact || !d128_isFinite(truncated)) {
        return truncated
    }
    // A last digit of 0 or 5 is a coefficient that is a multiple of 5.
    if (!isMultipleOf5_128(truncated.ubdLo64, d128_hi49(truncated))) {
        return truncated
    }
    // The coefficient ends in 0 or 5, so it is at most 10^34 - 5: one more stays
    // canonical, and the carry out of the low word lands in the coefficient bits
    // of the high word, leaving the sign and exponent alone.
    val lo = truncated.ubdLo64 + 1
    val hi = truncated.ubdHi64 + (if (lo == 0L) 1L else 0L)
    val r = Decimal128(lo, hi)
    verify("") { d128_qExp(r) == d128_qExp(truncated) }
    return r
}

// Adds every flag in local to ctxnull's sink (no-op for a null context).
internal fun round05Up_mergeFlags_ctxnull(local: Flags, ctxnull: Context?) {
    if (ctxnull != null) {
        ctxnull.flags.bits = ctxnull.flags.bits or local.bits
    }
}

// Finishes the route: merges the local flags into ctxnull and applies
// round05Up_fromTowardZero with the local inexact flag.
internal fun round05Up_finish_ctxnull(truncated: Decimal128, local: Flags, ctxnull: Context?): Decimal128 {
    round05Up_mergeFlags_ctxnull(local, ctxnull)
    return round05Up_fromTowardZero(truncated, local.isSet(EXC754_INEXACT))
}

// Whether the 128-bit unsigned value (dw1:dw0) is a multiple of 5. Because
// 2^32 = 1 (mod 5), the value is congruent to the sum of its four 32-bit
// pieces; that sum is below 2^34, so one signed remainder finishes it.
private fun isMultipleOf5_128(dw0: Long, dw1: Long): Boolean {
    val mask = 0xFFFF_FFFFL
    val sum = (dw0 and mask) + ((dw0 ushr 32) and mask) + (dw1 and mask) + ((dw1 ushr 32) and mask)
    return (sum % 5) == 0L
}
