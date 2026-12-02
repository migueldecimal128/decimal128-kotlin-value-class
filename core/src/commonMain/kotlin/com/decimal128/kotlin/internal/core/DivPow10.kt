// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.internal.primitive.digitLen_int_128
import com.decimal128.kotlin.internal.primitive.digitLen_int_256
import com.decimal128.kotlin.internal.primitive.div1e1_q128res_128_magic
import com.decimal128.kotlin.internal.primitive.divPow10_q128res_128_barrett
import com.decimal128.kotlin.internal.primitive.divPow10_q256res_256_barrett
import com.decimal128.kotlin.internal.primitive.divPow10_q128res_128_recipmul
import com.decimal128.kotlin.internal.primitive.bitLen_int_256
import com.decimal128.kotlin.internal.primitive.divPow10_q128res_192_recipmul
import com.decimal128.kotlin.internal.primitive.divPow10_q128res_256_recipmul
import com.decimal128.kotlin.internal.primitive.BARRETT_POW10_MAX
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.isZero_bool_128
import com.decimal128.kotlin.internal.primitive.impossible
import com.decimal128.kotlin.internal.primitive.verify
import com.decimal128.kotlin.internal.primitive.Quot128Residue
import com.decimal128.kotlin.internal.primitive.Quot256Residue
import com.decimal128.kotlin.internal.primitive.Quot256ResidueBuf
import com.decimal128.kotlin.internal.primitive.U128
import com.decimal128.kotlin.internal.primitive.U256

// The Core divPow10 dispatch: divide a 128- or 256-bit coefficient by 10^pow10,
// returning the quotient and a classified residue. pow10 == 1 uses the divide-by-10
// magic; otherwise a single reciprocal-multiply kernel serves the q128res reductions of
// 128-, 192- and 256-bit dividends (D45/D47/D52). The Barrett q256res chunk loop runs
// only when the quotient is wider than 128 bits (more than 34 digits).

// x / 10^pow10 with the residue of the discarded digits. Tolerant entry point:
// pow10 in 0...13000, in any relation to digitLen(x).
internal fun div_128_pow10_checked_q128res(x: U128, pow10: Int): Quot128Residue {
    verify("") { pow10 >= 0 && pow10 <= 13000 }
    if (pow10 == 0) {
        return Quot128Residue(x, RESIDUE_EXACT)
    }
    val digitLen = digitLen_int_128(x.dw0, x.dw1)
    if (pow10 < digitLen) {
        return div_128_pow10_q128res(x, pow10)
    }
    val residue: Int
    if (pow10 > digitLen) {
        residue = if (digitLen > 0) RESIDUE_LT_HALF else RESIDUE_EXACT
    } else { // pow10 == digitLen
        residue = residueFromDecadeWithDigitLen_128(x.dw0, x.dw1, digitLen)
    }
    return Quot128Residue(0L, 0L, residue)
}

// x / 10^pow10 with the residue of the discarded digits. Requires 1 <= pow10 <
// digitLen(x).
internal fun div_128_pow10_q128res(x: U128, pow10: Int): Quot128Residue {
    verify("") { pow10 >= 1 && pow10 < digitLen_int_128(x.dw0, x.dw1) }
    // A single reciprocal-multiply kernel covers pow10 2..38 uniformly,
    // replacing the former barrett/direct/rrmp10 three-way split (a win or
    // break-even at every pow10 on both arm64 and x86, and it closes the 37/38
    // gap the rrmp10 path could not reach). pow10 == 1 keeps the divide-by-10
    // magic: divisor 10 collapses the residue to a single-digit lookup, which
    // the generic kernel cannot match at runtime pow10.
    if (pow10 == 1) {
        return div1e1_q128res_128_magic(x.dw0, x.dw1)
    }
    return divPow10_q128res_128_recipmul(x.dw0, x.dw1, pow10)
}

internal fun div_256_pow10_checked_q256res(x: U256, pow10: Int): Quot256Residue {
    // potential qExp range is larger for fma ... like (6000 + 6000) - -6000
    verify("") { pow10 >= 0 && pow10 <= 19000 }
    if (pow10 == 0) {
        return Quot256Residue(x, RESIDUE_EXACT)
    }
    val digitLen = digitLen_int_256(x.dw0, x.dw1, x.dw2, x.dw3)
    if (pow10 < digitLen) {
        // Fits-128 fast path: when the quotient fits 128 bits, the single-shot
        // recipmul kernel beats the multi-chunk Barrett loop. Widen its 128-bit
        // quotient into Quot256Residue with a zero high half.
        if (digitLen - pow10 <= 34) {
            val qr = div_256_pow10_q128res(x, pow10)
            return Quot256Residue(qr.quotDw0, qr.quotDw1, 0L, 0L, qr.residue)
        }
        return div_256_pow10_q256res(x, pow10)
    }
    val residue: Int
    if (pow10 > digitLen) {
        residue = if (digitLen > 0) RESIDUE_LT_HALF else RESIDUE_EXACT
    } else { // pow10 == digitLen
        residue = residueFromDecadeWithDigitLen_256(x, digitLen)
    }
    return Quot256Residue(U256.ZERO, residue)
}

// currently only used by AddWide
internal fun div_256_pow10_q256res(x: U256, pow10: Int): Quot256Residue {
    var pow10Remaining = pow10
    var totalResidue = RESIDUE_EXACT
    // One reused fill-in buffer carries the running quotient + per-chunk residue
    // across the 1-6 Barrett chunks, so the loop allocates a single buffer instead
    // of a Quot256Residue and a U256 per chunk (§6.4).
    val buf = Quot256ResidueBuf()
    buf.quotDw0 = x.dw0
    buf.quotDw1 = x.dw1
    buf.quotDw2 = x.dw2
    buf.quotDw3 = x.dw3
    while (pow10Remaining > 0 && !isZero_bool_128(buf.quotDw2, buf.quotDw3)) {
        val chunk = minOf(pow10Remaining, BARRETT_POW10_MAX)
        divPow10_q256res_256_barrett(buf, buf.quotDw0, buf.quotDw1, buf.quotDw2, buf.quotDw3, chunk)
        totalResidue = residueMerge(buf.residue, totalResidue)
        pow10Remaining -= chunk
    }
    while (pow10Remaining > 0) {
        verify("") { isZero_bool_128(buf.quotDw2, buf.quotDw3) }
        val chunk = minOf(pow10Remaining, BARRETT_POW10_MAX)
        divPow10_q128res_128_barrett(buf, buf.quotDw0, buf.quotDw1, chunk)
        totalResidue = residueMerge(buf.residue, totalResidue)
        pow10Remaining -= chunk
    }
    return Quot256Residue(buf.quotDw0, buf.quotDw1, buf.quotDw2, buf.quotDw3, totalResidue)
}

internal fun div_256_pow10_q128res(x: U256, pow10: Int): Quot128Residue {
    if (pow10 == 0) {
        if (!isZero_bool_128(x.dw2, x.dw3)) {
            impossible("div_256_pow10_q128res: pow10 == 0 quotient overflows U128")
        }
        return Quot128Residue(x.dw0, x.dw1, RESIDUE_EXACT)
    }
    if (isZero_bool_128(x.dw2, x.dw3)) {
        return div_128_pow10_q128res(U128(x.dw0, x.dw1), pow10)
    }
    // 3x3 fast path: when the stripped dividend A = x>>(pow10-1) fits 3 limbs
    // (A < 2^191) the reciprocal also fits 3 limbs, so the recip multiply is a
    // 192x192 comba -- 9 macs vs the 4x4's 16 (DivPow10RecipMul192WorkOrder.md).
    // aBits(A) = bitLen(x)-(pow10-1), so A < 2^191  <=>  bitLen(x) <= 190 + pow10.
    if (bitLen_int_256(x.dw0, x.dw1, x.dw2, x.dw3) <= 190 + pow10) {
        return divPow10_q128res_192_recipmul(x.dw0, x.dw1, x.dw2, x.dw3, pow10)
    }
    // A single reciprocal-multiply kernel (D47) covers the whole 256-bit-dividend
    // q128res range pow10 1..77, replacing the former barrett(<=13)/barrett-loop(>13)
    // split. It is flat in k where the barrett-loop grew with k, so it is a win
    // across the range (and retires the rrmp10-256 machinery). Mirrors the 128-bit
    // recipmul collapse (D45).
    return divPow10_q128res_256_recipmul(x.dw0, x.dw1, x.dw2, x.dw3, pow10)
}
