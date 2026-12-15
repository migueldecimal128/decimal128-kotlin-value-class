// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

import com.decimal128.bigint.BigInt
import kotlin.test.Test
import kotlin.test.assertEquals

// The U320 primitives, written for the D48 work, now removed (D48KotlinWorkOrder.md
// Phase 1, K-11; Swift TestU320.swift, Java TestU320.java) against bigint-kotlin's
// BigInt: U192/U320 arithmetic, the width-aware power-of-ten helpers for every k = 0..96
// (including each width-class boundary 19/20, 38/39, 57/58, 77/78), the recipmul
// divPow10-320 kernel and its fixed-k entries, the 320/160 MG divide (with the crafted
// add-back / all-ones-limb cases) and isqrt_320. In commonTest, so it runs on every
// target.
//
// Swift's ten tests with the same SplitMix seeds and draw order (Swift's
// UInt64 `%` is ULong `%` here); every check counts as one Swift #expect
// (Expect: record and continue), so a mutation's failure count compares across
// ports. Rust's two additions (fixed-k entries = the general kernel,
// mul_320_320x64) and Go's stripped-bits sticky test draw after Swift's, leaving
// Swift's counts unchanged.
class TestU320 {

    // ----- Swift #expect semantics -----

    private class Expect(val name: String) {
        var failures = 0

        fun expect(ok: Boolean, what: () -> String) {
            if (!ok) {
                failures += 1
                if (failures <= 10) {
                    println("$name: FAIL ${what()}")
                }
            }
        }

        fun done() {
            println("=== TestU320 $name: $failures failures ===")
            assertEquals(0, failures, "$name: $failures failures")
        }
    }

    // ----- SplitMix64 (deterministic, so a failure reproduces) -----

    private class SplitMix(var state: Long) {
        fun next(): Long {
            state += 0x9E3779B97F4A7C15uL.toLong()
            var z = state
            z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9uL.toLong()
            z = (z xor (z ushr 27)) * 0x94D049BB133111EBuL.toLong()
            return z xor (z ushr 31)
        }

        // Swift's `Int(rng.next() % m)`: the UInt64 draw reduced unsigned.
        fun mod(m: Long): Int = (next().toULong() % m.toULong()).toInt()
    }

    // ----- BigInt <-> U320 helpers -----

    private val ONE = BigInt.ONE
    private val ZERO = BigInt.ZERO
    private val TWO = BigInt.from(2)
    private val MASK64 = (ONE shl 64) - ONE
    private val TWO320 = ONE shl 320
    private val POW10_96 = ten10(96)

    private fun ten10(k: Int): BigInt = BigInt.from(10L).pow(k)

    private fun u64(v: Long): BigInt = BigInt.from(v.toULong())

    private fun bi(x: U320): BigInt {
        var r = ZERO
        for (dw in longArrayOf(x.dw4, x.dw3, x.dw2, x.dw1, x.dw0)) {
            r = (r shl 64) + u64(dw)
        }
        return r
    }

    private fun bi(x: U192): BigInt = bi(U320(x))

    private fun bi(g: Quot320Residue): BigInt = bi(g.quot())

    private fun bitLength(x: BigInt): Int = x.magnitudeBitLen()

    private fun u320(x: BigInt): U320 {
        require(x.signum() >= 0 && bitLength(x) <= 320) { "u320: out of range" }
        return U320(
            (x and MASK64).toLong(), ((x shr 64) and MASK64).toLong(), ((x shr 128) and MASK64).toLong(),
            ((x shr 192) and MASK64).toLong(), ((x shr 256) and MASK64).toLong()
        )
    }

    private fun u192(x: BigInt): U192 = u320(x).u192()

    // A uniformly random value of exactly `bits` bits (bits >= 1), or 0 for bits 0.
    private fun randomBits(rng: SplitMix, bits: Int): BigInt {
        if (bits == 0) {
            return ZERO
        }
        var r = ZERO
        var have = 0
        while (have < bits) {
            r = (r shl 64) + u64(rng.next())
            have += 64
        }
        r = r shr (have - bits)
        val top = ONE shl (bits - 1)
        return if (r < top) r + top else r
    }

    // A random value below `max` (max > 0).
    private fun randomBelow(rng: SplitMix, max: BigInt): BigInt =
        randomBits(rng, bitLength(max) + 64) % max

    private fun expectedResidue(r: BigInt, d: BigInt): Int {
        if (r.signum() == 0) {
            return RESIDUE_EXACT
        }
        val c = (r shl 1).compareTo(d)
        return if (c < 0) RESIDUE_LT_HALF else if (c == 0) RESIDUE_HALF else RESIDUE_GT_HALF
    }

    // Thin U320-value wrappers over the dword-signature primitives (K-2).

    private fun add(x: U320, y: U320): U320 =
        add_320_320x320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, y.dw0, y.dw1, y.dw2, y.dw3, y.dw4)

    private fun sub(x: U320, y: U320): U320 =
        sub_320_320x320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, y.dw0, y.dw1, y.dw2, y.dw3, y.dw4)

    private fun cmp(x: U320, y: U320): Int =
        cmp_int_320x320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, y.dw0, y.dw1, y.dw2, y.dw3, y.dw4)

    private fun bitLen(x: U320): Int = bitLen_int_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4)

    private fun shr(x: U320, n: Int): U320 = shr_320_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, n)

    private fun shl(x: U320, n: Int): U320 = shl_320_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, n)

    private fun lowBitsNonZero(x: U320, n: Int): Boolean =
        lowBitsNonZero_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, n)

    private fun mul192(x: U192, y: U192): U320 = mul_320_192x192(x.dw0, x.dw1, x.dw2, y.dw0, y.dw1, y.dw2)

    private fun mulWide(x: U320, y: U320): U640 =
        mulWide_640_320x320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, y.dw0, y.dw1, y.dw2, y.dw3, y.dw4)

    private fun mulPow10(x: U320, k: Int): U320 = mulPow10_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, k)

    private fun mul64(x: U320, y: Long): U320 = mul_320_320x64(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, y)

    private fun digitLen(x: U320): Int = digitLen_320(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4)

    private fun cmpPow10(x: U320, p: Int): Int = cmp_int_320_pow10(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, p)

    private fun recipmul(x: U320, k: Int): Quot320Residue =
        divPow10_q320res_320_recipmul(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, k)

    private fun divRem(x: U320, y: U192): Quot320Rem160 =
        divRem_320_160_mg(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, y.dw0, y.dw1, y.dw2)

    private fun isqrt(r: U320): U192 = isqrt_320(r.dw0, r.dw1, r.dw2, r.dw3, r.dw4)

    // ----- arithmetic -----

    @Test
    fun addSubShiftsCompare() {
        val e = Expect("addSubShiftsCompare")
        val rng = SplitMix(1)
        for (it in 0 until 5000) {
            val a = randomBits(rng, rng.mod(320))
            val b = randomBits(rng, rng.mod(320))
            val hi = if (a >= b) a else b
            val lo = if (a >= b) b else a
            if (hi + lo < TWO320) {
                e.expect(bi(add(u320(hi), u320(lo))) == hi + lo) { "add $hi $lo" }
            }
            e.expect(bi(sub(u320(hi), u320(lo))) == hi - lo) { "sub $hi $lo" }
            e.expect(sgn(cmp(u320(a), u320(b))) == sgn(a.compareTo(b))) { "cmp $a $b" }
            e.expect(bitLen(u320(a)) == bitLength(a)) { "bitLen $a" }
            val n = rng.mod(320)
            e.expect(bi(shr(u320(a), n)) == a shr n) { "shr $a $n" }
            if (bitLength(a) + n <= 320) {
                e.expect(bi(shl(u320(a), n)) == a shl n) { "shl $a $n" }
            }
            val low = rng.mod(321)
            val want = (a % (ONE shl low)).signum() != 0 && low > 0
            e.expect(lowBitsNonZero(u320(a), low) == want) { "lowBitsNonZero n=$low a=$a" }
        }
        e.done()
    }

    @Test
    fun multiplies() {
        val e = Expect("multiplies")
        val rng = SplitMix(2)
        val all1 = (ONE shl 160) - ONE
        val all1w = TWO320 - ONE
        val pairs = ArrayList<Pair<BigInt, BigInt>>()
        pairs.add(Pair(all1, all1))
        pairs.add(Pair(ZERO, all1))
        pairs.add(Pair(ONE, all1))
        for (i in 0 until 4000) {
            val a = randomBits(rng, rng.mod(161))
            val b = randomBits(rng, rng.mod(161))
            pairs.add(Pair(a, b))
        }
        for (p in pairs) {
            e.expect(bi(mul192(u192(p.first), u192(p.second))) == p.first * p.second) {
                "mul192 ${p.first} ${p.second}"
            }
        }
        val wide = ArrayList<Pair<BigInt, BigInt>>()
        wide.add(Pair(all1w, all1w))
        wide.add(Pair(all1w, ONE))
        wide.add(Pair(ZERO, all1w))
        for (i in 0 until 4000) {
            val a = randomBits(rng, rng.mod(321))
            val b = randomBits(rng, rng.mod(321))
            wide.add(Pair(a, b))
        }
        for (p in wide) {
            val w = mulWide(u320(p.first), u320(p.second))
            e.expect((bi(w.hi) shl 320) + bi(w.lo) == p.first * p.second) { "mulWide ${p.first} ${p.second}" }
        }
        // mul_320_320x64 (exp's n * ln10): random 320-bit x, one-limb y, fitting
        // (Rust's addition, after Swift's draws).
        for (i in 0 until 4000) {
            val v = rng.next()
            val y = v ushr rng.mod(64)
            val x = randomBits(rng, rng.mod(321))
            if (x * u64(y) < TWO320) {
                e.expect(bi(mul64(u320(x), y)) == x * u64(y)) { "mul64 $x $y" }
            }
        }
        e.done()
    }

    // ----- powers of ten (D-4), every k -----

    @Test
    fun mulPow10EveryKAndWidthClass() {
        val e = Expect("mulPow10EveryKAndWidthClass")
        val rng = SplitMix(3)
        val widths = intArrayOf(1, 63, 64, 65, 127, 128, 129, 160, 191, 192, 193, 255, 256, 257)
        for (k in 0..96) {
            val p = ten10(k)
            e.expect(bi(mulPow10(U320(1L), k)) == p) { "10^$k" }
            // The largest x whose product still fits, and random x below it, of
            // every limb length that fits.
            val maxX = (TWO320 - ONE) / p
            val xs = arrayListOf(ZERO, ONE, maxX, maxX / BigInt.TEN)
            for (i in 0 until 60) {
                xs.add(randomBelow(rng, maxX + ONE))
            }
            for (bits in widths) {
                if (bits <= bitLength(maxX)) {
                    val x = randomBits(rng, bits)
                    if (x <= maxX) {
                        xs.add(x)
                    }
                }
            }
            for (x in xs) {
                e.expect(bi(mulPow10(u320(x), k)) == x * p) { "x=$x k=$k" }
            }
        }
        e.done()
    }

    @Test
    fun digitLenAndComparesEveryK() {
        val e = Expect("digitLenAndComparesEveryK")
        val rng = SplitMix(4)
        e.expect(digitLen(U320.ZERO) == 0) { "digitLen 0" }
        val widths = intArrayOf(65, 129, 193, 257, 320)
        for (k in 0..96) {
            val p = ten10(k)
            e.expect(digitLen(u320(p)) == k + 1) { "10^$k" }
            if (k > 0) {
                e.expect(digitLen(u320(p - ONE)) == k) { "10^$k-1" }
            }
            e.expect(cmpPow10(u320(p), k) == 0) { "cmp 10^$k" }
            e.expect(cmpPow10(u320(p + ONE), k) == 1) { "cmp 10^$k+1" }
            if (k > 0) {
                e.expect(cmpPow10(u320(p - ONE), k) == -1) { "cmp 10^$k-1" }
            }
            // A value above 10^k whose extra width sits in limbs 10^k doesn't use.
            for (bits in widths) {
                if (bits > bitLength(p)) {
                    val x = randomBits(rng, bits)
                    e.expect(cmpPow10(u320(x), k) == 1) { "cmp wide $x k=$k" }
                }
            }
        }
        for (i in 0 until 5000) {
            val x = randomBits(rng, rng.mod(321))
            val want = if (x.signum() == 0) 0 else x.toString().length
            e.expect(digitLen(u320(x)) == want) { "digitLen $x" }
        }
        e.expect(digitLen(u320(TWO320 - ONE)) == 97) { "digitLen 2^320-1" }
        e.done()
    }

    @Test
    fun residuesAgainstPow10AndDivisor() {
        val e = Expect("residuesAgainstPow10AndDivisor")
        val rng = SplitMix(5)
        for (p in 0..48) {
            val d = ten10(p)
            val rems = arrayListOf(ZERO, d - ONE)
            if (p > 0) {
                val half = d / TWO
                rems.addAll(listOf(ONE, half - ONE, half, half + ONE))
            }
            for (i in 0 until 50) {
                rems.add(randomBelow(rng, d))
            }
            for (r in rems) {
                if (r < d) {
                    val ru = u320(r)
                    val got = residueFromRemainderPow10_320(ru.dw0, ru.dw1, ru.dw2, ru.dw3, ru.dw4, p)
                    e.expect(got == expectedResidue(r, d)) { "p=$p r=$r" }
                }
            }
        }
        for (i in 0 until 5000) {
            val d = randomBits(rng, rng.mod(318) + 1)
            val r0 = randomBelow(rng, d)
            val r = if (rng.mod(4) == 0) d / TWO else r0
            val ru = u320(r)
            val du = u320(d)
            val got = residueFromRemainderDivisor_320(
                ru.dw0, ru.dw1, ru.dw2, ru.dw3, ru.dw4,
                du.dw0, du.dw1, du.dw2, du.dw3, du.dw4
            )
            e.expect(got == expectedResidue(r, d)) { "divisor d=$d r=$r" }
        }
        e.done()
    }

    // ----- recipmul divPow10-320 -----

    private fun checkDivPow10(e: Expect, x: BigInt, k: Int) {
        val g = recipmul(u320(x), k)
        val d = ten10(k)
        e.expect(bi(g) == x / d) { "quot x=$x k=$k" }
        e.expect(g.residue == expectedResidue(x % d, d)) { "residue x=$x k=$k" }
        // The fixed-k entries equal the general kernel (Rust's addition).
        val u = u320(x)
        val f = when (k) {
            48 -> divPow10_q320res_320_recipmul_48(u.dw0, u.dw1, u.dw2, u.dw3, u.dw4)
            47 -> divPow10_q320res_320_recipmul_47(u.dw0, u.dw1, u.dw2, u.dw3, u.dw4)
            1 -> divPow10_q320res_320_recipmul_1(u.dw0, u.dw1, u.dw2, u.dw3, u.dw4)
            else -> return
        }
        e.expect(f == g) { "fixed-k $k x=$x" }
    }

    @Test
    fun recipmulBoundaryAndRandomEveryK() {
        val e = Expect("recipmulBoundaryAndRandomEveryK")
        val rng = SplitMix(6)
        val xHi = POW10_96 - ONE
        for (k in 1..96) {
            val d = ten10(k)
            val half = d / TWO
            val xs = arrayListOf(
                ZERO, ONE, d - ONE, d, d + ONE, half, half + ONE, xHi, xHi - ONE, xHi - half
            )
            for (i in 0 until 40) {
                val bd = randomBelow(rng, ten10(96 - k)) * d
                xs.addAll(listOf(bd, bd + half, bd + half - ONE, bd + half + ONE, bd + d - ONE))
            }
            for (i in 0 until 200) {
                xs.add(randomBelow(rng, POW10_96))
            }
            for (x in xs) {
                if (x.signum() >= 0 && x <= xHi) {
                    checkDivPow10(e, x, k)
                }
            }
        }
        e.done()
    }

    @Test
    fun divPow10Wrappers() {
        val e = Expect("divPow10Wrappers")
        val x = u320(POW10_96 - ONE)
        val k0 = divPow10_q320res(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, 0)
        e.expect(k0.quot() == x) { "k=0 quot" }
        e.expect(k0.residue == RESIDUE_EXACT) { "k=0 residue" }
        val far = divPow10_checked_q320res(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, 200)
        e.expect(far.quot().isZero() && far.residue == RESIDUE_LT_HALF) { "k=200" }
        e.expect(divPow10_checked_q320res(0L, 0L, 0L, 0L, 0L, 200).residue == RESIDUE_EXACT) { "0, k=200" }
        e.expect(divPow10_checked_q320res(x.dw0, x.dw1, x.dw2, x.dw3, x.dw4, 96).residue == RESIDUE_GT_HALF) {
            "k=96"
        }
        e.expect(divPow10_q320res(1250L, 0L, 0L, 0L, 0L, 2).residue == RESIDUE_HALF) { "1250, k=2" }
        e.done()
    }

    // ----- 320 / 160 MG divide -----

    private fun checkDiv(e: Expect, x: BigInt, y: BigInt) {
        val g = divRem(u320(x), u192(y))
        e.expect(bi(g.quot()) == x / y) { "quot x=$x y=$y" }
        e.expect(bi(g.rem()) == x % y) { "rem x=$x y=$y" }
    }

    @Test
    fun divRem320_160Random() {
        val e = Expect("divRem320_160Random")
        val rng = SplitMix(160)
        val ones = longArrayOf(0L, 1L, -1L, -2L, 1L shl 63)
        for (it in 0 until 6000) {
            val bits = rng.mod(160) + 1
            // randomBits sets the top bit, so every y is exactly `bits` wide;
            // bits that are multiples of 64 give a top limb with its top bit set.
            val y = randomBits(rng, bits)
            // Quotients with all-ones / boundary limbs drive the add-back and the
            // n2:n1 == d1:d0 paths.
            var qv = ZERO
            for (i in 0 until 5) {
                val l = if ((rng.next() and 1L) == 0L) ones[rng.mod(ones.size.toLong())] else rng.next()
                qv = (qv shl 64) + u64(l)
            }
            val r = randomBelow(rng, y)
            val prod = qv * y + r
            if (prod < TWO320) {
                checkDiv(e, prod, y)
            }
            checkDiv(e, randomBits(rng, rng.mod(320) + 1), y)
            val exact = y * randomBits(rng, rng.mod(160) + 1)
            if (exact < TWO320) {
                checkDiv(e, exact, y)
            }
        }
        checkDiv(e, TWO320 - ONE, (ONE shl 160) - ONE)
        checkDiv(e, TWO320 - ONE, ONE)
        checkDiv(e, ZERO, BigInt.from(7))
        e.done()
    }

    // The add-back and the n2:n1 == d1:d0 paths need a three-limb divisor
    // (129-160 bits) and numerators random inputs reach with probability ~2^-63,
    // so build them in normalized space: yn has its top bit set and `shift` zero
    // low bits (ported from Zig u320_div_mg.zig, via Swift and Java).
    @Test
    fun divRem320_160AddBackAndAllOnesLimb() {
        val e = Expect("divRem320_160AddBackAndAllOnesLimb")
        val rng = SplitMix(3)
        val two64 = ONE shl 64
        var addBack = 0
        var allOnes = 0
        for (t in 0 until 20000) {
            val bits = 129 + rng.mod(32)
            val shift = 192 - bits                                  // 32..63
            var yn = randomBits(rng, 192)                           // top bit set
            yn = yn - (yn % (ONE shl shift))                        // clear the low `shift` bits
            val y = yn shr shift
            val top = yn - (yn % two64)                             // the two limbs DIV3BY2 sees
            var xn: BigInt
            if (t % 2 == 0) {
                // Exact multiple of the top limbs + a small tail: the estimate is
                // one too large once the low limb is subtracted.
                val q = randomBits(rng, 128) shr rng.mod(64)
                xn = q * top + u64(rng.next())
                addBack += 1
            } else {
                // Remainder = yn - eps (eps below the low limb) brought down one
                // limb: its top two limbs equal the divisor's.
                val lowLimb = yn % two64
                val epsRange = lowLimb shr shift
                val eps = (if (epsRange.signum() > 0) randomBelow(rng, epsRange) else ZERO) shl shift
                val a = ((yn - eps) shl 64) + u64(rng.next())
                xn = a + u64(rng.next() and 0xFFL) * (yn shl 128)
                allOnes += 1
            }
            xn = xn - (xn % (ONE shl shift))                        // clear the low `shift` bits
            val xs = xn shr shift
            if (xs >= TWO320) {
                continue
            }
            checkDiv(e, xs, y)
        }
        e.expect(addBack > 0 && allOnes > 0) { "addBack $addBack allOnes $allOnes" }
        e.done()
    }

    // ----- isqrt_320 -----

    private fun checkSqrt(e: Expect, r: BigInt) {
        val s = bi(isqrt(u320(r)))
        e.expect(s * s <= r) { "s^2 > r for r=$r" }
        val s1 = s + ONE
        e.expect(s1 * s1 > r) { "(s+1)^2 <= r for r=$r" }
    }

    @Test
    fun isqrt320() {
        val e = Expect("isqrt320")
        val rng = SplitMix(96)
        for (i in 0 until 5000) {
            checkSqrt(e, randomBits(rng, rng.mod(320) + 1))
            // Perfect squares and their neighbours.
            val s = randomBits(rng, 160) shr (i % 160)
            val sq = s * s
            e.expect(bi(isqrt(u320(sq))) == s) { "isqrt($s^2)" }
            if (sq.signum() > 0) {
                e.expect(bi(isqrt(u320(sq - ONE))) == s - ONE) { "isqrt($s^2-1)" }
            }
            e.expect(bi(isqrt(u320(sq + (s shl 1)))) == s) { "isqrt($s^2+2s)" }
        }
        for (r in listOf(
            ZERO, ONE, TWO, BigInt.from(3), BigInt.from(4), POW10_96 - ONE, TWO320 - ONE,
            (ONE shl 128) - ONE, ONE shl 128
        )) {
            checkSqrt(e, r)
        }
        e.done()
    }

    // ----- Go's addition -----

    // The stripped low bits alone decide stickiness: x = c*10^k + 2^j with
    // j < k-1 has every bit of x >> (k-1) a multiple of 5^k, so only the
    // stickyAlfa test sees the remainder. Swift's random and boundary draws never
    // reach this; deterministic (no draws), every k and j, the general kernel and
    // the fixed-k entries.
    @Test
    fun recipmulStrippedBitsSticky() {
        val e = Expect("recipmulStrippedBitsSticky")
        for (k in 2..96) {
            val d = ten10(k)
            for (cf in longArrayOf(0L, 1L, 7L, 12345L)) {
                val base = BigInt.from(cf) * d
                for (j in 0 until k - 1) {
                    val x = base + (ONE shl j)
                    if (x >= POW10_96) {
                        continue
                    }
                    checkDivPow10(e, x, k)
                }
            }
        }
        e.done()
    }
}
