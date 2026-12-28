// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.print.FORMAT_AUTO
import com.decimal128.kotlin.internal.print.d128_format
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

// quantize to a coarser quantum (d128_quantize_slow_rnd_ctxnull's exact-division
// path, and the one-word entry d128_quantize_rnd_ctxnull ahead of it) against the general body, bit for bit with the same flags, in every direction
// but round-05up and unnecessary, with a context and without. Coefficients of 0
// to 34 digits, with ties and runs of nines and zeros below the cut made likely,
// at exponents near zero and near both ends. The division and its table are
// checked against BigInteger in jvmTest (TestDivPow10Recip128).
class TestQuantizeCoarser {

    private var rngState = 0x9E3779B97F4A7C15uL.toLong()

    private fun rnd64(): Long { // splitmix64
        rngState += 0x9E3779B97F4A7C15uL.toLong()
        var z = rngState
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBuL.toLong()
        return z xor (z ushr 31)
    }

    private fun rndN(n: Int): Int = (rnd64().toULong() % n.toULong()).toInt()

    private fun same(a: Decimal128, b: Decimal128): Boolean = a.ubdLo64 == b.ubdLo64 && a.ubdHi64 == b.ubdHi64

    @Test
    fun matchesGeneral() {
        val dirs = intArrayOf(
            ROUND_TIES_TO_EVEN, ROUND_TIES_TO_AWAY, ROUND_TOWARD_ZERO,
            ROUND_TOWARD_POSITIVE, ROUND_TOWARD_NEGATIVE, ROUND_AWAY_FROM_ZERO,
        )
        var cases = 0
        var coarser = 0
        repeat(300_000) {
            val n = rndN(35)
            var qx = rndN(80) - 40
            when (rndN(8)) {
                0 -> qx = -6176 + rndN(40)
                1 -> qx = 6111 - rndN(40)
            }
            val qy = qx + rndN(40) - 3
            if (qy < -6176 || qy > 6111) {
                return@repeat
            }
            val sb = StringBuilder()
            if (rndN(2) != 0) {
                sb.append('-')
            }
            if (n == 0) {
                sb.append('0')
            }
            repeat(n) {
                val r = rndN(4)
                sb.append(if (r == 0) '0' else if (r == 1) '9' else if (r == 2) '5' else '0' + rndN(10))
            }
            sb.append('E').append(qx)
            val s = sb.toString()
            val t = "${rndN(1000)}E$qy"
            val x = d128_parse(s) ?: fail("unparseable $s")
            val y = d128_parse(t) ?: fail("unparseable $t")
            assertTrue(d128_qExp(x) == qx && d128_qExp(y) == qy, "operands $s $t")
            if (qy - qx in 1..34) {
                coarser++
            }
            for (dir in dirs) {
                val got = Context(dir)
                val want = Context(dir)
                val a = d128_quantize_rnd_ctxnull(x, y, dir, got)
                val b = d128_quantize_general_rnd_ctxnull(x, y, dir, want)
                if (!same(a, b) || got.flags != want.flags) {
                    fail("quantize($s, $t) ${description(dir)}: ${d128_format(a, FORMAT_AUTO)} flags ${got.flags.raw()}, " +
                        "general ${d128_format(b, FORMAT_AUTO)} flags ${want.flags.raw()}")
                }
                if (!same(d128_quantize_rnd_ctxnull(x, y, dir, null), d128_quantize_general_rnd_ctxnull(x, y, dir, null))) {
                    fail("quantize($s, $t) ${description(dir)} with a null context")
                }
                cases++
            }
        }
        assertTrue(coarser > 200_000 / 6, "too few coarser cases: $coarser")
        assertEquals(0, cases % 6)
    }

    // The one-word entry (d128_quantize_rnd_ctxnull) against the general body:
    // coefficients of 0 to 20 digits (one word, and just past it), changes of
    // quantum of -21 to +21, y's quantum near -6143 (the entry's bound), near zero
    // and near the top, round-05up as well (the entry passes it on), and now and
    // then an infinity or a NaN on either side.
    @Test
    fun oneWordEntryMatchesGeneral() {
        val dirs = intArrayOf(
            ROUND_TIES_TO_EVEN, ROUND_TIES_TO_AWAY, ROUND_TOWARD_ZERO,
            ROUND_TOWARD_POSITIVE, ROUND_TOWARD_NEGATIVE, ROUND_AWAY_FROM_ZERO, ROUND_05_UP,
        )
        val specials = arrayOf("Inf", "-Inf", "NaN", "-NaN", "sNaN", "NaN123")
        var entry = 0
        repeat(300_000) {
            val n = rndN(21)
            var qy = rndN(80) - 40
            when (rndN(4)) {
                0 -> qy = -6143 + rndN(12) - 6
                1 -> qy = 6111 - rndN(40)
            }
            val qx = qy + rndN(43) - 21
            if (qx < -6176 || qx > 6111 || qy < -6176 || qy > 6111) {
                return@repeat
            }
            val sb = StringBuilder()
            if (rndN(2) != 0) {
                sb.append('-')
            }
            if (n == 0) {
                sb.append('0')
            }
            repeat(n) {
                val r = rndN(4)
                sb.append(if (r == 0) '0' else if (r == 1) '9' else if (r == 2) '5' else '0' + rndN(10))
            }
            sb.append('E').append(qx)
            var s = sb.toString()
            var t = "${rndN(1000)}E$qy"
            when (rndN(64)) {
                0 -> s = specials[rndN(specials.size)]
                1 -> t = specials[rndN(specials.size)]
            }
            val x = d128_parse(s) ?: fail("unparseable $s")
            val y = d128_parse(t) ?: fail("unparseable $t")
            if (d128_hi49(x) == 0L && qy >= -6143 && qy - qx in -19..19) {
                entry++
            }
            for (dir in dirs) {
                val got = Context(dir)
                val want = Context(dir)
                val a = d128_quantize_rnd_ctxnull(x, y, dir, got)
                val b = d128_quantize_general_rnd_ctxnull(x, y, dir, want)
                if (!same(a, b) || got.flags != want.flags) {
                    fail("quantize($s, $t) ${description(dir)}: ${d128_format(a, FORMAT_AUTO)} flags ${got.flags.raw()}, " +
                        "general ${d128_format(b, FORMAT_AUTO)} flags ${want.flags.raw()}")
                }
                if (!same(d128_quantize_rnd_ctxnull(x, y, dir, null), d128_quantize_general_rnd_ctxnull(x, y, dir, null))) {
                    fail("quantize($s, $t) ${description(dir)} with a null context")
                }
            }
        }
        assertTrue(entry > 100_000, "too few one-word entry cases: $entry")
    }

    // One-word coefficients of 2^63 and above -- the top bit set, which a signed
    // divide would get wrong -- at changes of quantum 15 to 19 (d = 19 always among
    // them), through the slow function's coarser path and through the entry, against
    // the general body: random words, 2^63, 2^64 - 1, and multiples of a power of
    // ten above 2^63, -1, 0 and +1. Half the cases put y's quantum below -6143, where
    // the entry passes a one-word coefficient on to the coarser path.
    @Test
    fun topBitWordsMatchGeneral() {
        val dirs = intArrayOf(
            ROUND_TIES_TO_EVEN, ROUND_TIES_TO_AWAY, ROUND_TOWARD_ZERO,
            ROUND_TOWARD_POSITIVE, ROUND_TOWARD_NEGATIVE, ROUND_AWAY_FROM_ZERO,
        )
        val words = ArrayList<Long>()
        words.add(Long.MIN_VALUE)
        words.add(-1L)
        repeat(20_000) {
            words.add(rnd64() or Long.MIN_VALUE)
        }
        // multiples of powers of ten at and above 2^63, and their neighbors
        for (m in longArrayOf(
            10_000_000_000_000_000_000uL.toLong(), 18_000_000_000_000_000_000uL.toLong(),
            9_300_000_000_000_000_000uL.toLong(), 18_446_744_070_000_000_000uL.toLong(), 18_446_744_073_709_000_000uL.toLong(),
        )) {
            for (dlt in -1L..1L) {
                words.add(m + dlt)
            }
        }
        var checked = 0
        for (w in words) {
            for (d in 15..19) {
                val qy = if (rndN(2) == 0) rndN(80) - 40 else -6157 + rndN(14)
                val qx = qy - d
                val sign = if (rndN(2) != 0) 1L shl 49 else 0L
                val x = Decimal128(w, (qx.toLong() shl 50) or sign)
                val y = Decimal128(rndN(1000).toLong(), qy.toLong() shl 50)
                if (w >= 0L) {
                    continue
                }
                for (dir in dirs) {
                    val want = Context(dir)
                    val b = d128_quantize_general_rnd_ctxnull(x, y, dir, want)
                    val gotSlow = Context(dir)
                    val a = d128_quantize_slow_rnd_ctxnull(x, y, dir, gotSlow)
                    val gotEntry = Context(dir)
                    val e = d128_quantize_rnd_ctxnull(x, y, dir, gotEntry)
                    if (!same(a, b) || gotSlow.flags != want.flags || !same(e, b) || gotEntry.flags != want.flags) {
                        fail("quantize(${d128_format(x, FORMAT_AUTO)}, ${d128_format(y, FORMAT_AUTO)}) ${description(dir)}: " +
                            "slow ${d128_format(a, FORMAT_AUTO)}, entry ${d128_format(e, FORMAT_AUTO)}, general ${d128_format(b, FORMAT_AUTO)}")
                    }
                }
                if (d == 19 && qy < -6143) {
                    checked++
                }
            }
        }
        assertTrue(checked > 5_000, "too few d = 19 cases below -6143: $checked")
    }
}
