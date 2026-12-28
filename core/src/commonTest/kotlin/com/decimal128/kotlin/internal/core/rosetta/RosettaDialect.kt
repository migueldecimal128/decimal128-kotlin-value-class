// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.D128_QNAN0
import com.decimal128.kotlin.internal.core.D128_SNAN0
import com.decimal128.kotlin.internal.core.d128_parse
import com.decimal128.kotlin.internal.core.d128_parseOrNaN
import com.decimal128.kotlin.internal.core.d128_parse_ctx
import com.decimal128.kotlin.internal.interchange.d128_from_dpd128
import com.decimal128.kotlin.internal.core.dpd128ParseDecTestHex
import com.decimal128.kotlin.internal.primitive.demand
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.primitive.U128

// Rosetta — the dialect (Rosetta.md §5). Operand and result strings are kept
// verbatim in a RosettaCase; decoding them to Decimal128 is deferred to run time
// because each suite encodes them differently.
object RosettaDialect {

    // Decode an operand string to Decimal128 for `source`. For dectest the live `ctx`
    // is passed to the string parser so parse-time flags accumulate exactly as
    // the operation would see them; intel/fptest decode flag-free.
    internal fun decodeOperand(s: String, source: Source, ctx: Context): Decimal128 {
        when (source) {
            Source.FPTEST, Source.CAIRO -> return decodeFptest(s)
            Source.INTEL -> return IntelCase.parseBid128(s)
            Source.DECTEST -> {
                if (RosettaText.hasPrefix(s, "#")) {
                    return decodeDPD(s)
                }
                val d = d128_parse_ctx(s, ctx)
                return d ?: D128_QNAN0
            }
            Source.NATIVE -> return decodeNative(s)
        }
    }

    // Decode an *expected* result string to Decimal128. dectest parses on a throwaway
    // context so the expected value's own parse-time flags never pollute the
    // operation's flag check.
    fun decodeExpectedDec(s: String, source: Source): Decimal128 {
        when (source) {
            Source.FPTEST, Source.CAIRO -> return decodeFptest(s)
            Source.INTEL -> return IntelCase.parseBid128(s)
            Source.DECTEST -> {
                if (RosettaText.hasPrefix(s, "#")) {
                    return decodeDPD(s)
                }
                val d = d128_parse_ctx(s, Context())
                return d ?: D128_QNAN0
            }
            Source.NATIVE -> return decodeNative(s)
        }
    }

    // Decode a native operand/result. All encodings are available — Q/S for the
    // payload-0 NaNs, #DPD or [hex] BID for exact bit patterns, otherwise a
    // decimal string. A malformed string is a loud authoring error.
    private fun decodeNative(s: String): Decimal128 {
        if (s == "Q") {
            return D128_QNAN0
        }
        if (s == "S") {
            return D128_SNAN0
        }
        if (RosettaText.hasPrefix(s, "#")) {
            return decodeDPD(s)
        }
        if (RosettaText.hasPrefix(s, "[")) {
            return IntelCase.parseBid128(s)
        }
        val d = d128_parse(s)
        demand("native: malformed operand/result '$s'", d != null)
        return d!!
    }

    private fun decodeFptest(s: String): Decimal128 {
        if (s == "Q") {
            return D128_QNAN0
        }
        if (s == "S") {
            return D128_SNAN0
        }
        return d128_parseOrNaN(s)
    }

    private fun decodeDPD(s: String): Decimal128 {
        val dpd = dpd128ParseDecTestHex(s)
        demand("could not parse DPD: $s", dpd != null)
        return d128_from_dpd128(dpd!!)
    }
}
