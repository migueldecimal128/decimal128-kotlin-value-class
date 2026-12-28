// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import kotlin.test.Test
import kotlin.test.assertEquals

// Tier-0 conformance (PrimitiveLayer.md Section 3.2). The cases deliberately
// exercise the sign boundary, where the unsigned contract diverges from a
// signed Long, since that divergence is the whole reason these ops are named.
// umulHi runs against the BigInt oracle on every target (on Native it is the
// portable path; on JVM the intrinsic).
class TestTier0 {

    private val u64Max = -1L // 2^64 - 1
    private val bit63 = 1L shl 63 // 2^63

    private val xs = longArrayOf(
        0L, 1L, 2L, 10L, Long.MIN_VALUE, -1L,
        0x0123_4567_89AB_CDEFL, 0xDEAD_BEEF_CAFE_BABEuL.toLong()
    )

    @Test
    fun umulHi_matchesBigInteger() {
        for (a in xs) {
            for (b in xs) {
                val expected = (ubig(a) * ubig(b)) shr 64
                assertEquals(expected.toString(), ubig(umulHi_64_64x64(a, b)).toString())
            }
        }
    }

    @Test
    fun udiv_urem_unsignedSemantics() {
        assertEquals(0x7FFF_FFFF_FFFF_FFFFL, udiv_64_64x64(u64Max, 2L))
        assertEquals(1L, urem_64_64x64(u64Max, 2L))
        assertEquals(0L, udiv_64_64x64(5L, 7L))
        assertEquals(5L, urem_64_64x64(5L, 7L))
    }

    @Test
    fun ucmp_isMinusOneZeroPlusOne_acrossSignBoundary() {
        assertEquals(1, ucmp_int_64x64(bit63, 1L)) // 2^63 > 1 unsigned
        assertEquals(-1, ucmp_int_64x64(1L, bit63))
        assertEquals(0, ucmp_int_64x64(u64Max, u64Max))
        assertEquals(1, ucmp_int_64x64(u64Max, 0L)) // 2^64-1 > 0
        assertEquals(-1, ucmp_int_64x64(0L, 1L))
    }

    @Test
    fun clz_definedAtZeroAndBoundaries() {
        assertEquals(64, clz_int_64(0L))
        assertEquals(0, clz_int_64(bit63))
        assertEquals(0, clz_int_64(u64Max))
        assertEquals(63, clz_int_64(1L))
        assertEquals(56, clz_int_64(0xFFL))
    }

    @Test
    fun ushr_isLogicalNotArithmetic() {
        assertEquals(0x7FFF_FFFF_FFFF_FFFFL, ushr_64_64(u64Max, 1))
        assertEquals(1L, ushr_64_64(u64Max, 63))
        assertEquals(u64Max, ushr_64_64(u64Max, 0))
    }

    @Test
    fun hi32_lo32_splitDword() {
        val v = 0xDEAD_BEEF_CAFE_BABEuL.toLong()
        assertEquals(0xDEAD_BEEFL, hi32_64(v))
        assertEquals(0xCAFE_BABEL, lo32_64(v))
        assertEquals(v, (hi32_64(v) shl 32) or lo32_64(v))
    }
}
