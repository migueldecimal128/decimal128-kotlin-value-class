// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.core.Context
import com.decimal128.kotlin.internal.core.d128_isInfinite
import com.decimal128.kotlin.internal.core.d128_qExp
import com.decimal128.kotlin.internal.core.d128_signFlag
import com.decimal128.kotlin.internal.core.d128_u128
import com.decimal128.kotlin.internal.core.finalize_128_ctxnull
import com.decimal128.kotlin.internal.primitive.RESIDUE_EXACT
import com.decimal128.kotlin.internal.primitive.RESIDUE_LT_HALF
import com.decimal128.kotlin.internal.primitive.fromLoHi_128_64x64
import com.decimal128.kotlin.internal.primitive.pow10_128_dw0
import com.decimal128.kotlin.internal.primitive.pow10_128_dw1
import com.decimal128.kotlin.internal.primitive.udiv128Pow10
import com.decimal128.kotlin.internal.primitive.udiv_64_64x64
import com.decimal128.kotlin.internal.primitive.umulHi_64_64x64
import com.decimal128.kotlin.internal.primitive.unsignedLT
import com.decimal128.kotlin.internal.primitive.urem_64_64x64
import com.decimal128.kotlin.internal.primitive.vReciprocal_64_64_mgNewton

// A small multiple-precision binary floating-point arithmetic, and the correctly
// rounded evaluation built on it: a port of decimal128-c's MultiPrecisionElementary.c,
// itself a port of Go's math/decimal (internal/decimal mp.go and elementary.go), so
// that exp, log, log10, rootn, pow, pown and compound give Go's results bit for bit.
// exp10, ln(1 + x), log2(1 + x), log10(1 + x), e^x - 1 and 10^x - 1, which Go did not
// have when this was ported, use the same evaluation; exp2, log2 and 2^x - 1 are ported
// from Go's later expBaseDec, log2Dec and expm1Dec.
//
// Every operation takes its precision n, in 64-bit words, and truncates its result
// toward zero to n words. An evaluation computes its value at 3 words, takes 37 digits
// (the format's 34 and 3 more), and redoes it at twice the precision if an error of the
// evaluation could change those digits (Ziv's strategy).
//
// Function by function it follows the C (by way of the Java port, whose structure this
// file shares), so that its results are the C's; each function's comment gives the Go
// name it ports. In Kotlin:
//   - a 64-bit word is a Long, compared, divided and shifted as unsigned (unsignedLT,
//     udiv_64_64x64, ushr); Go's bits.Mul64 is umulHi_64_64x64 (the JVM's
//     Math.unsignedMultiplyHigh) and a product, and the carry and borrow of bits.Add64
//     and bits.Sub64 come from carryOfSum and borrowOfDifference;
//   - shl, shr, ushr, and, or and xor are infix functions that bind more loosely than
//     arithmetic, so every expression that mixes them with arithmetic is parenthesized;
//   - a function the C gives a remainder through a pointer returns the quotient only:
//     the remainder, below the divisor, is the dividend's low word less quotient times
//     divisor (remainderOfDivision);
//   - Go's slices are an array, an offset and a length (MultiWordFloat), and the words
//     of an evaluation come from a store (WordArena): a 128-word array first, which every
//     pass in the test inputs fits, and the full 4096-word store of the C only for a pass
//     that does not fit in it (see evaluateWithRisingPrecision);
//   - Kotlin's shifts take the count mod 64, so a shift the C guards (shiftRightOrZero)
//     stays guarded, and every other shift is by less than 64 as in the C.

// MARK: - Words

/** shiftRightOrZero is Go's shr. */
private fun shiftRightOrZero(x: Long, s: Int): Long {
    return if (s >= 64) 0L else (x ushr s)
}

/** leadingZeros64 is Go's lz64. */
private fun leadingZeros64(x: Long): Int {
    return x.countLeadingZeroBits()
}

/** bitLength64 is Go's len64. */
private fun bitLength64(x: Long): Int {
    return 64 - x.countLeadingZeroBits()
}

/** pow10_64 returns 10^k, for k in [0, 19]. */
private fun pow10_64(k: Int): Long {
    return pow10_128_dw0(k)
}

/** carryOfSum is the carry out of a + b + c (c 0 or 1), whose 64-bit sum is sum: Go's bits.Add64's carry. */
private fun carryOfSum(a: Long, b: Long, sum: Long): Long {
    return ((a and b) or ((a or b) and sum.inv())) ushr 63
}

/**
 * borrowOfDifference is the borrow out of a - b - c (c 0 or 1), whose 64-bit difference
 * is difference: Go's bits.Sub64's borrow.
 */
private fun borrowOfDifference(a: Long, b: Long, difference: Long): Long {
    return ((a.inv() and b) or ((a xor b).inv() and difference)) ushr 63
}

/**
 * remainderOfDivision returns the remainder of a division whose dividend has the low word
 * low, by divisor, with the quotient quotient: below the divisor, so its low word.
 */
private fun remainderOfDivision(low: Long, quotient: Long, divisor: Long): Long {
    return low - quotient * divisor
}

/**
 * divide128By64 is Go's bits.Div64, for hi < d: the quotient of hi*2^64 + lo by d
 * (Hacker's Delight's divlu, on 32-bit halves).
 */
internal fun divide128By64(hi: Long, lo: Long, d: Long): Long {
    val base = 1L shl 32
    val s = d.countLeadingZeroBits()
    val v = d shl s
    val vn1 = v ushr 32
    val vn0 = v and 0xffffffffL
    val un32 = if (s == 0) hi else ((hi shl s) or (lo ushr (64 - s)))
    val un10 = lo shl s
    val un1 = un10 ushr 32
    val un0 = un10 and 0xffffffffL
    var q1 = udiv_64_64x64(un32, vn1)
    var rhat = un32 - q1 * vn1
    while (!unsignedLT(q1, base) || unsignedLT((rhat shl 32) + un1, q1 * vn0)) {
        q1 -= 1
        rhat += vn1
        if (!unsignedLT(rhat, base)) {
            break
        }
    }
    val un21 = (un32 shl 32) + un1 - q1 * v
    var q0 = udiv_64_64x64(un21, vn1)
    rhat = un21 - q0 * vn1
    while (!unsignedLT(q0, base) || unsignedLT((rhat shl 32) + un0, q0 * vn0)) {
        q0 -= 1
        rhat += vn1
        if (!unsignedLT(rhat, base)) {
            break
        }
    }
    return (q1 shl 32) + q0
}

// MARK: - Multi-word floats (Go's mpf) and the arena

/**
 * A MultiWordFloat (Go's mpf) is the number (-1)^negative * words * 2^binaryExponent,
 * where words is the integer whose wordCount words, least significant first, are
 * words[offset ..< offset + wordCount]. A nonzero MultiWordFloat returned by a function
 * here is normalized: the top bit of its last word is set. wordCount 0 is zero (Go's nil
 * slice), and its words are never read. Immutable: the C's changes to a copy are new
 * values here.
 */
private value class MultiWordFloat(
    val words: LongArray,
    val offset: Int,
    val wordCount: Int,
    val binaryExponent: Int,
    val negative: Boolean,
) {
    /** word returns word i, least significant first. */
    fun word(i: Int): Long {
        return words[offset + i]
    }

    fun withNegative(neg: Boolean): MultiWordFloat {
        return if (neg == negative) this else MultiWordFloat(words, offset, wordCount, binaryExponent, neg)
    }
}

private val NO_WORDS = LongArray(0)

private val MULTI_WORD_FLOAT_ZERO = MultiWordFloat(NO_WORDS, 0, 0, 0, false)

/** The one word of a half (2^-1): never written. */
private val HALF_WORDS = longArrayOf(1L shl 63)

/** binaryExponentAbove (Go's top) returns the exponent of the power of two just above |x|. */
private fun binaryExponentAbove(x: MultiWordFloat): Int {
    return x.binaryExponent + 64 * x.wordCount
}

/**
 * The words of one evaluation (Go's arena), and the outcome of the evaluation (the C's
 * ev, which its functions set through a pointer). overflowed is set when a request does
 * not fit, and the evaluation's value is not used. In the small store
 * (evaluateWithRisingPrecision) such a request is given words of the full store,
 * allocated then, so that the pass goes on over words of its own (a value computed over
 * words handed out twice could index outside an array). In the full store it is given
 * the store's first words again, so that nothing is written outside it
 * (evaluateWithRisingPrecision sizes its precisions to the full store; this is the
 * backstop). taken is the array of the words the last request was given. The scratch
 * arrays hold what the C keeps in locals: the three-word operands and the six-word
 * product of multiplyFloats and powerOfThreeWords, and the four-word store the C gives an
 * exact power of ten of its own (temporaryArena).
 */
private class WordArena(val words: LongArray, val capacity: Int) {
    var used: Int = 0
    var overflowed: Boolean = false
    var fullStore: LongArray? = null // the small store's spill: the full store
    var fullStoreUsed: Int = 0
    var taken: LongArray = words
    var outcome: Int = 0
    val operandX = LongArray(3)
    val operandY = LongArray(3)
    val product = LongArray(6)
    val powerWords = LongArray(4)
    private var temporary: WordArena? = null

    /**
     * temporaryArena returns an empty four-word store, for a value the C keeps in a store of
     * its own: c in floatFromDecimal, an exact power of ten in scaleByPowerOfTen. Neither
     * outlives the operation that uses it.
     */
    fun temporaryArena(): WordArena {
        var t = temporary
        if (t == null) {
            t = WordArena(LongArray(TEMPORARY_STORE_WORDS), TEMPORARY_STORE_WORDS)
            temporary = t
        }
        t.used = 0
        return t
    }
}

private const val TEMPORARY_STORE_WORDS = 4

/** arenaTakeWords is Go's arenaWords: it returns the offset of k words in a.taken. */
private fun arenaTakeWords(a: WordArena, k: Int): Int {
    if (a.used + k > a.capacity) {
        return arenaTakeWordsBeyond(a, k)
    }
    a.taken = a.words
    val w = a.used
    a.used += k
    return w
}

/** arenaTakeWordsBeyond answers a request the store has no room for (see WordArena). */
private fun arenaTakeWordsBeyond(a: WordArena, k: Int): Int {
    a.overflowed = true
    if (a.capacity >= EVALUATION_STORE_WORDS) {
        a.taken = a.words
        return 0 // k is far below capacity: see evaluateWithRisingPrecision
    }
    var full = a.fullStore
    if (full == null) {
        full = LongArray(EVALUATION_STORE_WORDS)
        a.fullStore = full
    }
    if (a.fullStoreUsed + k > EVALUATION_STORE_WORDS) {
        a.fullStoreUsed = 0 // past any pass the small store serves: its value is not used anyway
    }
    a.taken = full
    val w = a.fullStoreUsed
    a.fullStoreUsed += k
    return w
}

/**
 * copyWords copies k words from s at so to d at dof, ascending, so d may overlap s from
 * below. Up to six words are stored one by one: copyInto costs more than the copy at the
 * sizes these evaluations use (3 to 6 words at the first precision).
 */
private fun copyWords(d: LongArray, dof: Int, s: LongArray, so: Int, k: Int) {
    if (k > 6) {
        s.copyInto(d, dof, so, so + k)
        return
    }
    if (k > 0) {
        d[dof] = s[so]
    }
    if (k > 1) {
        d[dof + 1] = s[so + 1]
    }
    if (k > 2) {
        d[dof + 2] = s[so + 2]
    }
    if (k > 3) {
        d[dof + 3] = s[so + 3]
    }
    if (k > 4) {
        d[dof + 4] = s[so + 4]
    }
    if (k > 5) {
        d[dof + 5] = s[so + 5]
    }
}

/** zeroWords sets k words of d at dof to 0, storing up to six one by one, as copyWords does. */
private fun zeroWords(d: LongArray, dof: Int, k: Int) {
    if (k > 6) {
        d.fill(0L, dof, dof + k)
        return
    }
    if (k > 0) {
        d[dof] = 0L
    }
    if (k > 1) {
        d[dof + 1] = 0L
    }
    if (k > 2) {
        d[dof + 2] = 0L
    }
    if (k > 3) {
        d[dof + 3] = 0L
    }
    if (k > 4) {
        d[dof + 4] = 0L
    }
    if (k > 5) {
        d[dof + 5] = 0L
    }
}

/** arenaTakeZeroedWords is Go's arenaZeros. */
private fun arenaTakeZeroedWords(a: WordArena, k: Int): Int {
    val w = arenaTakeWords(a, k)
    zeroWords(a.taken, w, k)
    return w
}

/** arenaCurrentMark is Go's arenaMark. */
private fun arenaCurrentMark(a: WordArena): Int {
    return a.used
}

/** arenaReleaseToMark is Go's arenaRelease. */
private fun arenaReleaseToMark(a: WordArena, m: Int) {
    a.used = m
}

/**
 * arenaReleaseKeeping (Go's ret) gives back the words handed out since m, and returns x
 * in words of its own (x may be among those given back).
 */
private fun arenaReleaseKeeping(a: WordArena, m: Int, x: MultiWordFloat): MultiWordFloat {
    arenaReleaseToMark(a, m)
    if (x.wordCount == 0) {
        return x
    }
    val w = arenaTakeWords(a, x.wordCount)
    val wa = a.taken
    copyWords(wa, w, x.words, x.offset, x.wordCount) // w is at or below x's words: an ascending copy
    return MultiWordFloat(wa, w, x.wordCount, x.binaryExponent, x.negative)
}

/** copyIntoSlot (Go's mpKeep) copies x, of at most the slot's words, into the slot at so in s. */
private fun copyIntoSlot(s: LongArray, so: Int, x: MultiWordFloat): MultiWordFloat {
    if (x.wordCount == 0) {
        return x
    }
    copyWords(s, so, x.words, x.offset, x.wordCount)
    return MultiWordFloat(s, so, x.wordCount, x.binaryExponent, x.negative)
}

/**
 * normalizeIntoWords (Go's mpNormTo) sets m (n words at mo), which must not overlap w, to
 * the first n words of the integer w (l words at wo), and returns (-1)^neg * w * 2^exp
 * truncated to them.
 */
private fun normalizeIntoWords(
    m: LongArray, mo: Int, n: Int, w: LongArray, wo: Int, lIn: Int, exp: Int, neg: Boolean,
): MultiWordFloat {
    var l = lIn
    while (l > 0 && w[wo + l - 1] == 0L) {
        l--
    }
    if (l == 0) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val lz = leadingZeros64(w[wo + l - 1])
    val d = l - n
    if (d >= 0) {
        val s = wo + d
        if (lz == 0) {
            copyWords(m, mo, w, s, n)
        } else {
            var lo = if (d > 0) w[wo + d - 1] else 0L
            for (i in 0 until n) {
                val hi = w[s + i]
                m[mo + i] = (hi shl lz) or (lo ushr (64 - lz))
                lo = hi
            }
        }
        return MultiWordFloat(m, mo, n, exp + 64 * d - lz, neg)
    }
    for (i in n - 1 downTo 0) {
        val j = l - n + i
        var hi = 0L
        var lo = 0L
        if (j >= 0) {
            hi = w[wo + j]
        }
        if (j >= 1) {
            lo = w[wo + j - 1]
        }
        var v = hi shl lz
        if (lz != 0) {
            v = v or (lo ushr (64 - lz))
        }
        m[mo + i] = v
    }
    return MultiWordFloat(m, mo, n, exp + 64 * (l - n) - lz, neg)
}

/**
 * oneIntoWords sets m (n words at mo) to 1 and returns it: normalizeIntoWords(m, n, {1},
 * 1, 0, false), the C's way of making 1 in a slot.
 */
private fun oneIntoWords(m: LongArray, mo: Int, n: Int): MultiWordFloat {
    zeroWords(m, mo, n - 1)
    m[mo + n - 1] = 1L shl 63
    return MultiWordFloat(m, mo, n, 64 * (1 - n) - 63, false)
}

/** normalizeInArena is Go's mpNorm, of x's words and sign. */
private fun normalizeInArena(a: WordArena, n: Int, x: MultiWordFloat): MultiWordFloat {
    val m = arenaTakeWords(a, n)
    return normalizeIntoWords(a.taken, m, n, x.words, x.offset, x.wordCount, x.binaryExponent, x.negative)
}

/** floatFromWord is Go's mpWord. */
private fun floatFromWord(a: WordArena, n: Int, w: Long): MultiWordFloat {
    if (w == 0L) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val m = arenaTakeZeroedWords(a, n)
    val ma = a.taken
    val lz = leadingZeros64(w)
    ma[m + n - 1] = w shl lz
    return MultiWordFloat(ma, m, n, 64 * (1 - n) - lz, false)
}

/** floatFromUnsigned128 is Go's mpInt. */
private fun floatFromUnsigned128(a: WordArena, n: Int, hiIn: Long, loIn: Long): MultiWordFloat {
    var hi = hiIn
    var lo = loIn
    if (hi == 0L) {
        return floatFromWord(a, n, lo)
    }
    val m = arenaTakeZeroedWords(a, n)
    val ma = a.taken
    val lz = leadingZeros64(hi)
    if (lz != 0) {
        hi = (hi shl lz) or (lo ushr (64 - lz))
        lo = lo shl lz
    }
    ma[m + n - 1] = hi
    if (n >= 2) {
        ma[m + n - 2] = lo
    }
    return MultiWordFloat(ma, m, n, 64 * (2 - n) - lz, false)
}

/** negateFloat is Go's mpNeg. */
private fun negateFloat(x: MultiWordFloat): MultiWordFloat {
    return x.withNegative(!x.negative)
}

/** scaleByPowerOfTwo is Go's mpShift. */
private fun scaleByPowerOfTwo(x: MultiWordFloat, k: Int): MultiWordFloat {
    if (x.wordCount == 0) {
        return x
    }
    return MultiWordFloat(x.words, x.offset, x.wordCount, x.binaryExponent + k, x.negative)
}

// MARK: - Three words

/**
 * topThreeWordsOfProduct (Go's top3) sets z to the first 192 bits of w, the product of
 * two three-word numbers whose top bits are set, and returns how far it shifted them up.
 */
private fun topThreeWordsOfProduct(z: LongArray, zo: Int, w: LongArray): Int {
    val s = (w[5].inv() ushr 63).toInt()
    z[zo] = (w[3] shl s) or shiftRightOrZero(w[2], 64 - s)
    z[zo + 1] = (w[4] shl s) or shiftRightOrZero(w[3], 64 - s)
    z[zo + 2] = (w[5] shl s) or shiftRightOrZero(w[4], 64 - s)
    return s
}

/** multiplyThreeWords is Go's mulWords3: w = x * y, x and y three words at xo and yo. */
private fun multiplyThreeWords(w: LongArray, x: LongArray, xo: Int, y: LongArray, yo: Int) {
    val x0 = x[xo]
    val x1 = x[xo + 1]
    val x2 = x[xo + 2]
    val y0 = y[yo]
    val y1 = y[yo + 1]
    val y2 = y[yo + 2]
    var c: Long
    var s: Long
    var h0 = umulHi_64_64x64(x0, y0)
    var l0 = x0 * y0
    var h1 = umulHi_64_64x64(x0, y1)
    var l1 = x0 * y1
    var h2 = umulHi_64_64x64(x0, y2)
    var l2 = x0 * y2
    val w0 = l0
    var w1 = l1 + h0
    c = carryOfSum(l1, h0, w1)
    var w2 = l2 + h1 + c
    c = carryOfSum(l2, h1, w2)
    var w3 = h2 + c

    h0 = umulHi_64_64x64(x1, y0)
    l0 = x1 * y0
    h1 = umulHi_64_64x64(x1, y1)
    l1 = x1 * y1
    h2 = umulHi_64_64x64(x1, y2)
    l2 = x1 * y2
    s = w1 + l0
    c = carryOfSum(w1, l0, s)
    w1 = s
    s = w2 + l1 + c
    c = carryOfSum(w2, l1, s)
    w2 = s
    s = w3 + l2 + c
    c = carryOfSum(w3, l2, s)
    w3 = s
    var w4 = c
    s = w2 + h0
    c = carryOfSum(w2, h0, s)
    w2 = s
    s = w3 + h1 + c
    c = carryOfSum(w3, h1, s)
    w3 = s
    w4 += h2 + c

    h0 = umulHi_64_64x64(x2, y0)
    l0 = x2 * y0
    h1 = umulHi_64_64x64(x2, y1)
    l1 = x2 * y1
    h2 = umulHi_64_64x64(x2, y2)
    l2 = x2 * y2
    s = w2 + l0
    c = carryOfSum(w2, l0, s)
    w2 = s
    s = w3 + l1 + c
    c = carryOfSum(w3, l1, s)
    w3 = s
    s = w4 + l2 + c
    c = carryOfSum(w4, l2, s)
    w4 = s
    var w5 = c
    s = w3 + h0
    c = carryOfSum(w3, h0, s)
    w3 = s
    s = w4 + h1 + c
    c = carryOfSum(w4, h1, s)
    w4 = s
    w5 += h2 + c

    w[0] = w0
    w[1] = w1
    w[2] = w2
    w[3] = w3
    w[4] = w4
    w[5] = w5
}

/** squareThreeWords is Go's sqrWords3: w = x * x, x three words at xo. */
private fun squareThreeWords(w: LongArray, x: LongArray, xo: Int) {
    val x0 = x[xo]
    val x1 = x[xo + 1]
    val x2 = x[xo + 2]
    var c: Long
    val h01 = umulHi_64_64x64(x0, x1)
    val c1 = x0 * x1
    val h02 = umulHi_64_64x64(x0, x2)
    val l02 = x0 * x2
    val h12 = umulHi_64_64x64(x1, x2)
    val l12 = x1 * x2
    val c2 = h01 + l02
    c = carryOfSum(h01, l02, c2)
    val c3 = h02 + l12 + c
    c = carryOfSum(h02, l12, c3)
    val c4 = h12 + c

    val h0 = umulHi_64_64x64(x0, x0)
    val w0 = x0 * x0
    val h1 = umulHi_64_64x64(x1, x1)
    val l1 = x1 * x1
    val h2 = umulHi_64_64x64(x2, x2)
    val l2 = x2 * x2
    var a = c1 shl 1
    val w1 = a + h0
    c = carryOfSum(a, h0, w1)
    a = (c2 shl 1) or (c1 ushr 63)
    val w2 = a + l1 + c
    c = carryOfSum(a, l1, w2)
    a = (c3 shl 1) or (c2 ushr 63)
    val w3 = a + h1 + c
    c = carryOfSum(a, h1, w3)
    a = (c4 shl 1) or (c3 ushr 63)
    val w4 = a + l2 + c
    c = carryOfSum(a, l2, w4)
    val w5 = (c4 ushr 63) + h2 + c

    w[0] = w0
    w[1] = w1
    w[2] = w2
    w[3] = w3
    w[4] = w4
    w[5] = w5
}

/**
 * powerOfThreeWords (Go's powWords3) sets r to b^u for u >= 1, b the three-word number
 * (at bo) b * 2^bexp with its top bit set, and returns r's exponent. w is six words of
 * scratch.
 */
private fun powerOfThreeWords(r: LongArray, b: LongArray, bo: Int, bexp: Int, u: Long, w: LongArray): Int {
    r[0] = b[bo]
    r[1] = b[bo + 1]
    r[2] = b[bo + 2]
    var exp = bexp
    for (i in bitLength64(u) - 2 downTo 0) {
        squareThreeWords(w, r, 0)
        exp = 2 * exp + 3 * 64 - topThreeWordsOfProduct(r, 0, w)
        if (((u ushr i) and 1L) != 0L) {
            multiplyThreeWords(w, r, 0, b, bo)
            exp += bexp + 3 * 64 - topThreeWordsOfProduct(r, 0, w)
        }
    }
    return exp
}

// MARK: - Arithmetic

/** multiplyFloats is Go's mpMul. */
private fun multiplyFloats(a: WordArena, n: Int, x: MultiWordFloat, y: MultiWordFloat): MultiWordFloat {
    if (x.wordCount == 0 || y.wordCount == 0) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val r = arenaTakeWords(a, n)
    val ra = a.taken
    if (n == 3 && x.wordCount <= 3 && y.wordCount <= 3) {
        val xs = a.operandX
        val ys = a.operandY
        val w = a.product
        xs[0] = 0L
        xs[1] = 0L
        xs[2] = 0L
        ys[0] = 0L
        ys[1] = 0L
        ys[2] = 0L
        for (i in 0 until x.wordCount) {
            xs[3 - x.wordCount + i] = x.word(i)
        }
        for (i in 0 until y.wordCount) {
            ys[3 - y.wordCount + i] = y.word(i)
        }
        multiplyThreeWords(w, xs, 0, ys, 0)
        val exp = x.binaryExponent + y.binaryExponent + 64 * (x.wordCount + y.wordCount - 3)
        val shift = topThreeWordsOfProduct(ra, r, w)
        return MultiWordFloat(ra, r, 3, exp - shift, x.negative != y.negative)
    }
    val m = arenaCurrentMark(a)
    val lw = x.wordCount + y.wordCount
    val w = arenaTakeZeroedWords(a, lw)
    val wa = a.taken
    for (i in 0 until x.wordCount) {
        var c = 0L
        val xi = x.word(i)
        for (j in 0 until y.wordCount) {
            val yj = y.word(j)
            val hi = umulHi_64_64x64(xi, yj)
            val lo = xi * yj
            val t = wa[w + i + j]
            val s = lo + t
            val c1 = carryOfSum(lo, t, s)
            val s2 = s + c
            val c2 = carryOfSum(s, c, s2)
            wa[w + i + j] = s2
            c = hi + c1 + c2
        }
        wa[w + i + y.wordCount] = c
    }
    val z = normalizeIntoWords(ra, r, n, wa, w, lw, x.binaryExponent + y.binaryExponent, x.negative != y.negative)
    arenaReleaseToMark(a, m)
    return z
}

/** multiplyFloatByWord is Go's mpMulWord. */
private fun multiplyFloatByWord(a: WordArena, n: Int, x: MultiWordFloat, w: Long): MultiWordFloat {
    if (x.wordCount == 0 || w == 0L) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val r = arenaTakeWords(a, n)
    val ra = a.taken
    val m = arenaCurrentMark(a)
    val p = arenaTakeWords(a, x.wordCount + 1)
    val pa = a.taken
    var c = 0L
    for (i in 0 until x.wordCount) {
        val xi = x.word(i)
        val hi = umulHi_64_64x64(xi, w)
        val lo = xi * w
        val s = lo + c
        val c1 = carryOfSum(lo, c, s)
        pa[p + i] = s
        c = hi + c1
    }
    pa[p + x.wordCount] = c
    val z = normalizeIntoWords(ra, r, n, pa, p, x.wordCount + 1, x.binaryExponent, x.negative)
    arenaReleaseToMark(a, m)
    return z
}

/**
 * divideBySmallWord (Go's divSmall) returns the quotient of hi*2^64 + lo by d, for hi < d
 * < 2^32 (the remainder is remainderOfDivision(lo, quotient, d)).
 */
private fun divideBySmallWord(hi: Long, lo: Long, d: Long): Long {
    var t = (hi shl 32) or (lo ushr 32)
    val qh = udiv_64_64x64(t, d)
    val r = t - qh * d
    t = (r shl 32) or (lo and 0xffffffffL)
    return (qh shl 32) or udiv_64_64x64(t, d)
}

/**
 * divideFloatByPowerOfTen (the C's divideFloatByPowerOfTen) is divideFloatByWord(a, n, x,
 * 10^k), k from 0 to 19, with reciprocal multiplies in place of the divides: the same quotient
 * words.
 */
private fun divideFloatByPowerOfTen(a: WordArena, n: Int, x: MultiWordFloat, k: Int): MultiWordFloat {
    if (x.wordCount == 0) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val r = arenaTakeWords(a, n)
    val ra = a.taken
    val m = arenaCurrentMark(a)
    val kw = maxOf(n - x.wordCount, 0) + 1
    val lq = x.wordCount + kw
    val q = arenaTakeWords(a, lq)
    val qa = a.taken
    val w = pow10_64(k)
    var rem = 0L
    for (i in x.wordCount - 1 downTo 0) {
        val xi = x.word(i)
        val qi = udiv128Pow10(rem, xi, k)
        rem = remainderOfDivision(xi, qi, w)
        qa[q + i + kw] = qi
    }
    for (i in kw - 1 downTo 0) {
        val qi = udiv128Pow10(rem, 0L, k)
        rem = remainderOfDivision(0L, qi, w)
        qa[q + i] = qi
    }
    val z = normalizeIntoWords(ra, r, n, qa, q, lq, x.binaryExponent - 64 * kw, x.negative)
    arenaReleaseToMark(a, m)
    return z
}

/** divideFloatByWord is Go's mpDivWord. */
private fun divideFloatByWord(a: WordArena, n: Int, x: MultiWordFloat, w: Long): MultiWordFloat {
    if (x.wordCount == 0) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val r = arenaTakeWords(a, n)
    val ra = a.taken
    val m = arenaCurrentMark(a)
    val k = maxOf(n - x.wordCount, 0) + 1
    val lq = x.wordCount + k
    val q = arenaTakeWords(a, lq)
    val qa = a.taken
    var rem = 0L
    if ((w ushr 32) == 0L) {
        for (i in x.wordCount - 1 downTo 0) {
            val xi = x.word(i)
            val qi = divideBySmallWord(rem, xi, w)
            rem = remainderOfDivision(xi, qi, w)
            qa[q + i + k] = qi
        }
        for (i in k - 1 downTo 0) {
            val qi = divideBySmallWord(rem, 0L, w)
            rem = remainderOfDivision(0L, qi, w)
            qa[q + i] = qi
        }
    } else {
        for (i in x.wordCount - 1 downTo 0) {
            val xi = x.word(i)
            val qi = divide128By64(rem, xi, w)
            rem = remainderOfDivision(xi, qi, w)
            qa[q + i + k] = qi
        }
        for (i in k - 1 downTo 0) {
            val qi = divide128By64(rem, 0L, w)
            rem = remainderOfDivision(0L, qi, w)
            qa[q + i] = qi
        }
    }
    val z = normalizeIntoWords(ra, r, n, qa, q, lq, x.binaryExponent - 64 * k, x.negative)
    arenaReleaseToMark(a, m)
    return z
}

/**
 * shiftWordsLeft (Go's shlWords) sets r (at ro), which is zero and long enough, to w (l
 * words at wo) * 2^s.
 */
private fun shiftWordsLeft(r: LongArray, ro: Int, w: LongArray, wo: Int, l: Int, s: Int) {
    val ws = s / 64
    val bs = s % 64
    for (i in 0 until l) {
        r[ro + i + ws] = r[ro + i + ws] or (w[wo + i] shl bs)
        if (bs != 0) {
            r[ro + i + ws + 1] = w[wo + i] ushr (64 - bs)
        }
    }
}

/** compareMagnitudes is Go's mpCmpAbs. */
private fun compareMagnitudes(x: MultiWordFloat, y: MultiWordFloat): Int {
    if (x.wordCount == 0 && y.wordCount == 0) {
        return 0
    }
    if (x.wordCount == 0) {
        return -1
    }
    if (y.wordCount == 0) {
        return 1
    }
    if (binaryExponentAbove(x) != binaryExponentAbove(y)) {
        return if (binaryExponentAbove(x) < binaryExponentAbove(y)) -1 else 1
    }
    var i = x.wordCount - 1
    var j = y.wordCount - 1
    while (i >= 0 && j >= 0) {
        if (x.word(i) != y.word(j)) {
            return if (unsignedLT(x.word(i), y.word(j))) -1 else 1
        }
        i--
        j--
    }
    while (i >= 0) {
        if (x.word(i) != 0L) {
            return 1
        }
        i--
    }
    while (j >= 0) {
        if (y.word(j) != 0L) {
            return -1
        }
        j--
    }
    return 0
}

/** addFloats is Go's mpAdd. */
private fun addFloats(a: WordArena, n: Int, xIn: MultiWordFloat, yIn: MultiWordFloat): MultiWordFloat {
    var x = xIn
    var y = yIn
    if (x.wordCount == 0) {
        return normalizeInArena(a, n, y)
    }
    if (y.wordCount == 0) {
        return normalizeInArena(a, n, x)
    }
    if (binaryExponentAbove(x) < binaryExponentAbove(y)) {
        val t = x
        x = y
        y = t
    }
    if (binaryExponentAbove(x) - binaryExponentAbove(y) > 64 * n + 64) {
        return normalizeInArena(a, n, x)
    }
    val sub = x.negative != y.negative
    if (sub && compareMagnitudes(x, y) < 0) {
        val t = x
        x = y
        y = t
    }
    val r = arenaTakeWords(a, n)
    val ra = a.taken
    val m = arenaCurrentMark(a)
    val e = minOf(x.binaryExponent, y.binaryExponent)
    val sx = x.binaryExponent - e
    val sy = y.binaryExponent - e
    val l = maxOf(x.wordCount + sx / 64, y.wordCount + sy / 64) + 2
    val p = arenaTakeZeroedWords(a, l)
    val pa = a.taken
    shiftWordsLeft(pa, p, x.words, x.offset, x.wordCount, sx)
    val ws = sy / 64
    val bs = sy % 64
    var c = 0L
    var low = 0L
    val t = p + ws
    for (i in 0 until y.wordCount) {
        val w = y.word(i)
        val v = (w shl bs) or low
        low = 0L
        if (bs != 0) {
            low = w ushr (64 - bs)
        }
        val ti = pa[t + i]
        if (sub) {
            val d = ti - v - c
            c = borrowOfDifference(ti, v, d)
            pa[t + i] = d
        } else {
            val s = ti + v + c
            c = carryOfSum(ti, v, s)
            pa[t + i] = s
        }
    }
    var i = y.wordCount
    while ((c or low) != 0L) {
        val ti = pa[t + i]
        if (sub) {
            val d = ti - low - c
            c = borrowOfDifference(ti, low, d)
            pa[t + i] = d
        } else {
            val s = ti + low + c
            c = carryOfSum(ti, low, s)
            pa[t + i] = s
        }
        low = 0L
        i++
    }
    val z = normalizeIntoWords(ra, r, n, pa, p, l, e, x.negative)
    arenaReleaseToMark(a, m)
    return z
}

/** subtractFloats is Go's mpSub. */
private fun subtractFloats(a: WordArena, n: Int, x: MultiWordFloat, y: MultiWordFloat): MultiWordFloat {
    return addFloats(a, n, x, negateFloat(y))
}

/** wordReciprocal (Go's reciprocal) returns floor((2^128-1)/d) - 2^64 for d with its top bit set. */
// As in C: by Moller and Granlund's table seed and Newton steps, without the 128/64 divide.
private fun wordReciprocal(d: Long): Long {
    return vReciprocal_64_64_mgNewton(d)
}

/**
 * divideByReciprocal (Go's divRecip) returns the quotient of hi*2^64 + lo by d, whose top
 * bit is set and whose reciprocal is inv, for hi < d (the remainder is
 * remainderOfDivision(lo, quotient, d)).
 */
private fun divideByReciprocal(hi: Long, lo: Long, d: Long, inv: Long): Long {
    var q = umulHi_64_64x64(inv, hi)
    var q0 = inv * hi
    val s = q0 + lo
    val c = carryOfSum(q0, lo, s)
    q0 = s
    q = q + hi + c
    q++
    var r = lo - q * d
    if (unsignedLT(q0, r)) {
        q--
        r += d
    }
    if (!unsignedLT(r, d)) {
        q++
    }
    return q
}

/**
 * divideWords (Go's divWords) sets q (lq words at qo) to the quotient of the integer u (lu
 * words at uo) by v (nv words at vo), whose top bit is set. The top word of u is zero, lq
 * = lu - nv, and u is overwritten.
 */
private fun divideWords(q: LongArray, qo: Int, lq: Int, u: LongArray, uo: Int, v: LongArray, vo: Int, nv: Int) {
    val inv = wordReciprocal(v[vo + nv - 1])
    if (nv == 1) {
        var r = 0L
        val v0 = v[vo]
        for (i in lq - 1 downTo 0) {
            val ui = u[uo + i]
            val qi = divideByReciprocal(r, ui, v0, inv)
            r = remainderOfDivision(ui, qi, v0)
            q[qo + i] = qi
        }
        return
    }
    val vn1 = v[vo + nv - 1]
    val vn2 = v[vo + nv - 2]
    for (j in lq - 1 downTo 0) {
        var qhat = -1L
        val ujn = u[uo + j + nv]
        if (unsignedLT(ujn, vn1)) {
            val ujn1 = u[uo + j + nv - 1]
            qhat = divideByReciprocal(ujn, ujn1, vn1, inv)
            var rhat = remainderOfDivision(ujn1, qhat, vn1)
            while (true) {
                val hi = umulHi_64_64x64(qhat, vn2)
                val lo = qhat * vn2
                if (unsignedLT(hi, rhat) || (hi == rhat && !unsignedLT(u[uo + j + nv - 2], lo))) {
                    break
                }
                qhat--
                rhat += vn1
                if (unsignedLT(rhat, vn1)) {
                    break
                }
            }
        }
        var borrow = 0L
        var carry = 0L
        for (i in 0 until nv) {
            val vi = v[vo + i]
            val hi = umulHi_64_64x64(qhat, vi)
            val lo = qhat * vi
            val s = lo + carry
            val c = carryOfSum(lo, carry, s)
            carry = hi + c
            val ui = u[uo + j + i]
            val d = ui - s - borrow
            borrow = borrowOfDifference(ui, s, d)
            u[uo + j + i] = d
        }
        val ujnv = u[uo + j + nv]
        val d = ujnv - carry - borrow
        borrow = borrowOfDifference(ujnv, carry, d)
        u[uo + j + nv] = d
        if (borrow != 0L) {
            qhat--
            var c = 0L
            for (i in 0 until nv) {
                val ui = u[uo + j + i]
                val vi = v[vo + i]
                val s = ui + vi + c
                c = carryOfSum(ui, vi, s)
                u[uo + j + i] = s
            }
            u[uo + j + nv] += c
        }
        q[qo + j] = qhat
    }
}

/** divideFloats is Go's mpDiv. */
private fun divideFloats(a: WordArena, n: Int, x: MultiWordFloat, y: MultiWordFloat): MultiWordFloat {
    if (x.wordCount == 0) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val r = arenaTakeWords(a, n)
    val ra = a.taken
    val m = arenaCurrentMark(a)
    val k = maxOf(n + 1 + y.wordCount - x.wordCount, 0)
    val lu = k + x.wordCount + 1
    val u = arenaTakeZeroedWords(a, lu)
    val ua = a.taken
    copyWords(ua, u + k, x.words, x.offset, x.wordCount)
    val lq = lu - y.wordCount
    val q = arenaTakeWords(a, lq)
    val qa = a.taken
    divideWords(qa, q, lq, ua, u, y.words, y.offset, y.wordCount)
    val z = normalizeIntoWords(
        ra, r, n, qa, q, lq, x.binaryExponent - 64 * k - y.binaryExponent, x.negative != y.negative,
    )
    arenaReleaseToMark(a, m)
    return z
}

/** The most words divideWordStrings takes in its dividend or its divisor. */
internal const val WORD_STRING_MAX_WORDS: Int = 24

/**
 * divideWordStrings sets quotient to floor(dividend / divisor), where both are unsigned
 * integers stored as words, least significant first, and returns whether the remainder
 * is nonzero. divisor's top word is not zero, divisorCount <= dividendCount <=
 * WORD_STRING_MAX_WORDS, and quotient has room for dividendCount - divisorCount + 2
 * words, the top ones zero.
 */
internal fun divideWordStrings(
    quotient: LongArray, dividend: LongArray, dividendCount: Int, divisor: LongArray, divisorCount: Int,
): Boolean {
    if (divisorCount == 1) {
        // One word: the reciprocal division (divideByReciprocal) on the divisor
        // shifted up to set its top bit, and the dividend shifted with it.
        val shift = leadingZeros64(divisor[0])
        val normalized = divisor[0] shl shift
        val inverse = wordReciprocal(normalized)
        var remainder = if (shift == 0) 0L else (dividend[dividendCount - 1] ushr (64 - shift))
        for (i in dividendCount - 1 downTo 0) {
            val below = if (i > 0) dividend[i - 1] else 0L
            val word = if (shift == 0) dividend[i] else ((dividend[i] shl shift) or (below ushr (64 - shift)))
            val qi = divideByReciprocal(remainder, word, normalized, inverse)
            remainder = remainderOfDivision(word, qi, normalized)
            quotient[i] = qi
        }
        quotient[dividendCount] = 0L
        return remainder != 0L
    }
    // Knuth's algorithm D (divideWords) on the operands shifted so that the
    // divisor's top bit is set, with a zero word on top of the dividend.
    val shiftedDivisor = LongArray(WORD_STRING_MAX_WORDS)
    val shiftedDividend = LongArray(WORD_STRING_MAX_WORDS + 2)
    val shift = leadingZeros64(divisor[divisorCount - 1])
    for (i in divisorCount - 1 downTo 0) {
        val below = if (i > 0) divisor[i - 1] else 0L
        shiftedDivisor[i] = if (shift == 0) divisor[i] else ((divisor[i] shl shift) or (below ushr (64 - shift)))
    }
    for (i in dividendCount downTo 0) {
        val word = if (i < dividendCount) dividend[i] else 0L
        val below = if (i > 0) dividend[i - 1] else 0L
        shiftedDividend[i] = if (shift == 0) word else ((word shl shift) or (below ushr (64 - shift)))
    }
    shiftedDividend[dividendCount + 1] = 0L
    val dividendWords = dividendCount + 2
    divideWords(quotient, 0, dividendWords - divisorCount, shiftedDividend, 0, shiftedDivisor, 0, divisorCount)
    for (i in 0 until divisorCount) {
        if (shiftedDividend[i] != 0L) {
            return true
        }
    }
    return false
}

// MARK: - 128-bit integers

/** An unsigned 128-bit integer (Go's bid.Uint128). Immutable. */
internal value class UnsignedInt128(val hi: Long, val lo: Long)

private val UNSIGNED_ZERO = UnsignedInt128(0L, 0L)
private val UNSIGNED_ONE = UnsignedInt128(0L, 1L)

/** makeUnsigned128 is Go's u128. */
private fun makeUnsigned128(hi: Long, lo: Long): UnsignedInt128 {
    if (hi == 0L && (lo == 0L || lo == 1L)) {
        return if (lo == 0L) UNSIGNED_ZERO else UNSIGNED_ONE
    }
    return UnsignedInt128(hi, lo)
}

private val POWERS_OF_TEN_128: Array<UnsignedInt128> = Array(39) { k -> UnsignedInt128(pow10_128_dw1(k), pow10_128_dw0(k)) }

/** powerOfTen128 (Go's pow10U) returns 10^k, for k in [0, 38]. */
private fun powerOfTen128(k: Int): UnsignedInt128 {
    return POWERS_OF_TEN_128[k]
}

/** compareUnsigned128 is Go's cmpU. */
private fun compareUnsigned128(a: UnsignedInt128, b: UnsignedInt128): Int {
    if (a.hi != b.hi) {
        return if (unsignedLT(a.hi, b.hi)) -1 else 1
    }
    if (a.lo != b.lo) {
        return if (unsignedLT(a.lo, b.lo)) -1 else 1
    }
    return 0
}

/** isOneUnsigned128 is Go's isOneU. */
private fun isOneUnsigned128(a: UnsignedInt128): Boolean {
    return a.hi == 0L && a.lo == 1L
}

/** isZeroUnsigned128 is Go's isZeroU. */
private fun isZeroUnsigned128(a: UnsignedInt128): Boolean {
    return (a.hi or a.lo) == 0L
}

/** addUnsigned128 is Go's addU. */
private fun addUnsigned128(a: UnsignedInt128, b: UnsignedInt128): UnsignedInt128 {
    val lo = a.lo + b.lo
    val c = carryOfSum(a.lo, b.lo, lo)
    return makeUnsigned128(a.hi + b.hi + c, lo)
}

/** subtractUnsigned128 is Go's subU. */
private fun subtractUnsigned128(a: UnsignedInt128, b: UnsignedInt128): UnsignedInt128 {
    val lo = a.lo - b.lo
    val c = borrowOfDifference(a.lo, b.lo, lo)
    return makeUnsigned128(a.hi - b.hi - c, lo)
}

/**
 * multiplyUnsigned128 (Go's mulU) returns a * b, which fits in 128 bits when
 * productFitsUnsigned128(a, b) (the C's fits).
 */
private fun multiplyUnsigned128(a: UnsignedInt128, b: UnsignedInt128): UnsignedInt128 {
    if (a.hi != 0L && b.hi != 0L) {
        return UNSIGNED_ZERO
    }
    var hi = umulHi_64_64x64(a.lo, b.lo)
    val lo = a.lo * b.lo
    hi += a.hi * b.lo
    hi += a.lo * b.hi
    return makeUnsigned128(hi, lo)
}

/** productFitsUnsigned128 is multiplyUnsigned128's fits: whether a * b fits in 128 bits. */
private fun productFitsUnsigned128(a: UnsignedInt128, b: UnsignedInt128): Boolean {
    if (a.hi != 0L && b.hi != 0L) {
        return false
    }
    val hi = umulHi_64_64x64(a.lo, b.lo)
    val h1 = umulHi_64_64x64(a.hi, b.lo)
    val l1 = a.hi * b.lo
    val h2 = umulHi_64_64x64(a.lo, b.hi)
    val l2 = a.lo * b.hi
    val s1 = hi + l1
    val c1 = carryOfSum(hi, l1, s1)
    val s2 = s1 + l2
    val c2 = carryOfSum(s1, l2, s2)
    return (h1 or h2 or c1 or c2) == 0L
}

/**
 * divideUnsigned128ByWord (Go's divWordU) returns the quotient of a by d (the remainder is
 * remainderOfDivision(a.lo, quotient.lo, d)).
 */
private fun divideUnsigned128ByWord(a: UnsignedInt128, d: Long): UnsignedInt128 {
    val hi = udiv_64_64x64(a.hi, d)
    val r = urem_64_64x64(a.hi, d)
    val lo = divide128By64(r, a.lo, d)
    return makeUnsigned128(hi, lo)
}

/** bitLengthUnsigned128 is Go's lenU. */
private fun bitLengthUnsigned128(a: UnsignedInt128): Int {
    if (a.hi != 0L) {
        return 64 + bitLength64(a.hi)
    }
    return bitLength64(a.lo)
}

/** decimalDigitCount128 (Go's digitsU) returns the number of decimal digits of a, and 0 for zero. */
private fun decimalDigitCount128(a: UnsignedInt128): Int {
    var d = (bitLengthUnsigned128(a) * 1233) shr 12
    if (d < 39 && compareUnsigned128(a, powerOfTen128(d)) >= 0) {
        d++
    }
    return d
}

/** A 128-bit integer and a count or an exponent: the C's value and int out-parameter. */
private value class CoefficientAndCount(val c: UnsignedInt128, val count: Int)

/**
 * stripTrailingZeros128 (Go's stripU) returns a nonzero a without its trailing decimal
 * zeros, and how many there were.
 */
private fun stripTrailingZeros128(aIn: UnsignedInt128): CoefficientAndCount {
    var a = aIn
    var n = 0
    while ((a.lo and 1L) == 0L) {
        val q = divideUnsigned128ByWord(a, 10L)
        if (remainderOfDivision(a.lo, q.lo, 10L) != 0L) {
            break
        }
        a = q
        n++
    }
    return CoefficientAndCount(a, n)
}

/**
 * powerUnsigned128 (Go's powU) returns a^n, or null when it does not fit in 128 bits (the
 * C's ok false). n is unsigned in the C; the callers pass at most 128.
 */
private fun powerUnsigned128(a: UnsignedInt128, n: Int): UnsignedInt128? {
    val un = n.toLong() and 0xffffffffL
    val l = bitLengthUnsigned128(a).toLong()
    if (l > 1 && (un >= 128 || (l - 1) * un >= 128)) {
        return null
    }
    var r = UNSIGNED_ONE
    for (i in bitLength64(un) - 1 downTo 0) {
        if (!productFitsUnsigned128(r, r)) {
            return null
        }
        r = multiplyUnsigned128(r, r)
        if (((un ushr i) and 1L) != 0L) {
            if (!productFitsUnsigned128(r, a)) {
                return null
            }
            r = multiplyUnsigned128(r, a)
        }
    }
    return r
}

// MARK: - Decimals

/** The kinds of an UnpackedDecimal, as Go's bid.Kind. */
internal const val UNPACKED_FINITE: Int = 0
internal const val UNPACKED_INFINITY: Int = 1
internal const val UNPACKED_NAN: Int = 2

/** An unpacked decimal (Go's dec): a finite one is (-1)^negative * coefficient * 10^exponent. Immutable. */
internal value class UnpackedDecimal(
    val kind: Int,
    val negative: Boolean,
    val coefficient: UnsignedInt128,
    val exponent: Int,
)

/**
 * A value to be rounded (Go's result): for a finite one, (-1)^negative * (coefficient + f)
 * * 10^exponent, with f zero unless sticky is set, and then strictly between 0 and 1.
 */
// Not a value class in this repo: 8 slots, over the 6-slot register-return limit
// (workorder KotlinValueClassWorkOrder.md §12.4).
internal class UnroundedResult(val value: UnpackedDecimal, val sticky: Boolean)

/** farExp is an exponent beyond every format's range in either direction. */
private const val FAR_EXPONENT = 1 shl 24

/** clampExponent is Go's clampExp. */
private fun clampExponent(e: Long): Int {
    return minOf(maxOf(e, -FAR_EXPONENT.toLong()), FAR_EXPONENT.toLong()).toInt()
}

/** multiplyExponent (Go's mulExp) returns e * n, limited to +-2*farExp. */
private fun multiplyExponent(e: Int, n: Long): Long {
    if (e == 0 || n == 0L) {
        return 0L
    }
    if (n > FAR_EXPONENT || n < -FAR_EXPONENT) {
        if ((e < 0) != (n < 0)) {
            return -2L * FAR_EXPONENT
        }
        return 2L * FAR_EXPONENT
    }
    return e.toLong() * n
}

private const val DECIMAL128_DIGITS = 34 // decimal128's digits

/** nanResult is Go's resNaN. */
private fun nanResult(): UnroundedResult {
    return UnroundedResult(UnpackedDecimal(UNPACKED_NAN, false, UNSIGNED_ZERO, 0), false)
}

/** infinityResult is Go's resInf. */
private fun infinityResult(neg: Boolean): UnroundedResult {
    return UnroundedResult(UnpackedDecimal(UNPACKED_INFINITY, neg, UNSIGNED_ZERO, 0), false)
}

/** zeroResult is Go's resZero. */
private fun zeroResult(neg: Boolean, e: Long): UnroundedResult {
    return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, neg, UNSIGNED_ZERO, clampExponent(e)), false)
}

/** oneResult is Go's resOne. */
private fun oneResult(): UnroundedResult {
    return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, false, UNSIGNED_ONE, 0), false)
}

/**
 * exactResult (Go's exact) returns the result for the exact value (-1)^neg * c * 10^e,
 * written with the exponent nearest to pref that the precision allows.
 */
private fun exactResult(neg: Boolean, cIn: UnsignedInt128, eIn: Long, pref: Long): UnroundedResult {
    var c = cIn
    var e = eIn
    if (isZeroUnsigned128(c)) {
        return zeroResult(neg, pref)
    }
    val k = minOf(e - pref, (DECIMAL128_DIGITS - decimalDigitCount128(c)).toLong())
    if (k > 0) {
        c = multiplyUnsigned128(c, powerOfTen128(k.toInt()))
        e -= k
    }
    return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, neg, c, clampExponent(e)), false)
}

/**
 * stripOperandTrailingZeros (Go's strip) returns x, finite and not zero, with no trailing
 * zeros: the coefficient and the exponent.
 */
private fun stripOperandTrailingZeros(x: UnpackedDecimal): CoefficientAndCount {
    val s = stripTrailingZeros128(x.coefficient)
    return CoefficientAndCount(s.c, x.exponent + s.count)
}

/** isExactlyOne is Go's isOne. */
private fun isExactlyOne(c: UnsignedInt128, e: Int): Boolean {
    return isOneUnsigned128(c) && e == 0
}

/** isBelowOne is Go's belowOne. */
private fun isBelowOne(c: UnsignedInt128, e: Int): Boolean {
    return decimalDigitCount128(c) + e <= 0
}

/** isZeroOperand is Go's decIsZero. */
private fun isZeroOperand(x: UnpackedDecimal): Boolean {
    return x.kind == UNPACKED_FINITE && isZeroUnsigned128(x.coefficient)
}

/** An exact power N * 10^exp (exactPower's out-parameters). */
private value class ExactPowerValue(val bigN: UnsignedInt128, val exp: Long)

/**
 * exactPower (Go's powExact) returns (c * 10^e)^n as N * 10^exp when that is a decimal of
 * at most 38 digits, and null otherwise; c has no trailing zeros and n is not 0.
 */
private fun exactPower(cIn: UnsignedInt128, e: Int, n: Long): ExactPowerValue? {
    var c = cIn
    val exp = multiplyExponent(e, n)
    if (isOneUnsigned128(c)) {
        return ExactPowerValue(c, exp)
    }
    if (n > 127 || n < -127) {
        return null
    }
    if (n > 0) {
        val p = powerUnsigned128(c, n.toInt())
        return if (p == null) null else ExactPowerValue(p, exp)
    }
    val m = -n
    if ((c.hi == 0L && (c.lo and (c.lo - 1)) == 0L) || (c.lo == 0L && (c.hi and (c.hi - 1)) == 0L)) {
        // 1/2^a = 5^a / 10^a
        val a = (bitLengthUnsigned128(c) - 1).toLong() * m
        if (a > 55) {
            return null
        }
        val p = powerUnsigned128(makeUnsigned128(0L, 5L), a.toInt())
        return if (p == null) null else ExactPowerValue(p, exp - a)
    }
    // 1/5^b = 2^b / 10^b
    var b = 0L
    while (true) {
        val q = divideUnsigned128ByWord(c, 5L)
        if (remainderOfDivision(c.lo, q.lo, 5L) != 0L) {
            break
        }
        c = q
        b++
    }
    if (!isOneUnsigned128(c) || b * m > 127) {
        return null
    }
    b *= m
    val p = if (b >= 64) makeUnsigned128(1L shl (b - 64).toInt(), 0L) else makeUnsigned128(0L, 1L shl b.toInt())
    return ExactPowerValue(p, exp - b)
}

/**
 * onePlusOperand (Go's onePlus) returns 1 + x as c * 10^e with c below 10^38 and no
 * trailing zeros, if it can be written so, and null otherwise. x is finite, not zero and
 * above -1.
 */
private fun onePlusOperand(x: UnpackedDecimal): CoefficientAndCount? {
    val s = stripOperandTrailingZeros(x)
    var c = s.c
    val e = s.count
    if (e >= 0) {
        if (x.negative || e > 37) {
            return null
        }
        val p = powerOfTen128(e)
        if (!productFitsUnsigned128(c, p)) {
            return null
        }
        var v = multiplyUnsigned128(c, p)
        if (compareUnsigned128(v, powerOfTen128(38)) >= 0) {
            return null
        }
        v = addUnsigned128(v, UNSIGNED_ONE)
        val t = stripTrailingZeros128(v)
        return if (compareUnsigned128(t.c, powerOfTen128(38)) < 0) t else null
    }
    if (-e > 37) {
        return null
    }
    val one = powerOfTen128(-e)
    c = if (x.negative) subtractUnsigned128(one, c) else addUnsigned128(one, c)
    val t = stripTrailingZeros128(c)
    return CoefficientAndCount(t.c, e + t.count)
}

// MARK: - Constants

private const val LN2_BINARY_EXPONENT = -576
private const val LN10_BINARY_EXPONENT = -574
private const val LOG_CONSTANT_WORDS = 9

private const val MAX_POWER_OF_TEN_RECIPROCAL = 38

/**
 * powerOfTenReciprocal returns the first 192 bits of 10^-k (POWER_OF_TEN_RECIPROCALS).
 * The functions here never write the words of an operand, so the constant tables can be
 * operands.
 */
private fun powerOfTenReciprocal(k: Int): MultiWordFloat {
    return MultiWordFloat(
        POWER_OF_TEN_RECIPROCALS[k - 1], 0, 3, -(bitLengthUnsigned128(powerOfTen128(k)) + 191), false,
    )
}

// MARK: - Powers of ten

/** powerOfTenFloat is Go's mpPow10. */
private fun powerOfTenFloat(a: WordArena, n: Int, e: Int): MultiWordFloat {
    val u = if (e < 0) -e.toLong() else e.toLong()
    val m0 = arenaCurrentMark(a)
    if (u < 20) {
        if (e < 0) {
            return arenaReleaseKeeping(a, m0, divideFloatByPowerOfTen(a, n, floatFromWord(a, n, 1L), u.toInt()))
        }
        return floatFromWord(a, n, pow10_64(u.toInt()))
    }
    val slot = arenaTakeWords(a, n + 1)
    val slotWords = a.taken
    var r = oneIntoWords(slotWords, slot, n + 1)
    val p = floatFromWord(a, n + 1, 10L)
    for (i in bitLength64(u) - 1 downTo 0) {
        val m = arenaCurrentMark(a)
        var t = multiplyFloats(a, n + 1, r, r)
        if (((u ushr i) and 1L) != 0L) {
            t = multiplyFloats(a, n + 1, t, p)
        }
        r = copyIntoSlot(slotWords, slot, t)
        arenaReleaseToMark(a, m)
    }
    if (e < 0) {
        return arenaReleaseKeeping(a, m0, divideFloats(a, n, floatFromWord(a, n + 1, 1L), r))
    }
    return arenaReleaseKeeping(a, m0, normalizeInArena(a, n, r.withNegative(false)))
}

private const val MAX_EXACT_POWER_OF_TEN = 76

/** exactPowerOfTenFloat is Go's mpPow10Exact. */
private fun exactPowerOfTenFloat(a: WordArena, k: Int, w: LongArray): MultiWordFloat {
    if (k <= 38) {
        val p = powerOfTen128(k)
        if (p.hi == 0L) {
            return floatFromWord(a, 1, p.lo)
        }
        return floatFromUnsigned128(a, 2, p.hi, p.lo)
    }
    val x = powerOfTen128(38)
    val y = powerOfTen128(k - 38)
    var c: Long
    var hi: Long
    var lo: Long
    var s: Long
    w[1] = umulHi_64_64x64(x.lo, y.lo)
    w[0] = x.lo * y.lo
    hi = umulHi_64_64x64(x.hi, y.lo)
    lo = x.hi * y.lo
    s = w[1] + lo
    c = carryOfSum(w[1], lo, s)
    w[1] = s
    w[2] = hi + c
    hi = umulHi_64_64x64(x.lo, y.hi)
    lo = x.lo * y.hi
    s = w[1] + lo
    c = carryOfSum(w[1], lo, s)
    w[1] = s
    s = w[2] + hi + c
    c = carryOfSum(w[2], hi, s)
    w[2] = s
    w[3] = c
    hi = umulHi_64_64x64(x.hi, y.hi)
    lo = x.hi * y.hi
    s = w[2] + lo
    c = carryOfSum(w[2], lo, s)
    w[2] = s
    w[3] += hi + c
    var l = 4
    while (w[l - 1] == 0L) {
        l--
    }
    val m = arenaTakeWords(a, l)
    return normalizeIntoWords(a.taken, m, l, w, 0, l, 0, false)
}

/**
 * floatFromDecimal (Go's mpDec) returns (-1)^neg * c * 10^e to within four units in the
 * last of n words.
 */
private fun floatFromDecimal(a: WordArena, n: Int, neg: Boolean, c: UnsignedInt128, e: Int): MultiWordFloat {
    if (e < 0 && -e <= MAX_POWER_OF_TEN_RECIPROCAL && n == 3) {
        // c in a store of its own, as the C does (it is not the arena's).
        val t = a.temporaryArena()
        val v = multiplyFloats(a, n, floatFromUnsigned128(t, n, c.hi, c.lo), powerOfTenReciprocal(-e))
        return v.withNegative(neg)
    }
    val m = arenaCurrentMark(a)
    var v = floatFromUnsigned128(a, n, c.hi, c.lo)
    if (e > 0 && e < 20) {
        v = multiplyFloatByWord(a, n, v, pow10_64(e))
    } else if (e < 0 && -e < 20) {
        v = divideFloatByPowerOfTen(a, n, v, -e)
    } else if (e > 0 && e <= MAX_EXACT_POWER_OF_TEN) {
        v = multiplyFloats(a, n, v, exactPowerOfTenFloat(a, e, a.powerWords))
    } else if (e < 0 && -e <= MAX_EXACT_POWER_OF_TEN) {
        v = divideFloats(a, n, v, exactPowerOfTenFloat(a, -e, a.powerWords))
    } else if (e != 0) {
        v = multiplyFloats(a, n, v, powerOfTenFloat(a, n, e))
    }
    return arenaReleaseKeeping(a, m, v.withNegative(neg))
}

/**
 * scaleByPowerOfTen (Go's mpScale10) returns v * 10^-q to within four units in the last of
 * n words.
 */
private fun scaleByPowerOfTen(a: WordArena, n: Int, v: MultiWordFloat, q: Int): MultiWordFloat {
    if (q == 0) {
        return normalizeInArena(a, n, v)
    }
    if (q > 0 && q <= MAX_POWER_OF_TEN_RECIPROCAL && n == 3) {
        return multiplyFloats(a, n, v, powerOfTenReciprocal(q))
    }
    if (q < 0 && q >= -MAX_EXACT_POWER_OF_TEN) {
        // The exact power in a store of its own, as the C does.
        return multiplyFloats(a, n, v, exactPowerOfTenFloat(a.temporaryArena(), -q, a.powerWords))
    }
    if (q > 0 && q <= MAX_EXACT_POWER_OF_TEN) {
        return divideFloats(a, n, v, exactPowerOfTenFloat(a.temporaryArena(), q, a.powerWords))
    }
    val m = arenaCurrentMark(a)
    return arenaReleaseKeeping(a, m, multiplyFloats(a, n, v, powerOfTenFloat(a, n, -q)))
}

// MARK: - Powers, logarithms, the exponential

// The outcomes of an evaluation other than a value (Go's ev* constants).
private const val EVALUATION_VALUE = 0
private const val EVALUATION_JUST_ABOVE = 1
private const val EVALUATION_JUST_BELOW = 2
private const val EVALUATION_OVERFLOW = 3
private const val EVALUATION_UNDERFLOW = 4

private const val MAX_POWER_BY_SQUARING = 1 shl 20

/**
 * integerPower (Go's mpPowInt) returns b^k for a positive b and |k| <= 2^20, by repeated
 * squaring. It sets a.outcome.
 */
private fun integerPower(a: WordArena, n: Int, b: MultiWordFloat, k: Long): MultiWordFloat {
    val u = if (k < 0) -k else k
    var huge = false
    var tiny = false
    val t = binaryExponentAbove(b).toLong()
    if (t > 1) {
        huge = unsignedLT(1L shl 24, u * (t - 1))
    } else if (t < 0) {
        tiny = unsignedLT(1L shl 24, u * -t)
    }
    if ((huge && k > 0) || (tiny && k < 0)) {
        a.outcome = EVALUATION_OVERFLOW
        return MULTI_WORD_FLOAT_ZERO
    }
    if (huge || tiny) {
        a.outcome = EVALUATION_UNDERFLOW
        return MULTI_WORD_FLOAT_ZERO
    }
    a.outcome = EVALUATION_VALUE
    val m0 = arenaCurrentMark(a)
    val slot = arenaTakeWords(a, n)
    val slotWords = a.taken
    if (u == 0L) {
        return oneIntoWords(slotWords, slot, n)
    }
    var r: MultiWordFloat
    if (n == 3 && b.wordCount == 3) {
        val w = a.operandX
        val exp = powerOfThreeWords(w, b.words, b.offset, b.binaryExponent, u, a.product)
        slotWords[slot] = w[0]
        slotWords[slot + 1] = w[1]
        slotWords[slot + 2] = w[2]
        r = MultiWordFloat(slotWords, slot, 3, exp, false)
    } else {
        r = normalizeIntoWords(slotWords, slot, n, b.words, b.offset, b.wordCount, b.binaryExponent, b.negative)
        var i = bitLength64(u) - 2
        while (i >= 0 && !a.overflowed) {
            val m = arenaCurrentMark(a)
            var tt = multiplyFloats(a, n, r, r)
            if (((u ushr i) and 1L) != 0L) {
                tt = multiplyFloats(a, n, tt, b)
            }
            r = copyIntoSlot(slotWords, slot, tt)
            arenaReleaseToMark(a, m)
            i--
        }
    }
    if (k < 0) {
        r = divideFloats(a, n, floatFromWord(a, n, 1L), r)
    }
    return arenaReleaseKeeping(a, m0, r)
}

/** seriesTermWords is Go's termWords. */
private fun seriesTermWords(n: Int, top: Int): Int {
    return minOf(maxOf((64 * n + top + 8 + bitLength64(n.toLong()) + 63) / 64, 1), n)
}

/** truncateToTopWords (Go's mpTop) returns x truncated to its first k words, if it has more. */
private fun truncateToTopWords(x: MultiWordFloat, k: Int): MultiWordFloat {
    val d = x.wordCount - k
    if (d > 0) {
        return MultiWordFloat(x.words, x.offset + d, k, x.binaryExponent + 64 * d, x.negative)
    }
    return x
}

/** multiplyFloatByInteger is Go's mpMulInt. */
private fun multiplyFloatByInteger(a: WordArena, n: Int, x: MultiWordFloat, k: Long): MultiWordFloat {
    if (k < 0) {
        return negateFloat(multiplyFloatByWord(a, n, x, -k))
    }
    return multiplyFloatByWord(a, n, x, k)
}

/** twiceAtanh (Go's mpAtanh2) returns 2 atanh(z) = ln((1+z)/(1-z)), for |z| <= 1/2. */
private fun twiceAtanh(a: WordArena, n: Int, z: MultiWordFloat): MultiWordFloat {
    if (z.wordCount == 0) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val m0 = arenaCurrentMark(a)
    val w = multiplyFloats(a, n, z, z)
    val sumSlot = arenaTakeWords(a, n)
    val sumWords = a.taken
    val pSlot = arenaTakeWords(a, n)
    val pWords = a.taken
    var sum = oneIntoWords(sumWords, sumSlot, n)
    var p = copyIntoSlot(pWords, pSlot, sum)
    var k = 3L
    while (!a.overflowed) {
        val m = arenaCurrentMark(a)
        val nk = seriesTermWords(n, binaryExponentAbove(p) + binaryExponentAbove(w))
        p = copyIntoSlot(pWords, pSlot, multiplyFloats(a, nk, truncateToTopWords(p, nk), truncateToTopWords(w, nk)))
        if (p.wordCount == 0 || binaryExponentAbove(p) < -(64 * n + 2)) {
            break
        }
        sum = copyIntoSlot(sumWords, sumSlot, addFloats(a, n, sum, divideFloatByWord(a, nk, p, k)))
        arenaReleaseToMark(a, m)
        k += 2
    }
    return arenaReleaseKeeping(a, m0, scaleByPowerOfTwo(multiplyFloats(a, n, z, sum), 1))
}

/** ln2BySeries is Go's mpLn2Series. */
private fun ln2BySeries(a: WordArena, n: Int): MultiWordFloat {
    val m = arenaCurrentMark(a)
    return arenaReleaseKeeping(a, m, twiceAtanh(a, n, divideFloatByWord(a, n, floatFromWord(a, n, 1L), 3L)))
}

/** ln2Float is Go's mpLn2. */
private fun ln2Float(a: WordArena, n: Int): MultiWordFloat {
    if (n <= LOG_CONSTANT_WORDS) {
        return MultiWordFloat(
            MULTI_PRECISION_LN2_WORDS, LOG_CONSTANT_WORDS - n, n,
            LN2_BINARY_EXPONENT + 64 * (LOG_CONSTANT_WORDS - n), false,
        )
    }
    return ln2BySeries(a, n)
}

/** ln10Float is Go's mpLn10. */
private fun ln10Float(a: WordArena, n: Int): MultiWordFloat {
    if (n <= LOG_CONSTANT_WORDS) {
        return MultiWordFloat(
            MULTI_PRECISION_LN10_WORDS, LOG_CONSTANT_WORDS - n, n,
            LN10_BINARY_EXPONENT + 64 * (LOG_CONSTANT_WORDS - n), false,
        )
    }
    val m = arenaCurrentMark(a)
    val threeLn2 = multiplyFloatByWord(a, n, ln2BySeries(a, n), 3L)
    val atanhNinth = twiceAtanh(a, n, divideFloatByWord(a, n, floatFromWord(a, n, 1L), 9L))
    return arenaReleaseKeeping(a, m, addFloats(a, n, threeLn2, atanhNinth))
}

/** multiplyWordsTo128 is Go's mulWordU. */
private fun multiplyWordsTo128(a: Long, b: Long): UnsignedInt128 {
    return makeUnsigned128(umulHi_64_64x64(a, b), a * b)
}

/** naturalLog (Go's mpLn) returns ln(c * 10^e), for 0 < c < 10^38. The value must not be 1. */
private fun naturalLog(a: WordArena, n: Int, c: UnsignedInt128, e: Int): MultiWordFloat {
    var d = decimalDigitCount128(c) - 1
    var p = powerOfTen128(d)
    if (compareUnsigned128(c, addUnsigned128(p, addUnsigned128(p, p))) >= 0) {
        d++
    }
    p = powerOfTen128(d)
    var b = bitLengthUnsigned128(c) - bitLengthUnsigned128(p)
    val m0 = arenaCurrentMark(a)
    val tc = floatFromUnsigned128(a, 1, c.hi, c.lo).word(0)
    val tp = floatFromUnsigned128(a, 1, p.hi, p.lo).word(0)
    if (compareUnsigned128(multiplyWordsTo128(tc, 70L), multiplyWordsTo128(tp, 99L)) >= 0) {
        b++
    } else if (compareUnsigned128(multiplyWordsTo128(tc, 99L), multiplyWordsTo128(tp, 70L)) < 0) {
        b--
    }
    var num = floatFromUnsigned128(a, n, c.hi, c.lo)
    var den = floatFromUnsigned128(a, n, p.hi, p.lo)
    if (b < 0) {
        num = scaleByPowerOfTwo(num, -b)
    } else {
        den = scaleByPowerOfTwo(den, b)
    }
    val difference = subtractFloats(a, n, num, den)
    val z = divideFloats(a, n, difference, addFloats(a, n, num, den))
    var v = twiceAtanh(a, n, z)
    if (b != 0) {
        v = addFloats(a, n, v, multiplyFloatByInteger(a, n, ln2Float(a, n), b.toLong()))
    }
    if (e + d != 0) {
        v = addFloats(a, n, v, multiplyFloatByInteger(a, n, ln10Float(a, n), (e + d).toLong()))
    }
    return arenaReleaseKeeping(a, m0, v)
}

/** naturalLogOnePlus (Go's mpLn1p) returns ln(1+x) for a finite x above -1 and not zero. */
private fun naturalLogOnePlus(a: WordArena, n: Int, x: UnpackedDecimal): MultiWordFloat {
    val onePlus = onePlusOperand(x)
    if (onePlus != null) {
        return naturalLog(a, n, onePlus.c, onePlus.count)
    }
    val m = arenaCurrentMark(a)
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    val xf = floatFromDecimal(a, n, x.negative, c, e)
    val two = floatFromWord(a, n, 2L)
    if (e < 0) {
        return arenaReleaseKeeping(a, m, twiceAtanh(a, n, divideFloats(a, n, xf, addFloats(a, n, two, xf))))
    }
    val inv = divideFloats(a, n, floatFromWord(a, n, 1L), xf)
    val lnX = naturalLog(a, n, c, e)
    val rest = twiceAtanh(a, n, divideFloats(a, n, inv, addFloats(a, n, two, inv)))
    return arenaReleaseKeeping(a, m, addFloats(a, n, lnX, rest))
}

/** wordAtBit returns the 64 bits of x's words from bit p up. */
private fun wordAtBit(x: MultiWordFloat, p: Int): Long {
    val i = p shr 6
    val s = p and 63
    var w = 0L
    if (i < x.wordCount) {
        w = x.word(i) ushr s
    }
    if (s != 0 && i + 1 < x.wordCount) {
        w = w or (x.word(i + 1) shl (64 - s))
    }
    return w
}

/** The integer part of a MultiWordFloat (integerPartAndNearness's out-parameters). */
private value class IntegerPart(
    val fits: Boolean,
    val hi: Long,
    val lo: Long,
    val near: Boolean,
)

private val NO_INTEGER_PART = IntegerPart(false, 0L, 0L, false)

/**
 * integerPartAndNearness (Go's mpFloor) returns the integer part of |x| as a 128-bit
 * integer; near reports that the fraction is within 2^guard units of x's last bit of 0 or
 * of 1. fits is false if the integer part does not fit or x has too few fraction bits.
 */
private fun integerPartAndNearness(x: MultiWordFloat, guard: Int): IntegerPart {
    val fracBits = -x.binaryExponent
    if (x.wordCount == 0 || fracBits < guard + 2 || binaryExponentAbove(x) > 128) {
        return NO_INTEGER_PART
    }
    var zeros = true
    var ones = true
    var p = guard
    while (p < fracBits) {
        var w = wordAtBit(x, p)
        val k = fracBits - p
        if (k < 64) {
            w = w or (-1L shl k)
            if (w != -1L) {
                ones = false
            }
            w = w and (-1L shl k).inv()
            if (w != 0L) {
                zeros = false
            }
            break
        }
        if (w != 0L) {
            zeros = false
        }
        if (w != -1L) {
            ones = false
        }
        p += 64
    }
    return IntegerPart(true, wordAtBit(x, fracBits + 64), wordAtBit(x, fracBits), zeros || ones)
}

/** exponentialOfSmall is Go's mpExpSmall. */
private fun exponentialOfSmall(a: WordArena, n: Int, rIn: MultiWordFloat): MultiWordFloat {
    var r = rIn
    val j = 12
    val m0 = arenaCurrentMark(a)
    val sumSlot = arenaTakeWords(a, n)
    val sumWords = a.taken
    val termSlot = arenaTakeWords(a, n)
    val termWords = a.taken
    var sum = oneIntoWords(sumWords, sumSlot, n)
    if (r.wordCount != 0) {
        r = scaleByPowerOfTwo(r, -j)
        var m = arenaCurrentMark(a)
        sum = copyIntoSlot(sumWords, sumSlot, addFloats(a, n, sum, r))
        arenaReleaseToMark(a, m)
        var term = r
        var i = 2L
        while (!a.overflowed) {
            m = arenaCurrentMark(a)
            val ni = seriesTermWords(n, binaryExponentAbove(term) + binaryExponentAbove(r))
            val product = multiplyFloats(a, ni, truncateToTopWords(term, ni), truncateToTopWords(r, ni))
            term = copyIntoSlot(termWords, termSlot, divideFloatByWord(a, ni, product, i))
            if (term.wordCount == 0 || binaryExponentAbove(term) < -(64 * n + 2)) {
                break
            }
            sum = copyIntoSlot(sumWords, sumSlot, addFloats(a, n, sum, term))
            arenaReleaseToMark(a, m)
            i++
        }
    }
    for (i in 0 until j) {
        val m = arenaCurrentMark(a)
        sum = copyIntoSlot(sumWords, sumSlot, multiplyFloats(a, n, sum, sum))
        arenaReleaseToMark(a, m)
    }
    return arenaReleaseKeeping(a, m0, sum)
}

/** exponential (Go's mpExp) returns e^t, t not zero. It sets a.outcome. */
private fun exponential(a: WordArena, n: Int, t: MultiWordFloat): MultiWordFloat {
    a.outcome = EVALUATION_VALUE
    if (binaryExponentAbove(t) > 15) {
        a.outcome = if (t.negative) EVALUATION_UNDERFLOW else EVALUATION_OVERFLOW
        return MULTI_WORD_FLOAT_ZERO
    }
    if (binaryExponentAbove(t) < -(64 * n - 50)) {
        a.outcome = if (t.negative) EVALUATION_JUST_BELOW else EVALUATION_JUST_ABOVE
        return MULTI_WORD_FLOAT_ZERO
    }
    if (binaryExponentAbove(t) < -1) {
        return exponentialOfSmall(a, n, t)
    }
    val m = arenaCurrentMark(a)
    val ln2 = ln2Float(a, n + 1)
    val half = MultiWordFloat(HALF_WORDS, 0, 1, -64, t.negative)
    val ip = integerPartAndNearness(addFloats(a, 2, divideFloats(a, 2, t, ln2), half), 0)
    var k = ip.lo
    if (t.negative) {
        k = -k
    }
    val r = subtractFloats(a, n + 1, t, multiplyFloatByInteger(a, n + 1, ln2, k))
    return arenaReleaseKeeping(a, m, scaleByPowerOfTwo(exponentialOfSmall(a, n, normalizeInArena(a, n, r)), k.toInt()))
}

// MARK: - The digits

private const val GUARD_BITS = 44
private const val LOG10_TWO = 330985980541L // log10(2) * 2^40, truncated

/** The first digits of a value (leadingDecimalDigits's out-parameters): c * 10^q, and ok. */
private value class LeadingDigits(val c: UnsignedInt128, val q: Int, val ok: Boolean)

/**
 * leadingDecimalDigits (Go's mpDigits) returns the first k digits of v, which is positive:
 * c with 10^(k-1) <= c < 10^k and c <= v/10^q < c+1. ok is false if an error of up to
 * 2^GUARD_BITS units in the last place of v could change c.
 */
private fun leadingDecimalDigits(a: WordArena, n: Int, v: MultiWordFloat, k: Int): LeadingDigits {
    var q = (((binaryExponentAbove(v) - 1).toLong() * LOG10_TWO) shr 40).toInt() - (k - 1)
    var c = UNSIGNED_ZERO
    for (attempt in 0 until 4) {
        val m = arenaCurrentMark(a)
        val ip = integerPartAndNearness(scaleByPowerOfTen(a, n, v, q), GUARD_BITS)
        arenaReleaseToMark(a, m)
        c = makeUnsigned128(ip.hi, ip.lo)
        if (!ip.fits || compareUnsigned128(c, powerOfTen128(k)) >= 0) {
            q++
        } else if (compareUnsigned128(c, powerOfTen128(k - 1)) < 0) {
            q--
        } else {
            return LeadingDigits(c, q, !ip.near)
        }
    }
    return LeadingDigits(c, q, false)
}

// MARK: - Evaluation

private const val EVALUATE_POWER_BY_SQUARING = 0
private const val EVALUATE_COMPOUND_OF_HUGE = 1
private const val EVALUATE_POWER_BY_LOG = 2
private const val EVALUATE_COMPOUND_BY_LOG = 3
private const val EVALUATE_EXP = 4            // Go's evalExp: e^(+-c * 10^e)
private const val EVALUATE_LOG = 5            // Go's evalLog: |ln(c * 10^e)|
private const val EVALUATE_LOG10 = 6          // Go's evalLog10: |log10(c * 10^e)|
private const val EVALUATE_ROOTN = 7          // Go's evalRootn: the nth root of c * 10^e
private const val EVALUATE_POW = 8            // Go's evalPow: (c * 10^e)^(+-c2 * 10^e2)
private const val EVALUATE_EXP10 = 9          // not in Go: 10^(+-c * 10^e), as e^(x ln 10)
private const val EVALUATE_LOG_ONE_PLUS = 10  // not in Go: |ln(1 + x)|, |log2(1 + x)| or |log10(1 + x)|
private const val EVALUATE_EXP_MINUS_ONE = 11 // not in Go: |e^x - 1|, |2^x - 1| or |10^x - 1|
private const val EVALUATE_EXP2 = 12          // Go's evalExp with base 2: 2^(+-c * 10^e), as e^(x ln 2)
private const val EVALUATE_LOG2 = 13          // Go's evalLog2: |log2(c * 10^e)|

private val NO_NEAR = UnpackedDecimal(UNPACKED_FINITE, false, UNSIGNED_ZERO, 0)

/**
 * A value for evaluateWithRisingPrecision to compute (Go's eval). The fields the C's
 * initializers leave out are zero.
 */
private class Evaluation(val kind: Int) {
    // the base of a power, the operand of exp, log or rootn: baseCoefficient *
    // 10^baseExponent, without trailing zeros
    var baseCoefficient: UnsignedInt128 = UNSIGNED_ZERO
    var baseExponent: Int = 0
    var power: Long = 0L // the count of a power or a root
    var compoundOperand: UnpackedDecimal = NO_NEAR // the operand of a compound or of ln(1 + x)
    var farBit: Int = 0 // EVALUATE_COMPOUND_OF_HUGE (Go's evalCompoundFar): 2|n|/x is below 2^farBit
    var farExact: Boolean = false // EVALUATE_COMPOUND_OF_HUGE: x^n is a short decimal
    var negative: Boolean = false // the sign of exp's argument or of pow's y
    // pow's |y| = exponentCoefficient * 10^exponentExponent
    var exponentCoefficient: UnsignedInt128 = UNSIGNED_ZERO
    var exponentExponent: Int = 0
    var logBase: Int = 0 // EVALUATE_LOG_ONE_PLUS and EVALUATE_EXP_MINUS_ONE: 0 (e), 2 or 10
    var operandBitsAbove: Int = 0 // EVALUATE_LOG_ONE_PLUS, EVALUATE_EXP_MINUS_ONE: |x| < 2^operandBitsAbove
    var tenPower: Long = 0L // EVALUATE_LOG_ONE_PLUS, base 10: k > 0 when x = 10^k, else 0
}

/** unsignedToDouble is the C's (double) of a uint64_t: the nearest double, ties to even. */
internal fun unsignedToDouble(w: Long): Double {
    if (w >= 0) {
        return w.toDouble()
    }
    // Halve, keeping the lost bit as a sticky bit below the rounding position.
    return ((w ushr 1) or (w and 1L)).toDouble() * 2.0
}

/**
 * scaleDoubleByPowerOfTwo is the C's ldexp(v, k): v * 2^k, exact when the result is a
 * normal double. A k beyond one double's exponent range is applied in steps.
 */
internal fun scaleDoubleByPowerOfTwo(v: Double, kIn: Int): Double {
    var k = kIn
    var r = v
    while (k > 1023) {
        r *= TWO_TO_1023
        k -= 1023
    }
    while (k < -1022) {
        r *= TWO_TO_MINUS_1022
        k += 1022
    }
    return r * Double.fromBits((k + 1023).toLong() shl 52)
}

private val TWO_TO_1023: Double = Double.fromBits(2046L shl 52)
private val TWO_TO_MINUS_1022: Double = Double.fromBits(1L shl 52)

/** approximateFloat returns x as a double, from its top word: within a part in 2^52. */
private fun approximateFloat(x: MultiWordFloat): Double {
    if (x.wordCount == 0) {
        return 0.0
    }
    val v = scaleDoubleByPowerOfTwo(unsignedToDouble(x.word(x.wordCount - 1)), x.binaryExponent + 64 * (x.wordCount - 1))
    return if (x.negative) -v else v
}

/**
 * expMinusOneValue returns |b^x - 1| (b is e, 2 or 10, by logBase) for the decimal x =
 * (-1)^neg * c * 10^e, to within a relative 2^-(64n-30), or reports the outcomes that are
 * not a value (in a.outcome). The subtraction loses as many bits as |b^x - 1| is below
 * b^x, and |x| is at least 2^-(64n-50) here, so the exponential runs at up to n + 1 more
 * words.
 */
private fun expMinusOneValue(a: WordArena, n: Int, v: Evaluation): MultiWordFloat {
    var t = floatFromDecimal(a, n, v.negative, v.baseCoefficient, v.baseExponent)
    if (v.logBase == 10) {
        t = multiplyFloats(a, n, t, ln10Float(a, n))
    } else if (v.logBase == 2) {
        t = multiplyFloats(a, n, t, ln2Float(a, n))
    }
    val top = binaryExponentAbove(t)
    if (top > 15) {
        if (t.negative) { // b^x < 2^-40000: 1 less a little
            a.outcome = EVALUATION_JUST_BELOW
            return MULTI_WORD_FLOAT_ZERO
        }
        a.outcome = EVALUATION_OVERFLOW
        return MULTI_WORD_FLOAT_ZERO
    }
    if (t.negative && -approximateFloat(t) > 0.6932 * (64 * n - 50) + 1) {
        // b^x = e^t is below 2^-(64n-50): |b^x - 1| is 1 less a little.
        a.outcome = EVALUATION_JUST_BELOW
        return MULTI_WORD_FLOAT_ZERO
    }
    if (top < -(64 * n - 31)) {
        // e^t - 1 = t (1 + t/2 + ...): t is within a relative 2^-(64n-31) of it (only 2^x - 1 and
        // 10^x - 1 come here; a tiny e^x - 1 is reported as x and a bit).
        return t.withNegative(false)
    }
    val m = n + (if (top < 0) (-top + 2 + 63) / 64 else 0)
    if (m != n) {
        t = floatFromDecimal(a, m, v.negative, v.baseCoefficient, v.baseExponent)
        if (v.logBase == 10) {
            t = multiplyFloats(a, m, t, ln10Float(a, m))
        } else if (v.logBase == 2) {
            t = multiplyFloats(a, m, t, ln2Float(a, m))
        }
    }
    val bx = exponential(a, m, t)
    if (a.outcome == EVALUATION_UNDERFLOW) {
        a.outcome = EVALUATION_JUST_BELOW
    }
    if (a.outcome != EVALUATION_VALUE) {
        return MULTI_WORD_FLOAT_ZERO
    }
    val r = subtractFloats(a, m, bx, floatFromWord(a, m, 1L))
    return normalizeInArena(a, n, r.withNegative(false))
}

/** runEvaluation is Go's evalRun. It sets a.outcome when the outcome is not a value. */
private fun runEvaluation(v: Evaluation, a: WordArena, n: Int): MultiWordFloat {
    val t: MultiWordFloat
    when (v.kind) {
        EVALUATE_POWER_BY_SQUARING ->
            return integerPower(a, n, floatFromDecimal(a, n, false, v.baseCoefficient, v.baseExponent), v.power)
        EVALUATE_COMPOUND_OF_HUGE -> {
            if (v.farBit >= -(64 * n - 50)) {
                t = multiplyFloatByInteger(a, n, naturalLogOnePlus(a, n, v.compoundOperand), v.power)
            } else if (!v.farExact) {
                t = multiplyFloatByInteger(a, n, naturalLog(a, n, v.baseCoefficient, v.baseExponent), v.power)
            } else {
                a.outcome = if (v.power < 0) EVALUATION_JUST_BELOW else EVALUATION_JUST_ABOVE
                return MULTI_WORD_FLOAT_ZERO
            }
        }
        EVALUATE_POWER_BY_LOG ->
            t = multiplyFloatByInteger(a, n, naturalLog(a, n, v.baseCoefficient, v.baseExponent), v.power)
        EVALUATE_COMPOUND_BY_LOG ->
            t = multiplyFloatByInteger(a, n, naturalLogOnePlus(a, n, v.compoundOperand), v.power)
        EVALUATE_EXP ->
            t = floatFromDecimal(a, n, v.negative, v.baseCoefficient, v.baseExponent)
        EVALUATE_EXP10 ->
            t = multiplyFloats(
                a, n, floatFromDecimal(a, n, v.negative, v.baseCoefficient, v.baseExponent), ln10Float(a, n),
            )
        EVALUATE_EXP2 ->
            t = multiplyFloats(
                a, n, floatFromDecimal(a, n, v.negative, v.baseCoefficient, v.baseExponent), ln2Float(a, n),
            )
        EVALUATE_LOG, EVALUATE_LOG2, EVALUATE_LOG10 -> {
            var r = naturalLog(a, n, v.baseCoefficient, v.baseExponent)
            if (v.kind == EVALUATE_LOG10) {
                r = divideFloats(a, n, r, ln10Float(a, n))
            } else if (v.kind == EVALUATE_LOG2) {
                r = divideFloats(a, n, r, ln2Float(a, n))
            }
            return r.withNegative(false)
        }
        EVALUATE_ROOTN -> {
            val u = if (v.power < 0) -v.power else v.power
            val root = divideFloatByWord(a, n, naturalLog(a, n, v.baseCoefficient, v.baseExponent), u)
            t = root.withNegative(root.negative != (v.power < 0))
        }
        EVALUATE_POW ->
            t = multiplyFloats(
                a, n,
                floatFromDecimal(a, n, v.negative, v.exponentCoefficient, v.exponentExponent),
                naturalLog(a, n, v.baseCoefficient, v.baseExponent),
            )
        EVALUATE_LOG_ONE_PLUS -> {
            if (v.logBase == 0 && v.operandBitsAbove < -(64 * n - 50)) {
                // ln(1 + x) = x - x^2/2 + ...: |x| and a little less for x > 0, a little more for x < 0.
                a.outcome = if (v.compoundOperand.negative) EVALUATION_JUST_ABOVE else EVALUATION_JUST_BELOW
                return MULTI_WORD_FLOAT_ZERO
            }
            if (v.tenPower * 3321 / 1000 > 64 * n - 50) {
                // log10(1 + 10^k) = k + log10(1 + 10^-k): k and a little more, the little being below
                // what n words show.
                a.outcome = EVALUATION_JUST_ABOVE
                return MULTI_WORD_FLOAT_ZERO
            }
            var r = naturalLogOnePlus(a, n, v.compoundOperand)
            if (v.logBase == 2) {
                r = divideFloats(a, n, r, ln2Float(a, n))
            } else if (v.logBase == 10) {
                r = divideFloats(a, n, r, ln10Float(a, n))
            }
            return r.withNegative(false)
        }
        else -> { // EVALUATE_EXP_MINUS_ONE
            if (v.logBase == 0 && v.operandBitsAbove < -(64 * n - 50)) {
                // e^x - 1 = x + x^2/2 + ...: |x| and a little more for x > 0, a little less for x < 0.
                a.outcome = if (v.negative) EVALUATION_JUST_BELOW else EVALUATION_JUST_ABOVE
                return MULTI_WORD_FLOAT_ZERO
            }
            return expMinusOneValue(a, n, v)
        }
    }
    return exponential(a, n, t)
}

private const val FAR_BINARY_EXPONENT = 1 shl 17

// The store of an evaluation. Go's first evaluation, at 3 words, uses up to 53 words of
// it and a second, at 6, up to 101; each doubling about doubles that. An evaluation
// runs at n words only if STORE_WORDS_PER_PRECISION_WORD * n + STORE_SLACK_WORDS fit,
// which allows 3, 6, ..., 96 words: beyond Go's first two attempts (one value in 2^24
// needs a second) by four doublings.
private const val EVALUATION_STORE_WORDS = 4096
private const val STORE_WORDS_PER_PRECISION_WORD = 24
private const val STORE_SLACK_WORDS = 128

/**
 * The store an evaluation starts in: 128 words (1 KB), not the C's 4096 (32 KB), which
 * every target would zero on every call. The passes at 3 and 6 words, which nearly every
 * evaluation ends with, need at most 78 words in the test inputs. A pass that does not
 * fit in it (rare) is run again in the full store, allocated then.
 */
private const val SMALL_STORE_WORDS = 128

/**
 * evaluateWithRisingPrecision (Go's ziv) returns the result for the positive, inexact
 * value that v computes, with the sign neg (with scale 0): the first 37 digits of the
 * value and sticky, once an evaluation is close enough to be sure of them.
 */
private fun evaluateWithRisingPrecision(neg: Boolean, nearIn: UnpackedDecimal, v: Evaluation): UnroundedResult {
    val k = DECIMAL128_DIGITS + 3
    var near = nearIn
    if (isZeroUnsigned128(near.coefficient)) {
        near = UnpackedDecimal(near.kind, near.negative, UNSIGNED_ONE, near.exponent)
    }
    var a = WordArena(LongArray(SMALL_STORE_WORDS), SMALL_STORE_WORDS)
    var lastCoefficient = UNSIGNED_ONE
    var lastExponent = 0
    var n = 3
    while (true) {
        if (STORE_WORDS_PER_PRECISION_WORD * n + STORE_SLACK_WORDS > EVALUATION_STORE_WORDS) {
            // Go doubles on to 4096 words. A value that 96 words (6144 bits) cannot
            // separate from a number of 37 digits is one in about 2^6000; the last
            // digits found are used.
            return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, neg, lastCoefficient, lastExponent), true)
        }
        arenaReleaseToMark(a, 0)
        a.overflowed = false
        a.outcome = EVALUATION_VALUE
        val x = runEvaluation(v, a, n)
        if (a.overflowed) {
            if (a.capacity < EVALUATION_STORE_WORDS) {
                a = fullStoreArena(a) // the same precision, in the full store
            } else {
                n *= 2 // the value is not used: try a precision that fits
            }
            continue
        }
        var ev = a.outcome
        if (ev == EVALUATION_VALUE) {
            val t = binaryExponentAbove(x)
            if (t > FAR_BINARY_EXPONENT) {
                ev = EVALUATION_OVERFLOW
            } else if (t < -FAR_BINARY_EXPONENT) {
                ev = EVALUATION_UNDERFLOW
            }
        }
        var c: UnsignedInt128
        var q: Int
        when (ev) {
            EVALUATION_JUST_ABOVE, EVALUATION_JUST_BELOW -> {
                c = near.coefficient
                q = near.exponent
                val j = k - decimalDigitCount128(c)
                if (j > 0) {
                    c = multiplyUnsigned128(c, powerOfTen128(j))
                    q -= j
                }
                if (ev == EVALUATION_JUST_BELOW) {
                    c = subtractUnsigned128(c, UNSIGNED_ONE)
                }
            }
            EVALUATION_OVERFLOW -> {
                c = UNSIGNED_ONE
                q = FAR_EXPONENT
            }
            EVALUATION_UNDERFLOW -> {
                c = UNSIGNED_ONE
                q = -FAR_EXPONENT
            }
            else -> {
                val digits = leadingDecimalDigits(a, n, x, k)
                if (a.overflowed) {
                    if (a.capacity < EVALUATION_STORE_WORDS) {
                        a = fullStoreArena(a)
                    } else {
                        n *= 2
                    }
                    continue
                }
                lastCoefficient = digits.c
                lastExponent = clampExponent(digits.q.toLong())
                if (!digits.ok) {
                    n *= 2
                    continue
                }
                c = digits.c
                q = digits.q
            }
        }
        return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, neg, c, clampExponent(q.toLong())), true)
    }
}

/** fullStoreArena returns an arena over the full store, the small arena a's spill if it allocated one. */
private fun fullStoreArena(a: WordArena): WordArena {
    val store = a.fullStore ?: LongArray(EVALUATION_STORE_WORDS)
    return WordArena(store, EVALUATION_STORE_WORDS)
}

// MARK: - pown and compound

/**
 * multiPrecisionPown128 is Go's mp_pown128: pown(x, n) = x^n for decimal128, x the
 * unpacked operand, not a NaN unless n is 0.
 */
internal fun multiPrecisionPown128(x: UnpackedDecimal, n: Long): UnroundedResult {
    val neg = x.negative && (n and 1L) != 0L
    if (n == 0L) {
        return oneResult()
    }
    if (isZeroOperand(x)) {
        if (n < 0) {
            return infinityResult(neg)
        }
        return zeroResult(neg, multiplyExponent(x.exponent, n))
    }
    if (x.kind == UNPACKED_INFINITY) {
        if (n < 0) {
            return zeroResult(neg, 0L)
        }
        return infinityResult(neg)
    }
    val s = stripOperandTrailingZeros(x)
    val p = exactPower(s.c, s.count, n)
    if (p != null) {
        return exactResult(neg, p.bigN, p.exp, multiplyExponent(x.exponent, n))
    }
    val op = if (n <= MAX_POWER_BY_SQUARING && n >= -MAX_POWER_BY_SQUARING) EVALUATE_POWER_BY_SQUARING else EVALUATE_POWER_BY_LOG
    val v = Evaluation(op)
    v.baseCoefficient = s.c
    v.baseExponent = s.count
    v.power = n
    return evaluateWithRisingPrecision(neg, NO_NEAR, v)
}

/**
 * multiPrecisionCompound128 is Go's mp_compound128: compound(x, n) = (1+x)^n for
 * decimal128, x the unpacked operand, not a NaN unless n is 0.
 */
internal fun multiPrecisionCompound128(x: UnpackedDecimal, n: Long): UnroundedResult {
    if (x.kind == UNPACKED_NAN) {
        return oneResult() // n is 0
    }
    if (x.kind == UNPACKED_INFINITY) {
        if (x.negative) {
            return nanResult()
        }
        if (n == 0L) {
            return oneResult()
        }
        if (n < 0) {
            return zeroResult(false, 0L)
        }
        return infinityResult(false)
    }
    if (isZeroOperand(x) || n == 0L) {
        if (x.negative && !isZeroOperand(x)) {
            val s = stripOperandTrailingZeros(x)
            if (!isBelowOne(s.c, s.count) && !isExactlyOne(s.c, s.count)) {
                return nanResult() // x < -1, even for n = 0
            }
        }
        return oneResult()
    }
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    if (x.negative && !isBelowOne(c, e)) {
        if (!isExactlyOne(c, e)) {
            return nanResult() // x < -1
        }
        if (n < 0) {
            return infinityResult(false) // 0^n, a division by zero
        }
        // An exact zero: the preferred exponent floor(n * min(0, Q(x))) (IEEE
        // 754-2019 9.2.2). Go returns +0E+0 here; fixed there too.
        return zeroResult(false, multiplyExponent(minOf(x.exponent, 0), n))
    }
    val b = onePlusOperand(x)
    val shortB = b != null
    if (b != null) {
        val p = exactPower(b.c, b.count, n)
        if (p != null) {
            return exactResult(false, p.bigN, p.exp, multiplyExponent(minOf(x.exponent, 0), n))
        }
    }
    if (b != null && n <= MAX_POWER_BY_SQUARING && n >= -MAX_POWER_BY_SQUARING) {
        val v = Evaluation(EVALUATE_POWER_BY_SQUARING)
        v.baseCoefficient = b.c
        v.baseExponent = b.count
        v.power = n
        return evaluateWithRisingPrecision(false, NO_NEAR, v)
    }
    if (shortB || e < 0) {
        val v = Evaluation(EVALUATE_COMPOUND_BY_LOG)
        v.power = n
        v.compoundOperand = x
        return evaluateWithRisingPrecision(false, NO_NEAR, v)
    }
    // x is 10^37 or more: the result is x^n, a little more or less of it. (When x^n is
    // not a short decimal, near is not used: the C's N and exp are then whatever
    // exactPower left in them.)
    val p = exactPower(c, e, n)
    val exact = p != null
    val bigN = if (p != null) p.bigN else UNSIGNED_ZERO
    val exp = if (p != null) p.exp else multiplyExponent(e, n)
    val an = if (n < 0) -n else n
    val bit = bitLength64(an) + 1 - 3 * (decimalDigitCount128(c) - 1 + e)
    val near = UnpackedDecimal(UNPACKED_FINITE, false, bigN, clampExponent(exp))
    val v = Evaluation(EVALUATE_COMPOUND_OF_HUGE)
    v.baseCoefficient = c
    v.baseExponent = e
    v.power = n
    v.compoundOperand = x
    v.farBit = bit
    v.farExact = exact
    return evaluateWithRisingPrecision(false, near, v)
}

// MARK: - exp, exp10, log, log10, rootn and pow

/**
 * rootUnsigned128 (Go's rootU) returns the integer u with u^n == a, if there is one, and
 * null otherwise, for n >= 1.
 */
private fun rootUnsigned128(a: UnsignedInt128, n: Int): UnsignedInt128? {
    if (n == 1 || isOneUnsigned128(a)) {
        return a
    }
    if (n >= 128) {
        return null // 2^128 is too large already
    }
    // The root has at most ceil(128/n) bits; find it a bit at a time.
    var u = UNSIGNED_ZERO
    for (b in (127 / n + 1) - 1 downTo 0) {
        val t = if (b >= 64) makeUnsigned128(u.hi or (1L shl (b - 64)), u.lo) else makeUnsigned128(u.hi, u.lo or (1L shl b))
        val p = powerUnsigned128(t, n)
        if (p != null && compareUnsigned128(p, a) <= 0) {
            u = t
        }
    }
    val p = powerUnsigned128(u, n)
    return if (p != null && compareUnsigned128(p, a) == 0) u else null
}

/** A quotient and whether the division was exact (divideUnsigned128ByPowerOfTen's results). */
private value class QuotientAndExactness(val quotient: UnsignedInt128, val exact: Boolean)

/**
 * divideUnsigned128ByPowerOfTen (Go's divPow10U) returns a / 10^k truncated, for k in [0,
 * 38], and whether the division is exact.
 */
private fun divideUnsigned128ByPowerOfTen(aIn: UnsignedInt128, kIn: Int): QuotientAndExactness {
    var a = aIn
    var k = kIn
    var exact = true
    while (k > 0) {
        val j = minOf(k, 19)
        val d = pow10_64(j)
        val qHi = udiv128Pow10(0L, a.hi, j)
        val q = makeUnsigned128(qHi, udiv128Pow10(a.hi - qHi * d, a.lo, j))
        exact = exact && remainderOfDivision(a.lo, q.lo, d) == 0L
        a = q
        k -= j
    }
    return QuotientAndExactness(a, exact)
}

/** floorDivide (Go's floorDiv) returns the floor of a/b. */
private fun floorDivide(a: Long, b: Long): Long {
    var q = a / b
    if (a % b != 0L && (a < 0) != (b < 0)) {
        q--
    }
    return q
}

/**
 * operandBitsAbove returns a b with |c * 10^e| < 2^b for c not zero: for |x| below 1 it is
 * at most a few bits above log2|x|.
 */
private fun operandBitsAbove(c: UnsignedInt128, e: Int): Int {
    val s = decimalDigitCount128(c).toLong() + e // |x| < 10^s
    if (s > 0) {
        return minOf(s * 4, FAR_EXPONENT.toLong()).toInt()
    }
    return maxOf(s * 332 / 100, -4L * FAR_EXPONENT).toInt() + 1 // 332/100 < log2(10)
}

/** multiPrecisionExp128 is Go's expDec, for a finite x other than zero. */
internal fun multiPrecisionExp128(x: UnpackedDecimal): UnroundedResult {
    val s = stripOperandTrailingZeros(x)
    val v = Evaluation(EVALUATE_EXP)
    v.baseCoefficient = s.c
    v.baseExponent = s.count
    v.negative = x.negative
    return evaluateWithRisingPrecision(false, NO_NEAR, v)
}

/**
 * multiPrecisionExp10_128 returns 10^x, for a finite x other than zero with |x| < 10^6. Not
 * in Go: an integer x gives 1 * 10^x exactly; any other x an irrational value.
 */
internal fun multiPrecisionExp10_128(x: UnpackedDecimal): UnroundedResult {
    val s = stripOperandTrailingZeros(x)
    val e = s.count
    if (e >= 0) {
        val k = s.c.lo * powerOfTen128(e).lo // below 10^6
        return exactResult(false, UNSIGNED_ONE, if (x.negative) -k else k, if (x.negative) -k else k)
    }
    val v = Evaluation(EVALUATE_EXP10)
    v.baseCoefficient = s.c
    v.baseExponent = e
    v.negative = x.negative
    return evaluateWithRisingPrecision(false, NO_NEAR, v)
}

/**
 * multiPrecisionLog128 is Go's logDec: ln(x), or log10(x) when base10, for a finite x above
 * zero.
 */
internal fun multiPrecisionLog128(x: UnpackedDecimal, base10: Boolean): UnroundedResult {
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    if (isOneUnsigned128(c) && (base10 || e == 0)) {
        // The logarithm of 1 is 0, and log10 of 10^e is e. No other logarithm is rational.
        val a = if (e < 0) -e.toLong() else e.toLong()
        return exactResult(e < 0, makeUnsigned128(0L, a), 0L, 0L)
    }
    val v = Evaluation(if (base10) EVALUATE_LOG10 else EVALUATE_LOG)
    v.baseCoefficient = c
    v.baseExponent = e
    return evaluateWithRisingPrecision(isBelowOne(c, e), NO_NEAR, v)
}

/**
 * multiPrecisionExp2_128 returns 2^x, for a finite x that is not a whole number, with |x| <
 * 10^6 (Go's expBaseDec with base 2, whose whole numbers are pown). 2^(p/q) for q > 1 is
 * irrational.
 */
internal fun multiPrecisionExp2_128(x: UnpackedDecimal): UnroundedResult {
    val s = stripOperandTrailingZeros(x)
    val v = Evaluation(EVALUATE_EXP2)
    v.baseCoefficient = s.c
    v.baseExponent = s.count
    v.negative = x.negative
    return evaluateWithRisingPrecision(false, NO_NEAR, v)
}

/** The C's powerOfTwoExponent's no: c * 10^e is not a power of two. */
private const val NOT_A_POWER_OF_TWO: Int = Int.MIN_VALUE

/**
 * powerOfTwoExponent returns k when c * 10^e, c without trailing zeros, is 2^k, and
 * NOT_A_POWER_OF_TWO when it is not.
 */
private fun powerOfTwoExponent(c: UnsignedInt128, e: Int): Int {
    if (e == 0 && (c.hi and (c.hi - (if (c.lo == 0L) 1L else 0L))) == 0L &&
        (if (c.hi == 0L) (c.lo and (c.lo - 1)) == 0L else c.lo == 0L)
    ) {
        return bitLengthUnsigned128(c) - 1
    }
    if (e < 0 && -e <= 55) { // 2^e = 5^-e * 10^e
        val p = powerUnsigned128(makeUnsigned128(0L, 5L), -e)
        if (p != null && compareUnsigned128(p, c) == 0) {
            return e
        }
    }
    return NOT_A_POWER_OF_TWO
}

/**
 * multiPrecisionLog2_128 is Go's log2Dec, for a finite x above zero. Only a power of two,
 * 2^k, has a rational log2, k.
 */
internal fun multiPrecisionLog2_128(x: UnpackedDecimal): UnroundedResult {
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    val k = powerOfTwoExponent(c, e)
    if (k != NOT_A_POWER_OF_TWO) {
        return exactResult(k < 0, makeUnsigned128(0L, if (k < 0) -k.toLong() else k.toLong()), 0L, 0L)
    }
    val v = Evaluation(EVALUATE_LOG2)
    v.baseCoefficient = c
    v.baseExponent = e
    return evaluateWithRisingPrecision(isBelowOne(c, e), NO_NEAR, v)
}

/**
 * multiPrecisionLogOnePlus128 returns ln(1 + x), log2(1 + x) or log10(1 + x) (base 0, 2 or
 * 10), for a finite x above -1 and not zero. Not in Go. Only 1 + x = 2^k or 10^k gives a
 * rational result, k; and 1 + x is then a short decimal.
 */
internal fun multiPrecisionLogOnePlus128(x: UnpackedDecimal, base: Int): UnroundedResult {
    if (base != 0) {
        val onePlus = onePlusOperand(x)
        if (onePlus != null) {
            val b = onePlus.c
            val eb = onePlus.count
            var k = 0L
            var exact = false
            if (base == 10) {
                exact = isOneUnsigned128(b) // 10^eb, eb not 0 as x is not 0
                k = eb.toLong()
            } else if (eb == 0 && !isOneUnsigned128(b) && (b.hi and (b.hi - (if (b.lo == 0L) 1L else 0L))) == 0L &&
                (if (b.hi == 0L) (b.lo and (b.lo - 1)) == 0L else b.lo == 0L)
            ) {
                exact = true // 2^k, k > 0
                k = (bitLengthUnsigned128(b) - 1).toLong()
            } else if (eb < 0 && -eb <= 55) {
                val p = powerUnsigned128(makeUnsigned128(0L, 5L), -eb)
                exact = p != null && compareUnsigned128(p, b) == 0 // 5^-eb * 10^eb = 2^eb
                k = eb.toLong()
            }
            if (exact) {
                return exactResult(k < 0, makeUnsigned128(0L, if (k < 0) -k else k), 0L, 0L)
            }
        }
    }
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    // The number a result just above or below is: x for a tiny x (base e), k for x = 10^k (base 10).
    var near = UnpackedDecimal(UNPACKED_FINITE, false, c, e)
    var tenPower = 0L
    if (base == 10 && !x.negative && isOneUnsigned128(c) && e > 0) {
        tenPower = e.toLong()
        near = UnpackedDecimal(UNPACKED_FINITE, false, makeUnsigned128(0L, e.toLong()), 0)
    }
    val v = Evaluation(EVALUATE_LOG_ONE_PLUS)
    v.compoundOperand = x
    v.logBase = base
    v.operandBitsAbove = operandBitsAbove(c, e)
    v.tenPower = tenPower
    return evaluateWithRisingPrecision(x.negative, near, v)
}

/**
 * multiPrecisionExpMinusOne128 returns e^x - 1, 2^x - 1 or 10^x - 1 (base 0, 2 or 10), for a
 * finite x other than zero with |x| < 10^6 (Go's expm1Dec). Only 2^k - 1 and 10^k - 1 for
 * an integer k are rational.
 */
internal fun multiPrecisionExpMinusOne128(x: UnpackedDecimal, base: Int): UnroundedResult {
    val base10 = base == 10
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    if (base == 2 && e >= 0) {
        // 2^k - 1, k = +-c * 10^e below 10^6 in size: exact when short enough. For k > 0 it is
        // 2^k - 1, odd; for k < 0 it is -(1 - 2^k) = -(10^-k - 5^-k) * 10^k, ending in a 5.
        val k = c.lo * powerOfTen128(e).lo
        if (!x.negative && k <= 127) {
            val p = if (k >= 64) makeUnsigned128(1L shl (k - 64).toInt(), 0L)
            else makeUnsigned128(0L, 1L shl k.toInt())
            return exactResult(false, subtractUnsigned128(p, makeUnsigned128(0L, 1L)), 0L, 0L)
        }
        if (x.negative && k <= 38) {
            val five = powerUnsigned128(makeUnsigned128(0L, 5L), k.toInt())!!
            return exactResult(true, subtractUnsigned128(powerOfTen128(k.toInt()), five), -k, 0L)
        }
    }
    if (base10 && e >= 0) {
        val k = c.lo * powerOfTen128(e).lo // 0 < |k| < 10^6
        var nines = subtractUnsigned128(powerOfTen128(minOf(k, 37L).toInt()), UNSIGNED_ONE)
        if (x.negative) {
            // 10^-|k| - 1 = -(0.99...9, |k| nines)
            if (k <= 37) {
                return exactResult(true, nines, -k, -k)
            }
            nines = subtractUnsigned128(powerOfTen128(37), UNSIGNED_ONE)
            return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, true, nines, -37), true)
        }
        if (k <= 37) {
            return exactResult(false, nines, 0L, 0L) // 99...9, k nines
        }
        return UnroundedResult(UnpackedDecimal(UNPACKED_FINITE, false, nines, clampExponent(k - 37)), true)
    }
    // The number a result just above or below is: x for a tiny x (base e), else 1 (b^x - 1 for a
    // large negative x is -1 and a little).
    var near = NO_NEAR
    if (base == 0 && isBelowOne(c, e)) {
        near = UnpackedDecimal(UNPACKED_FINITE, false, c, e)
    }
    val v = Evaluation(EVALUATE_EXP_MINUS_ONE)
    v.baseCoefficient = c
    v.baseExponent = e
    v.negative = x.negative
    v.logBase = base
    v.operandBitsAbove = operandBitsAbove(c, e)
    return evaluateWithRisingPrecision(x.negative, near, v)
}

/**
 * multiPrecisionRootn128 is Go's rootnDec, for a finite x other than zero, n not zero, and x
 * above zero unless n is odd.
 */
internal fun multiPrecisionRootn128(x: UnpackedDecimal, n: Long): UnroundedResult {
    val neg = x.negative && (n and 1L) != 0L
    val s = stripOperandTrailingZeros(x)
    val c = s.c
    val e = s.count
    val a = if (n < 0) -n else n // unsigned, as the C's
    if (e == 0 || (!unsignedLT(FAR_EXPONENT.toLong(), a) && e.toLong() % a == 0L)) {
        // The root is rational only if c is an nth power and the exponent a multiple of n: c
        // has no trailing zeros, so neither has an nth power it might be.
        val u = rootUnsigned128(c, if (unsignedLT(128L, a)) 128 else a.toInt())
        if (u != null) {
            val sgn = if (n < 0) -1L else 1L
            val q = if (e != 0) e / a.toInt() else 0
            val p = exactPower(u, q, sgn)
            if (p != null) {
                return exactResult(neg, p.bigN, p.exp, floorDivide(x.exponent.toLong(), n))
            }
        }
    }
    val v = Evaluation(EVALUATE_ROOTN)
    v.baseCoefficient = c
    v.baseExponent = e
    v.power = n
    return evaluateWithRisingPrecision(neg, NO_NEAR, v)
}

/**
 * preferredPowerExponent (Go's prefPow) returns floor(y * q), the preferred exponent of an
 * exact x^y where q is the exponent of x, limited to +-farExp.
 */
private fun preferredPowerExponent(y: UnpackedDecimal, q: Int): Long {
    var a = q.toLong()
    val neg = y.negative != (a < 0)
    if (a < 0) {
        a = -a
    }
    val aw = makeUnsigned128(0L, a)
    val ok = productFitsUnsigned128(y.coefficient, aw)
    var m = multiplyUnsigned128(y.coefficient, aw)
    var exact = true
    if (ok && isZeroUnsigned128(m)) {
        // 0
    } else if (!ok || (y.exponent > 0 && !isZeroUnsigned128(m) &&
            (y.exponent > 7 || m.hi != 0L || !unsignedLT(m.lo, FAR_EXPONENT.toLong())))
    ) {
        m = makeUnsigned128(0L, FAR_EXPONENT.toLong())
    } else if (y.exponent > 0) {
        m = multiplyUnsigned128(m, powerOfTen128(y.exponent))
    } else if (y.exponent < -38) {
        exact = isZeroUnsigned128(m)
        m = UNSIGNED_ZERO
    } else if (y.exponent < 0) {
        val d = divideUnsigned128ByPowerOfTen(m, -y.exponent)
        m = d.quotient
        exact = d.exact
    }
    var v = FAR_EXPONENT.toLong()
    if (m.hi == 0L && unsignedLT(m.lo, FAR_EXPONENT.toLong())) {
        v = m.lo
    }
    if (neg) {
        v = -v
        if (!exact) {
            v--
        }
    }
    return v
}

/**
 * multiPrecisionPreferredPowerExponent returns floor(y * q), the preferred exponent of an
 * exact pow(x, y) or powr(x, y) for q = Q(x) (IEEE 754-2019 9.2.2), for a finite y; beyond
 * +-2^24 it is +-2^24 or so, past every exponent.
 */
internal fun multiPrecisionPreferredPowerExponent(y: UnpackedDecimal, q: Int): Long {
    return preferredPowerExponent(y, q)
}

/**
 * multiPrecisionPow128 is Go's powDec, from the point where x is finite and not zero,
 * positive unless y is an integer, and y is finite, not zero, and not an integer within
 * +-2^62 (those go to pown, as in Go).
 */
internal fun multiPrecisionPow128(x: UnpackedDecimal, y: UnpackedDecimal): UnroundedResult {
    val sx = stripOperandTrailingZeros(x)
    val sy = stripOperandTrailingZeros(y)
    val cx = sx.c
    val ex = sx.count
    val cy = sy.c
    val ey = sy.count
    val yInt = ey >= 0
    val yOdd = ey == 0 && (cy.lo and 1L) != 0L
    if (yInt && ey <= 18) {
        val tens = powerOfTen128(ey)
        if (productFitsUnsigned128(cy, tens)) {
            val v = multiplyUnsigned128(cy, tens)
            if (v.hi == 0L && unsignedLT(v.lo, 1L shl 62)) {
                val yn = v.lo
                return multiPrecisionPown128(x, if (y.negative) -yn else yn)
            }
        }
    }
    val neg = x.negative && yOdd
    val pref = preferredPowerExponent(y, x.exponent)
    if (isOneUnsigned128(cx)) {
        // x is 10^ex, and x^y is 10^(ex * y): exact if that exponent is an integer, and
        // irrational if not.
        val a = if (ex < 0) -ex.toLong() else ex.toLong()
        if (a == 0L) {
            return exactResult(neg, UNSIGNED_ONE, 0L, pref) // |x| is 1
        }
        val aw = makeUnsigned128(0L, a)
        var ok = productFitsUnsigned128(cy, aw)
        var m = multiplyUnsigned128(cy, aw)
        if (ey > 0) {
            m = makeUnsigned128(0L, FAR_EXPONENT.toLong())
            ok = true
        } else if (ey < 0) {
            ok = ok && -ey <= 38
            if (ok) {
                val d = divideUnsigned128ByPowerOfTen(m, -ey)
                m = d.quotient
                ok = d.exact
            }
        }
        if (ok) {
            var exp = FAR_EXPONENT.toLong()
            if (m.hi == 0L && unsignedLT(m.lo, FAR_EXPONENT.toLong())) {
                exp = m.lo
            }
            if ((ex < 0) != y.negative) {
                exp = -exp
            }
            return exactResult(neg, UNSIGNED_ONE, exp, pref)
        }
    } else if (!yInt) {
        // y is p/q in lowest terms with q > 1 a divisor of 10^-ey, and x^y is rational only if
        // x is the qth power of a rational: cx = u^q and q divides ex. Then x^y = (u *
        // 10^(ex/q))^p.
        var v5 = 0
        var t = cy
        while (true) {
            val q = divideUnsigned128ByWord(t, 5L)
            if (remainderOfDivision(t.lo, q.lo, 5L) != 0L) {
                break
            }
            t = q
            v5++
        }
        val v2 = if (cy.lo != 0L) cy.lo.countTrailingZeroBits() else 64 + cy.hi.countTrailingZeroBits()
        val a = maxOf(-ey.toLong() - v2, 0L).toInt()
        val b = maxOf(-ey.toLong() - v5, 0L).toInt()
        if (a <= 6 && b <= 2) {
            var q = 1L shl a
            for (i in 0 until b) {
                q *= 5
            }
            val u = if (q <= 127 && ex.toLong() % q == 0L) rootUnsigned128(cx, q.toInt()) else null
            if (u != null) {
                // p = cy / (2^(-ey-a) * 5^(-ey-b)), an exact division.
                var p = cy
                val s = -ey - a
                if (s >= 64) {
                    p = makeUnsigned128(0L, p.hi ushr (s - 64))
                } else if (s > 0) {
                    p = makeUnsigned128(p.hi ushr s, (p.lo ushr s) or (p.hi shl (64 - s)))
                }
                for (i in -ey - b downTo 1) {
                    p = divideUnsigned128ByWord(p, 5L)
                }
                if (p.hi == 0L && !unsignedLT(1L shl 31, p.lo)) {
                    var pn = p.lo
                    if (y.negative) {
                        pn = -pn
                    }
                    val ep = exactPower(u, (ex.toLong() / q).toInt(), pn)
                    if (ep != null) {
                        return exactResult(false, ep.bigN, ep.exp, pref)
                    }
                }
            }
        }
    }
    val v = Evaluation(EVALUATE_POW)
    v.baseCoefficient = cx
    v.baseExponent = ex
    v.negative = y.negative
    v.exponentCoefficient = cy
    v.exponentExponent = ey
    return evaluateWithRisingPrecision(neg, NO_NEAR, v)
}

// MARK: - To and from decimal128

/** unpackedFromD128 returns the finite or infinite x unpacked. */
internal fun unpackedFromD128(x: Decimal128): UnpackedDecimal {
    val neg = d128_signFlag(x)
    if (d128_isInfinite(x)) {
        return UnpackedDecimal(UNPACKED_INFINITY, neg, UNSIGNED_ZERO, 0)
    }
    val c = d128_u128(x)
    return UnpackedDecimal(UNPACKED_FINITE, neg, makeUnsigned128(c.dw1, c.dw0), d128_qExp(x))
}

/**
 * roundUnroundedResult_ctxnull rounds a finite r into decimal128 with the rounding
 * direction, raising inexact, overflow and underflow as they apply. r carries 37 digits
 * and sticky when inexact, so the rounding drops at least three digits and the fraction
 * below the last only breaks a tie among them.
 */
internal fun roundUnroundedResult_ctxnull(r: UnroundedResult, rounding: Int, ctxnull: Context?): Decimal128 {
    val c = fromLoHi_128_64x64(r.value.coefficient.lo, r.value.coefficient.hi)
    return finalize_128_ctxnull(
        r.value.negative, r.value.exponent, c, if (r.sticky) RESIDUE_LT_HALF else RESIDUE_EXACT, rounding, ctxnull,
    )
}
