// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
//
// Comparison microbenchmark for the Kotlin port (JVM target) vs java.math.BigDecimal
// pinned to MathContext.DECIMAL128. Same fixed operands and methodology as the
// Java/Go/Rust/Swift harnesses (BenchmarkMatrix.md): volatile operands block C2
// loop-hoisting; results fold into a sink (the EA-elidable internal `ubdLo64`, so the
// result alloc is scalar-replaced like the Java bench) to block dead-code elimination;
// ~300 ms warmup for OSR; adaptive iters; min of reps. Headline is BD/ours.
//
// Lives in jvmTest so it can read the `internal` ubdLo64 (Kotlin seals it, unlike
// Java's public d128_ubdLo64). Run + capture:
//   ./gradlew :core:jvmTest --tests "com.decimal128.kotlin.BenchTest"
//   then read core/build/test-results/jvmTest/TEST-com.decimal128.kotlin.BenchTest.xml
//
// IMPORTANT: benchmark the PRODUCTION config — build with VERIFY_ENABLED=false (the
// repo default is `true` for development). With verify on, the assertion-dense
// FNZ/finalize paths are inflated. (Kotlin's inline-fun verify is far cheaper than
// Java's BooleanSupplier verify, so the on/off gap is smaller here than in the Java
// port — but still measure off for production numbers.)

package com.decimal128.kotlin

import java.lang.management.ManagementFactory
import java.math.BigDecimal
import java.math.MathContext
import kotlin.test.Test

class BenchTest {

    companion object {
        private val MC = MathContext.DECIMAL128
        @Volatile @JvmStatic var dva: Decimal128 = Decimal128.parse("1")!!
        @Volatile @JvmStatic var dvb: Decimal128 = Decimal128.parse("1")!!
        @Volatile @JvmStatic var bva: BigDecimal = BigDecimal.ONE
        @Volatile @JvmStatic var bvb: BigDecimal = BigDecimal.ONE
        // FMA operands (self = addend/receiver, lhs*rhs = product); volatile to block hoisting.
        @Volatile @JvmStatic var dfSelf: Decimal128 = Decimal128.parse("1")!!
        @Volatile @JvmStatic var dfLhs: Decimal128 = Decimal128.parse("1")!!
        @Volatile @JvmStatic var dfRhs: Decimal128 = Decimal128.parse("1")!!
        @JvmStatic var sink: Long = 0
        // Escape guard (mirrors Java run e2): storing each result into this heap array
        // is a hard escape, so C2 cannot scalar-replace the Decimal128 ⇒ the 32 B/op
        // allocation is REIFIED and counted — the alloc-inclusive cost. A small ring
        // (overwrite) keeps live-set bounded; the array is static so it can't be elided.
        private const val ESC_MASK = 255L
        @JvmStatic val escapeArr = arrayOfNulls<Decimal128>(256)
    }

    private fun measure(k: (Long) -> Unit): Double {
        val ws = System.nanoTime()
        while (System.nanoTime() - ws < 300_000_000L) k(1L shl 16)   // warmup (OSR)
        var calib = 1L shl 16
        var perOp = 1.0
        while (calib <= (1L shl 30)) {
            val t0 = System.nanoTime(); k(calib); val dt = System.nanoTime() - t0
            if (dt > 3_000_000) { perOp = dt.toDouble() / calib; break }
            calib = calib shl 3
        }
        val iters = maxOf(100_000L, (30_000_000.0 / maxOf(perOp, 0.05)).toLong())
        var best = Double.MAX_VALUE
        repeat(7) {
            val t0 = System.nanoTime(); k(iters); val dt = System.nanoTime() - t0
            best = minOf(best, dt.toDouble() / iters)
        }
        return best
    }

    private val tmx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocBytesPerOp(k: (Long) -> Unit): Double {
        val ws = System.nanoTime()
        while (System.nanoTime() - ws < 300_000_000L) k(1L shl 16)  // warmup ⇒ C2 + EA
        val m = 5_000_000L
        val tid = Thread.currentThread().threadId()
        val b0 = tmx.getThreadAllocatedBytes(tid); k(m); val b1 = tmx.getThreadAllocatedBytes(tid)
        return (b1 - b0).toDouble() / m
    }

    // EA-elidable: the result is consumed via `ubdLo64` and discarded, so C2 scalar-
    // replaces the Decimal128 (0 B/op — best case, non-escaping regime).
    private fun oursK(op: Char): (Long) -> Unit = when (op) {
        '+' -> { n -> var s = 0L; var i = 0L; while (i < n) { s = s xor (dva + dvb).ubdLo64; i++ }; sink = sink xor s }
        '-' -> { n -> var s = 0L; var i = 0L; while (i < n) { s = s xor (dva - dvb).ubdLo64; i++ }; sink = sink xor s }
        '*' -> { n -> var s = 0L; var i = 0L; while (i < n) { s = s xor (dva * dvb).ubdLo64; i++ }; sink = sink xor s }
        else -> { n -> var s = 0L; var i = 0L; while (i < n) { s = s xor (dva / dvb).ubdLo64; i++ }; sink = sink xor s }
    }

    // Escape-forced: the result object is stored into a static heap array (a hard
    // escape), defeating scalar replacement ⇒ the 32 B/op allocation is real (the
    // alloc-inclusive cost that a value-type port never pays; the escaping regime).
    private fun oursEscK(op: Char): (Long) -> Unit = when (op) {
        '+' -> { n -> var i = 0L; while (i < n) { escapeArr[(i and ESC_MASK).toInt()] = dva + dvb; i++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
        '-' -> { n -> var i = 0L; while (i < n) { escapeArr[(i and ESC_MASK).toInt()] = dva - dvb; i++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
        '*' -> { n -> var i = 0L; while (i < n) { escapeArr[(i and ESC_MASK).toInt()] = dva * dvb; i++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
        else -> { n -> var i = 0L; while (i < n) { escapeArr[(i and ESC_MASK).toInt()] = dva / dvb; i++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
    }

    // Escape-forced FMA: Decimal128.fma(a, b, c) = a*b + c, result stored
    // into the static heap array (hard escape) so the 32 B/op allocation is reified —
    // mirrors oursEscK. FMA is d128-only (no BigDecimal FMA), so no baseline column.
    private fun fmaEscK(): (Long) -> Unit =
        { n -> var i = 0L; while (i < n) { escapeArr[(i and ESC_MASK).toInt()] = Decimal128.fma(dfLhs, dfRhs, dfSelf); i++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }

    private fun bdK(op: Char): (Long) -> Unit = when (op) {
        '+' -> { n -> var s = 0L; var i = 0L; while (i < n) { s += bva.add(bvb, MC).scale(); i++ }; sink += s }
        '-' -> { n -> var s = 0L; var i = 0L; while (i < n) { s += bva.subtract(bvb, MC).scale(); i++ }; sink += s }
        '*' -> { n -> var s = 0L; var i = 0L; while (i < n) { s += bva.multiply(bvb, MC).scale(); i++ }; sink += s }
        else -> { n -> var s = 0L; var i = 0L; while (i < n) { s += bva.divide(bvb, MC).scale(); i++ }; sink += s }
    }

    @Test
    fun bench() {
        val a34 = "12345.67890123456789012345678901234"
        val b34 = "98765.43210987654321098765432109876"
        val cases = listOf(
            Triple("add  SQ", Pair("123456.789", "987654.321"), '+'),
            Triple("sub  SQ", Pair("123456.789", "987654.321"), '-'),
            Triple("add  NQ", Pair("12345.678", "9876.54321"), '+'),
            Triple("sub  NQ", Pair("12345.678", "9876.54321"), '-'),
            Triple("add  OQ", Pair("1234567890123456789012345678901234", "9876543210987654321098765432109876E-4"), '+'),
            Triple("sub  OQ", Pair("1234567890123456789012345678901234", "9876543210987654321098765432109876E-4"), '-'),
            Triple("add  FQ", Pair("1.23456789E+30", "9.87654321E-30"), '+'),
            Triple("sub  FQ", Pair("1.23456789E+30", "9.87654321E-30"), '-'),
            Triple("mul  34", Pair(a34, b34), '*'),
            Triple("div  34", Pair(a34, b34), '/'),
            Triple("add  Pfin", Pair("12345.678", "9876.54321"), '+'),
            Triple("mul  Pfin", Pair("12345.678", "9876.54321"), '*'),
            Triple("div  Pfin", Pair("12345.678", "9876.54321"), '/'),
            // PT measurement: non-PT small divisor vs power-of-ten divisor (two encodings).
            Triple("div  CD ", Pair(a34, "98.76"), '/'),  // non-PT general small divisor
            Triple("div  PT ", Pair(a34, "1000"), '/'),   // power of ten, Cy=1000 (m=3 + strip)
            Triple("div  PT1", Pair(a34, "1E3"), '/'),    // power of ten, Cy=1 (m=0, trivial)
        )
        val sb = StringBuilder()
        sb.appendLine("== Kotlin/JVM: decimal128 vs BigDecimal (MathContext.DECIMAL128) — ns/op (fixed operands) ==")
        sb.appendLine("ours(EA) = EA-elided (0-alloc best case); ours(esc) = escape-forced (32 B/op reified, alloc-inclusive); ratio = BD/ours(esc)")
        sb.appendLine("op   band       ours(EA)  ours(esc)        BD   ratio")
        for ((label, ab, op) in cases) {
            dva = Decimal128.parse(ab.first)!!; dvb = Decimal128.parse(ab.second)!!
            bva = BigDecimal(ab.first); bvb = BigDecimal(ab.second)
            val oEa = measure(oursK(op))
            val oEsc = measure(oursEscK(op))
            val d = measure(bdK(op))
            sb.appendLine(String.format("%-9s  %8.2f  %9.2f  %8.2f  %6.2fx", label, oEa, oEsc, d, d / oEsc))
        }
        sb.appendLine()
        sb.appendLine("== Kotlin/JVM: decimal128 FMA (fma(a, b, c) = a*b + c) — ns/op, escape-forced (alloc-inclusive) ==")
        sb.appendLine("op         ours(esc)")
        val fmaCases = listOf(
            "fma gen"  to Triple("2.5", a34, b34),
            "fma wide" to Triple("1E20", a34, b34),
            "fma near" to Triple(a34, "12345.678", "9876.54321"),
        )
        for ((label, ops) in fmaCases) {
            dfSelf = Decimal128.parse(ops.first)!!; dfLhs = Decimal128.parse(ops.second)!!; dfRhs = Decimal128.parse(ops.third)!!
            val oEsc = measure(fmaEscK())
            sb.appendLine(String.format("%-9s  %9.2f", label, oEsc))
        }
        sb.appendLine()
        sb.appendLine("== Kotlin/JVM: decimal128 heap allocation per op (ours), post-warmup — EA-elided vs escape-forced ==")
        sb.appendLine("op   band     B/op(EA)  B/op(esc)")
        for ((label, ab, op) in cases) {
            dva = Decimal128.parse(ab.first)!!; dvb = Decimal128.parse(ab.second)!!
            val bEa = allocBytesPerOp(oursK(op))
            val bEsc = allocBytesPerOp(oursEscK(op))
            sb.appendLine(String.format("%-9s  %8.1f  %9.1f", label, bEa, bEsc))
        }
        println(sb)
        if (sink == 0x1234_5678L) println("sink")  // keep sink live
    }
}
