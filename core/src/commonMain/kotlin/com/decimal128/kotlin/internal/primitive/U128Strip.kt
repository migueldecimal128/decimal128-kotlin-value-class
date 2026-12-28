// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Trailing-zero decimal-digit stripping (D18, relocated by D20): strips up to
// maxToStrip trailing zero digits from a nonzero c. Bulk removal goes through the
// exact-remainder Barrett pow10 unit in chunks of BARRETT_POW10_MAX; a nonzero
// remainder ends the bulk phase and the dword tail helper finishes the job. The
// trailing-zero count is platform-local (D21).
//
// In Kotlin: the trailing-zero count is Long.countTrailingZeroBits.

// Strips up to `maxToStrip` trailing zero decimal digits from `c`
// (D18 shape). Bulk removal goes through the
// exact-remainder Barrett pow10 unit in chunks of BARRETT_POW10_MAX;
// a nonzero remainder ends the bulk phase and the dword tail helper
// finishes the job.
fun strip_s128sc_128(cDw0: Long, cDw1: Long, maxToStrip: Int): Stripped128StripCount {
    verify("") { (cDw0 or cDw1) != 0L }
    var s0 = cDw0
    var s1 = cDw1
    var remaining = maxToStrip
    var stripCount128 = 0
    while (true) {
        val ntzBits = s0.countTrailingZeroBits()
        if (ntzBits == 0 || remaining == 0) {
            return Stripped128StripCount(s0, s1, stripCount128)
        }
        var chunk = if (ntzBits < remaining) ntzBits else remaining
        if (chunk > BARRETT_POW10_MAX) {
            chunk = BARRETT_POW10_MAX
        }
        val qr = divPow10_q128r64_128_barrett(s0, s1, chunk)
        val rem = qr.remDw0
        if (rem != 0L) {
            val sub = u64StripTrailingZeroDigits(rem, remaining)
            val stripped64 = sub[0]
            val stripCount64 = sub[1].toInt()
            val scaled = mulPow10_128_128(qr.quotDw0, qr.quotDw1, chunk - stripCount64)
            val stripped = add_128_128x128(scaled.dw0, scaled.dw1, stripped64, 0L)
            return Stripped128StripCount(stripped.dw0, stripped.dw1, stripCount128 + stripCount64)
        }
        s0 = qr.quotDw0
        s1 = qr.quotDw1
        stripCount128 += chunk
        remaining -= chunk
    }
}

// Strips up to maxToStrip trailing zero digits from a single dword (< 10^14),
// descending by powers of two; returns the stripped value and the count.
private fun u64StripTrailingZeroDigits(dw: Long, maxToStrip: Int): LongArray {
    verify("") { dw != 0L }
    verify("") { unsignedLT(dw, 100_000_000_000_000L) } // < 10^14
    var t = dw
    var ntzBits = dw.countTrailingZeroBits()
    var limit = maxToStrip
    var ntzd = 0

    if (ntzBits >= 8 && limit >= 8 && t >= 100_000_000L && t % 100_000_000L == 0L) {
        t /= 100_000_000L
        ntzBits = t.countTrailingZeroBits()
        limit -= 8
        ntzd += 8
    }
    if (ntzBits >= 4 && limit >= 4 && t >= 10_000L && t % 10_000L == 0L) {
        t /= 10_000L
        ntzBits = t.countTrailingZeroBits()
        limit -= 4
        ntzd += 4
    }
    if (ntzBits >= 2 && limit >= 2 && t >= 100L && t % 100L == 0L) {
        t /= 100L
        ntzBits = t.countTrailingZeroBits()
        limit -= 2
        ntzd += 2
    }
    if (ntzBits >= 1 && limit >= 1 && t >= 10L && t % 10L == 0L) {
        t /= 10L
        ntzd += 1
    }
    return longArrayOf(t, ntzd.toLong())
}
