// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.isEqual
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

// Exercises Decimal128's equals/hashCode and the canonical hash key they are built
// on: values equal under isEqual are equal and hash equal (cohort members, both
// zeros), every NaN equals and hashes alike, d128_hash64 is a fixed function of the
// value, and the stripped key matches an independent reference across one- and
// two-word coefficients.
class TestHash {

    private fun d(s: String): Decimal128 = d128_parse(s)!!

    private fun sameKey(a: HashKey, b: HashKey): Boolean =
        (a.coeffDw0 == b.coeffDw0) && (a.coeffDw1 == b.coeffDw1) && (a.exp == b.exp) && (a.tag == b.tag)

    private fun show(k: HashKey): String = "{${k.coeffDw0} ${k.coeffDw1} ${k.exp} ${k.tag}}"

    @Test
    fun hashEqualValuesHashEqual() {
        val groups = listOf(
            listOf("1", "1.0", "1.00", "100E-2", "0.1E1", "1000000000000000000000000000000000E-33"),
            listOf("-1", "-1.000", "-10E-1"),
            listOf("0", "-0", "0E+10", "-0.000", "0E-6176", "-0E+6111"),
            listOf("Inf", "+Infinity"),
            listOf("-Inf"),
            listOf("NaN", "-NaN", "sNaN", "NaN123", "-sNaN7"),
            listOf("123456789012345678901234567890000", "12345678901234567890123456789E4", "1.2345678901234567890123456789E32"),
            listOf("10000000000000000000", "1E19", "1.0000000000000000000E19"),
            listOf("18446744073709551615"),
            listOf("18446744073709551620", "1844674407370955162E1"),
            listOf("9999999999999999999999999999999999"),
            listOf("9999999999999999999999999999999990", "999999999999999999999999999999999E1"),
            listOf("5E6144", "50E6143", "5000000000000000000000000000000000E6111"),
            listOf("1E-6176"),
        )
        val keys = ArrayList<HashKey>()
        for (g in groups) {
            val first = d(g[0])
            val k0 = d128_hashKey(first)
            for (s in g.drop(1)) {
                val x = d(s)
                if (!first.isNaN()) {
                    assertTrue(first.isEqual(x), "test premise: ${g[0]} != $s")
                }
                assertTrue(sameKey(d128_hashKey(x), k0), "key $s != key ${g[0]}")
                assertEquals(first, x, "equals $s != ${g[0]}")
                assertEquals(first.hashCode(), x.hashCode(), "hash $s != hash ${g[0]}")
            }
            for (k in keys) {
                assertFalse(sameKey(k, k0), "group ${g[0]} shares a key with an earlier group")
            }
            keys.add(k0)
        }
    }

    // splitmix64: a deterministic generator, so a failure reproduces.
    private class SplitMix64(var state: Long) {
        fun next(): Long {
            state += 0x9E37_79B9_7F4A_7C15uL.toLong()
            var z = state
            z = (z xor (z ushr 30)) * 0xBF58_476D_1CE4_E5B9uL.toLong()
            z = (z xor (z ushr 27)) * 0x94D0_49BB_1331_11EBuL.toLong()
            return z xor (z ushr 31)
        }

        fun intn(n: Int): Int = (next().toULong() % n.toULong()).toInt()
    }

    @Test
    fun hashKeyMatchesReference() {
        val r = SplitMix64(20261128L)
        repeat(200_000) {
            val n = 1 + r.intn(34)
            val zeros = r.intn(35 - n)
            val sb = StringBuilder()
            sb.append('1' + r.intn(9))
            for (j in 1 until n) {
                sb.append(if (j == n - 1) '1' + r.intn(9) else '0' + r.intn(10))
            }
            val m = sb.toString()
            val exp = r.intn(12000) - 6000
            val neg = r.intn(2) == 1
            val sign = if (neg) "-" else ""
            val text = sign + m + "0".repeat(zeros) + "E" + exp
            val k = d128_hashKey(d(text))
            // The reference coefficient: `m` parsed as an integer, which has no
            // trailing zeros to strip.
            val ref = d(m)
            val wantTag = if (neg) HASHKEY_NEG else HASHKEY_POS
            if (!((k.coeffDw0 == ref.ubdLo64) && (k.coeffDw1 == d128_hi49(ref)) && (k.exp == exp + zeros) && (k.tag == wantTag))) {
                fail("$text: key ${show(k)}, want coeff $m exp ${exp + zeros}")
            }
            // A different member of the same cohort has the same key.
            if (n + zeros < 34) {
                val shift = 1 + r.intn(34 - n - zeros)
                val other = sign + m + "0".repeat(zeros + shift) + "E" + (exp - shift)
                if (!sameKey(d128_hashKey(d(other)), k)) {
                    fail("$text: cohort member $other has a different key")
                }
            }
        }
    }

    @Test
    fun hashDistinguishesSignAndExponent() {
        val pairs = listOf("1" to "-1", "1" to "10", "Inf" to "-Inf", "Inf" to "NaN", "0" to "NaN", "1E-6176" to "0")
        for ((a, b) in pairs) {
            assertFalse(sameKey(d128_hashKey(d(a)), d128_hashKey(d(b))), "$a and $b have one key")
            assertNotEquals(d(a), d(b), "$a equals $b")
            assertNotEquals(d(a).hashCode(), d(b).hashCode(), "$a and $b hash alike")
        }
    }

    // d128_hash64 is unseeded: a fixed function of the value, the same in every run.
    // The pinned values are decimal128-c's, so the ports hash alike.
    @Test
    fun hash64IsFixed() {
        val pins = listOf(
            "1" to 0x5AB6_3AD5_4535_5D6AuL,
            "-1" to 0x65C1_4DD9_19AD_0E1FuL,
            "0" to 0x0000_0000_0000_0000uL,
            "Inf" to 0x3ABF_2A20_6506_83E7uL,
            "NaN" to 0x4790_0468_A8F0_1875uL,
            "9999999999999999999999999999999999E-6176" to 0x6207_159F_CDB5_1949uL,
        )
        for ((text, want) in pins) {
            val h = d128_hash64(d(text)).toULong()
            assertEquals(want, h, "$text: hash ${h.toString(16)}")
        }
    }

    // d128_hash64 agrees with isEqual: cohort members, both zeros and every NaN hash
    // alike; a few values that differ hash apart.
    @Test
    fun hash64AgreesWithEquality() {
        val groups = listOf(
            listOf("1", "1.00", "100E-2"),
            listOf("0", "-0", "0E+10"),
            listOf("NaN", "-NaN", "sNaN", "NaN123"),
            listOf("5E6144", "50E6143", "5000000000000000000000000000000000E6111"),
        )
        for (g in groups) {
            val h0 = d128_hash64(d(g[0]))
            for (text in g.drop(1)) {
                assertEquals(h0, d128_hash64(d(text)), "hash64($text) != hash64(${g[0]})")
            }
        }
        val pairs = listOf("1" to "-1", "1" to "10", "Inf" to "-Inf", "0" to "1E-6176")
        for ((a, b) in pairs) {
            assertTrue(d128_hash64(d(a)) != d128_hash64(d(b)), "$a and $b hash alike")
        }
    }

    // equals is key equality: reflexive even for NaN, so a hash set finds a NaN
    // again, while isEqual keeps IEEE semantics.
    @Test
    fun equalsIsKeyEquality() {
        val nan = d("NaN")
        assertFalse(nan.isEqual(nan))
        assertEquals(nan, nan)
        assertEquals(nan, d("-sNaN7"))
        assertFalse(d("1").equals("1"))
        val set = HashSet<Decimal128>()
        set.add(d("1.0"))
        set.add(d("1.00"))
        set.add(d("-0"))
        set.add(nan)
        set.add(d("sNaN"))
        assertEquals(3, set.size)
        assertTrue(d("100E-2") in set)
        assertTrue(d("0E+5") in set)
        assertTrue(d("NaN") in set)
    }
}
