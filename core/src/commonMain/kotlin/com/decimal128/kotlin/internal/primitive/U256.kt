// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// U256 -- a pure 256-bit arithmetic magnitude (PrimitiveLayer.md Section 4.2): four
// signed Long dwords, dw0 least significant (D23/D28). The field list (names, types,
// order) is the uniform cross-platform surface.
//
// In Kotlin: a value holder, as in Java. from / toString are platform-local parse/print
// conveniences (PrimitiveLayer.md Section 3.4), as Swift's U256.from / description;
// equals mirrors Swift's Comparable.

package com.decimal128.kotlin.internal.primitive


value class U256(val dw0: Long, val dw1: Long, val dw2: Long, val dw3: Long) {

    companion object {
        val ZERO = U256(0L, 0L, 0L, 0L)
        val ONE = U256(1L, 0L, 0L, 0L)

        // Parses an unsigned decimal string (underscores allowed, leading zeros
        // stripped), accumulating 19-digit chunks. Up to 77 significant digits;
        // anything else is impossible.
        fun from(str: String): U256 {
            var r0 = 0L
            var r1 = 0L
            var r2 = 0L
            var r3 = 0L
            var acc = 0L
            var accCount = 0
            var totalSig = 0
            var seenNonZero = false

            var k = 0
            while (k < str.length) {
                val ch = str[k]
                k += 1
                if (ch == '_') {
                    continue
                }
                if (ch < '0' || ch > '9') {
                    impossible("U256.from: invalid character")
                }
                val digit = (ch - '0').toLong()
                if (!seenNonZero) {
                    if (digit == 0L) {
                        continue
                    }
                    seenNonZero = true
                }
                totalSig += 1
                if (totalSig > 77) {
                    impossible("U256.from: more than 77 significant digits")
                }
                acc = acc * 10L + digit
                accCount += 1
                if (accCount == 19) {
                    val t = fusedMulPow10Add_256_256x64(r0, r1, r2, r3, 19, acc)
                    r0 = t.dw0; r1 = t.dw1; r2 = t.dw2; r3 = t.dw3
                    acc = 0L
                    accCount = 0
                }
            }
            if (accCount > 0) {
                val t = fusedMulPow10Add_256_256x64(r0, r1, r2, r3, accCount, acc)
                r0 = t.dw0; r1 = t.dw1; r2 = t.dw2; r3 = t.dw3
            }
            return U256(r0, r1, r2, r3)
        }
    }

    // Decimal rendering: extract 19-digit chunks from the low end, then
    // assemble most-significant first.
    override fun toString(): String {
        var digitCount = digitLen_int_256(dw0, dw1, dw2, dw3)
        if (digitCount == 0) {
            return "0"
        }
        val chunkDivisor = 0x8AC7230489E80000uL.toLong() // 10^19
        var c0 = dw0
        var c1 = dw1
        var c2 = dw2
        var c3 = dw3
        val chunks = ArrayList<String>() // low chunk first
        while (digitCount > 19) {
            val qr = divRem_q256r64_256x64(c0, c1, c2, c3, chunkDivisor)
            chunks.add(qr.remDw0.toULong().toString())
            c0 = qr.quotDw0; c1 = qr.quotDw1; c2 = qr.quotDw2; c3 = qr.quotDw3
            digitCount -= 19
        }
        val sb = StringBuilder(c0.toULong().toString()) // most-significant
        var j = chunks.size - 1
        while (j >= 0) {
            val cs = chunks[j]
            var pad = cs.length
            while (pad < 19) {
                sb.append('0')
                pad += 1
            }
            sb.append(cs)
            j -= 1
        }
        return sb.toString()
    }

    override fun equals(other: Any?): Boolean {
        return other is U256 && dw0 == other.dw0 && dw1 == other.dw1 &&
            dw2 == other.dw2 && dw3 == other.dw3
    }

    override fun hashCode(): Int {
        val h = dw0 xor (dw1 * 31L) xor (dw2 * 131L) xor (dw3 * 1311L)
        return (h xor (h ushr 32)).toInt()
    }
}

/**
 * Returns `x` shifted left by exactly 1 bit.
 */
fun shl1_256_256(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long): U256 {
    val hiSh = shl_128_128(xDw2, xDw3, 1)
    val loTop = shr_128_128(xDw0, xDw1, 127)
    val newHi = or_128_128x128(hiSh.dw0, hiSh.dw1, loTop.dw0, loTop.dw1)
    val newLo = shl_128_128(xDw0, xDw1, 1)
    return U256(newLo.dw0, newLo.dw1, newHi.dw0, newHi.dw1)
}

/**
 * Returns `x` shifted right by exactly 1 bit.
 * The bottom bit of `hi` flows into the top bit of the new `lo`.
 */
fun shr1_256_256(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long): U256 {
    val loSh = shr_128_128(xDw0, xDw1, 1)
    val hiBot = shl_128_128(xDw2, xDw3, 127)
    val newLo = or_128_128x128(loSh.dw0, loSh.dw1, hiBot.dw0, hiBot.dw1)
    val newHi = shr_128_128(xDw2, xDw3, 1)
    return U256(newLo.dw0, newLo.dw1, newHi.dw0, newHi.dw1)
}

/**
 * Returns `x` shifted right by `n` bits; `n` in `0..<256`.
 */
fun shr_256_256(xDw0: Long, xDw1: Long, xDw2: Long, xDw3: Long, n: Int): U256 {
    verify("") { n in 0..255 }
    if (n == 0) {
        return U256(xDw0, xDw1, xDw2, xDw3)
    }
    if (n < 128) {
        val loSh = shr_128_128(xDw0, xDw1, n)
        val hiUp = shl_128_128(xDw2, xDw3, 128 - n)
        val newLo = or_128_128x128(loSh.dw0, loSh.dw1, hiUp.dw0, hiUp.dw1)
        val newHi = shr_128_128(xDw2, xDw3, n)
        return U256(newLo.dw0, newLo.dw1, newHi.dw0, newHi.dw1)
    }
    // 128 <= n < 256
    val newLo = shr_128_128(xDw2, xDw3, n - 128)
    return U256(newLo.dw0, newLo.dw1, 0L, 0L)
}
