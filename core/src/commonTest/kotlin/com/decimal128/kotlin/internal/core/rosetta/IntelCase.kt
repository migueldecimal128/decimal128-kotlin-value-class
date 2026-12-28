// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.bid128ParseIntelHex
import com.decimal128.kotlin.internal.interchange.d128_from_bid128
import com.decimal128.kotlin.internal.core.d128_parse
import com.decimal128.kotlin.internal.core.Exception754.EXC754_DIVISION_BY_ZERO
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INEXACT
import com.decimal128.kotlin.internal.core.Exception754.EXC754_INVALID_OPERATION
import com.decimal128.kotlin.internal.core.Exception754.EXC754_OVERFLOW
import com.decimal128.kotlin.internal.core.Exception754.EXC754_UNDERFLOW
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_AWAY
import com.decimal128.kotlin.internal.core.ROUND_TIES_TO_EVEN
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_NEGATIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_POSITIVE
import com.decimal128.kotlin.internal.core.ROUND_TOWARD_ZERO
import com.decimal128.kotlin.internal.core.Flags

// One parsed Intel test line: function name, rounding mode (integer), up to
// three operand strings, expected result string, expected flag register, and any
// tail attributes. Operand/result strings are kept verbatim; conversion to Decimal128
// is deferred. Lines:
//
//     <func> <rnd> <op1> [<op2>] [<op3>] <result> <flags-hex> [tail-attrs]
class IntelCase private constructor(
    val text: String,
    val funcStr: String,
    val rounding: Int,
    val op1Str: String,
    val op2Str: String?,
    val op3Str: String?,
    val resStr: String,
    val flagRegister: Int,
    val attrs: Map<String, String>
) {

    // Build the Flags matching this case's expected flag register, per Intel's hex
    // bit encoding (0x02 "unnormal" has no mapping and is ignored):
    //   0x01 invalid, 0x04 divByZero, 0x08 overflow, 0x10 underflow, 0x20 inexact
    internal fun decFlags(): Flags {
        val f = Flags()
        if ((flagRegister and 0x01) != 0) {
            f.set(EXC754_INVALID_OPERATION)
        }
        if ((flagRegister and 0x04) != 0) {
            f.set(EXC754_DIVISION_BY_ZERO)
        }
        if ((flagRegister and 0x08) != 0) {
            f.set(EXC754_OVERFLOW)
        }
        if ((flagRegister and 0x10) != 0) {
            f.set(EXC754_UNDERFLOW)
        }
        if ((flagRegister and 0x20) != 0) {
            f.set(EXC754_INEXACT)
        }
        return f
    }

    // Map this case's rounding integer (0..4) to a library ROUND_ code.
    fun decRounding(): Int {
        return ROUNDING_MAP[rounding]
    }

    companion object {

        private val ROUNDING_MAP = intArrayOf(
            ROUND_TIES_TO_EVEN, ROUND_TOWARD_NEGATIVE, ROUND_TOWARD_POSITIVE,
            ROUND_TOWARD_ZERO, ROUND_TIES_TO_AWAY
        )

        // ----- Parsing -----

        private val ALLOWED_TAIL_KEYS: Set<String> = setOf(
            "ulp", "longintsize", "undefrlow_before_only", "underflow_before_only", "str_prefix"
        )

        private val FLAG_REGISTER_REGEX = Regex("\\s((?:0x)?[0-9A-Fa-f]{1,2})(?=\\s|$)")
        private val STR_PREFIX_REGEX = Regex("str_prefix=\\|(.*?)\\|")

        // Parse a single Intel test line into an IntelCase.
        fun parseIntelCase(text: String): IntelCase {
            // Strip trailing "--" comments.
            val noComments: String
            val dash = text.indexOf("--")
            noComments = if (dash >= 0) {
                RosettaText.trim(text.substring(0, dash))
            } else {
                RosettaText.trim(text)
            }

            // Find the rightmost flag-register match; head = up through it, tail = rest.
            var lastEnd = -1
            for (m in FLAG_REGISTER_REGEX.findAll(noComments)) {
                lastEnd = m.range.last + 1
            }
            if (lastEnd < 0) {
                throw RuntimeException("no flag register in: $text")
            }
            val head = noComments.substring(0, lastEnd)
            val tail = RosettaText.trim(noComments.substring(lastEnd))

            val baseTokens = RosettaText.splitWhitespace(head)
            if (baseTokens.size < 5 || baseTokens.size > 7) {
                throw RuntimeException("expected 5..7 head tokens, got ${baseTokens.size}: $text")
            }

            // Pull str_prefix out of the tail before tokenizing (its value may
            // contain whitespace).
            val tailAttrs = HashMap<String, String>()
            val cleanTail: String
            val sp = STR_PREFIX_REGEX.find(tail)
            if (sp != null) {
                tailAttrs["str_prefix"] = sp.groupValues[1]
                cleanTail = RosettaText.trim(tail.substring(0, sp.range.first) + tail.substring(sp.range.last + 1))
            } else {
                cleanTail = tail
            }

            // Tokenize remaining tail; each token is "key=value" or a bare "key=true".
            for (tok in RosettaText.splitWhitespace(cleanTail)) {
                val eq = tok.indexOf('=')
                if (eq >= 0) {
                    tailAttrs[tok.substring(0, eq)] = tok.substring(eq + 1)
                } else {
                    tailAttrs[tok] = "true"
                }
            }

            // Catch drift: any unknown tail key is a hard error.
            for (k in tailAttrs.keys) {
                if (!ALLOWED_TAIL_KEYS.contains(k)) {
                    throw RuntimeException("unknown tail attribute: $k in: $text")
                }
            }

            // Head layout: <func> <rnd> <op1> [<op2>] [<op3>] <result> <flags>
            val res = baseTokens[baseTokens.size - 2]
            val flagToken = baseTokens[baseTokens.size - 1]
            val flagHex = if (flagToken.startsWith("0x")) flagToken.substring(2) else flagToken
            val status = flagHex.toIntOrNull(16)
                ?: throw RuntimeException("bad flag register hex '$flagToken' in: $text")
            val chopped = baseTokens.subList(0, baseTokens.size - 2)

            val funcStr = chopped[0]
            val rounding = chopped[1].toIntOrNull()
                ?: throw RuntimeException("bad rounding integer '${chopped[1]}' in: $text")
            val op1 = chopped[2]
            val op2 = if (chopped.size > 3) chopped[3] else null
            val op3 = if (chopped.size > 4) chopped[4] else null

            return IntelCase(text, funcStr, rounding, op1, op2, op3, res, status, tailAttrs)
        }

        // ----- BID128 / decimal-string decode -----

        private val HEX16_BRACKETED = Regex("^\\[[0-9A-Fa-f]{16}\\]$")
        private val HEX8_BRACKETED = Regex("^\\[[0-9A-Fa-f]{8}\\]$")

        // Decode an Intel operand or result string to a Decimal128. Accepts [<32 hex>],
        // [<16 hex>,<16 hex>], or any decimal string. Rejects legacy bid64/bid32
        // bracketed forms.
        fun parseBid128(str: String): Decimal128 {
            if (str.startsWith("[")) {
                if (HEX16_BRACKETED.matches(str) || HEX8_BRACKETED.matches(str)) {
                    throw RuntimeException("not bid128 (legacy bid64/bid32 form): $str")
                }
                val bid = bid128ParseIntelHex(str)
                    ?: throw RuntimeException("malformed bid128 hex: $str")
                return d128_from_bid128(bid)
            }
            val d = d128_parse(str)
                ?: throw RuntimeException("malformed decimal-string operand: $str")
            return d
        }
    }
}
