// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
//
// Cross-port SWEPT microbenchmark for the Kotlin port (JVM target): decimal128
// averaged over a 4096-input operand distribution per op/band (bare `thru`), the
// headline methodology (www swept cross-port work order). Complements the
// fixed-operand best-case rows in BenchTest.
//
// Operands come from the shared string corpus decimal128-resources/swept/<profile>/
// (resolved by absolute path from the `resources.dir` system property wired in
// core/build.gradle.kts), parsed ONCE outside the timed loop with Decimal128.parse
// — the SAME strings every port sweeps, so the numbers run over byte-identical
// operands (and identical to what the C bench sweeps). A band is a relation
// between the two operands: SQ/NQ/OQ/FQ (and P-fin's MIX) feed add AND sub,
// CP/WP/XP feed mul, CD/WD/XD/ET/PT feed div. Operators map to the flag-free
// `_tte` rung.
//
// The magnitude profile (BenchmarkMatrix.md §2.1) is chosen by the SWEPT_PROFILE
// env var — P-gen (default, all 12 bands), P-fin (financial 64-bit: MIX + CP/WP +
// CD/WD/ET/PT), or P-max (wide-path stress: SQ/OQ/FQ + XP + XD); each profile
// gates which bands are feasible, so the run sweeps only that profile's set.
//
// Reported ns/op is the EA-elided (0-alloc) regime — the result is consumed via
// the internal `ubdLo64` and discarded, so C2 scalar-replaces the Decimal128
// (matching BenchTest's ours(EA) column, the fair value-type-comparable number;
// the escape-forced alloc-inclusive cost is a separate JVM diagnostic).
//
// Benchmark the PRODUCTION config (VERIFY_ENABLED=false). Run + capture:
//   ./gradlew :core:jvmTest --tests "com.decimal128.kotlin.SweptBenchTest"
//   then read core/build/test-results/jvmTest/TEST-com.decimal128.kotlin.SweptBenchTest.xml

package com.decimal128.kotlin

import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import kotlin.test.Test

class SweptBenchTest {

    companion object {
        @JvmStatic var sink: Long = 0
        // Escape guard (mirrors BenchTest): storing each result into this static heap
        // array is a hard escape, so C2 cannot scalar-replace the Decimal128 ⇒ the
        // 32 B/op allocation is REIFIED (the alloc-inclusive cost a value-type port
        // never pays; the JVM `thru‡` headline). Small ring keeps the live-set bounded.
        private const val ESC_MASK = 255L
        const val REPS = 15
        @JvmStatic val escapeArr = arrayOfNulls<Decimal128>(256)
        @JvmStatic val bdEsc = arrayOfNulls<BigDecimal>(256)   // BigDecimal peer ring
    }

    // Median of the per-rep ns samples (sorts in place). Odd rep count (15) ⇒ a true single
    // central order statistic (even branch = mean of two, fallback). Median (not min) is the cross-port estimator: robust
    // to the one-sided right tail of scheduler/interrupt contamination without reporting
    // an unachievable best case, matching Google Benchmark's median aggregate.
    private fun median(a: DoubleArray): Double {
        a.sort()
        val m = a.size / 2
        return if (a.size % 2 == 1) a[m] else (a[m - 1] + a[m]) / 2.0
    }

    // Same timing as BenchTest: ~300 ms warmup (OSR), adaptive calibration, median of
    // REPS reps. `k(n)` runs n ops; ns/op = median dt/n.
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
        val samples = DoubleArray(REPS)
        for (r in 0 until REPS) {
            val t0 = System.nanoTime(); k(iters); val dt = System.nanoTime() - t0
            samples[r] = dt.toDouble() / iters
        }
        return median(samples)
    }

    // The band set feasible under each magnitude profile (BenchmarkMatrix.md §2.1;
    // see decimal128-resources/swept/README.md). P-gen = all 12; P-fin folds add/sub
    // into the single realistic MIX stream and drops the >19-digit XP/XD; P-max keeps
    // only the wide-path bands. Add/sub alignment bands are sign-split dataset pairs
    // (AddSubSignSplitWorkOrder): <band>_ss (same-sign) / <band>_os (opposite-sign),
    // identical magnitudes; each runs on BOTH add and sub so every cell is one path.
    // MIX stays blended by design (workload realism).
    private fun profileBands(profile: String): List<String> = when (profile) {
        "P-gen" -> listOf(
            "SQ_ss", "SQ_os", "NQ_ss", "NQ_os", "MQ_ss", "MQ_os", "OQ_ss", "OQ_os",
            "FQ_ss", "FQ_os", "CP", "WP", "XP", "CD", "WD", "XD", "ET", "PT",
        )
        "P-fin" -> listOf("MIX", "CP", "WP", "CD", "WD", "ET", "PT")
        "P-max" -> listOf("SQ_ss", "SQ_os", "OQ_ss", "OQ_os", "FQ_ss", "FQ_os", "XP", "XD")
        // FMA is regime-based (3-operand self+lhs*rhs): FN (near ⇒ Barrett), FF (far ⇒ fits-128).
        "FMA" -> listOf("FN", "FF")
        else -> error("unknown SWEPT_PROFILE '$profile' (expect P-gen|P-fin|P-max|FMA)")
    }

    // Load one FMA band file (3 space-separated canonical strings per line: self
    // lhs rhs) into three parallel arrays for self + lhs*rhs.
    private fun loadBand3(profile: String, band: String): Triple<Array<Decimal128>, Array<Decimal128>, Array<Decimal128>> {
        val dir = System.getProperty("resources.dir", "resources")
        val path = "$dir/swept/$profile/$band.txt"
        val ss = ArrayList<Decimal128>(4096); val ls = ArrayList<Decimal128>(4096); val rs = ArrayList<Decimal128>(4096)
        File(path).forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachLine
            val f = line.split(" ")
            check(f.size == 3) { "$band: bad line $line" }
            ss.add(Decimal128.parse(f[0]) ?: error("$band: parse ${f[0]}"))
            ls.add(Decimal128.parse(f[1]) ?: error("$band: parse ${f[1]}"))
            rs.add(Decimal128.parse(f[2]) ?: error("$band: parse ${f[2]}"))
        }
        return Triple(ss.toTypedArray(), ls.toTypedArray(), rs.toTypedArray())
    }

    // Load one band file into parallel operand arrays (outside the timed loop).
    private fun loadBand(profile: String, band: String): Pair<Array<Decimal128>, Array<Decimal128>> {
        val dir = System.getProperty("resources.dir", "resources")
        val path = "$dir/swept/$profile/$band.txt"
        val xs = ArrayList<Decimal128>(4096)
        val ys = ArrayList<Decimal128>(4096)
        File(path).forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachLine
            val f = line.split(" ")
            check(f.size == 2) { "$band: bad line $line" }
            xs.add(Decimal128.parse(f[0]) ?: error("$band: parse ${f[0]}"))
            ys.add(Decimal128.parse(f[1]) ?: error("$band: parse ${f[1]}"))
        }
        return Pair(xs.toTypedArray(), ys.toTypedArray())
    }

    // EA-elided swept op: result consumed via `ubdLo64` and discarded ⇒ C2
    // scalar-replaces the Decimal128 (0-alloc lower bound). The op result varies
    // with i (not loop-invariant ⇒ no hoisting); the fold into sink defeats DCE.
    private fun sweptEaK(op: Char, xs: Array<Decimal128>, ys: Array<Decimal128>): (Long) -> Unit {
        val n = xs.size
        return when (op) {
            '+' -> { iters -> var s = 0L; var i = 0; var c = 0L; while (c < iters) { s = s xor (xs[i] + ys[i]).ubdLo64; if (++i == n) i = 0; c++ }; sink = sink xor s }
            '-' -> { iters -> var s = 0L; var i = 0; var c = 0L; while (c < iters) { s = s xor (xs[i] - ys[i]).ubdLo64; if (++i == n) i = 0; c++ }; sink = sink xor s }
            '*' -> { iters -> var s = 0L; var i = 0; var c = 0L; while (c < iters) { s = s xor (xs[i] * ys[i]).ubdLo64; if (++i == n) i = 0; c++ }; sink = sink xor s }
            else -> { iters -> var s = 0L; var i = 0; var c = 0L; while (c < iters) { s = s xor (xs[i] / ys[i]).ubdLo64; if (++i == n) i = 0; c++ }; sink = sink xor s }
        }
    }

    // Escape-forced swept op: each result object is stored into the static heap ring
    // (a hard escape) ⇒ the 32 B/op allocation is reified — the alloc-inclusive
    // `thru‡` cost (the JVM-port headline; value-type ports never pay it).
    private fun sweptEscK(op: Char, xs: Array<Decimal128>, ys: Array<Decimal128>): (Long) -> Unit {
        val n = xs.size
        return when (op) {
            '+' -> { iters -> var i = 0; var c = 0L; while (c < iters) { escapeArr[(c and ESC_MASK).toInt()] = xs[i] + ys[i]; if (++i == n) i = 0; c++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
            '-' -> { iters -> var i = 0; var c = 0L; while (c < iters) { escapeArr[(c and ESC_MASK).toInt()] = xs[i] - ys[i]; if (++i == n) i = 0; c++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
            '*' -> { iters -> var i = 0; var c = 0L; while (c < iters) { escapeArr[(c and ESC_MASK).toInt()] = xs[i] * ys[i]; if (++i == n) i = 0; c++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
            else -> { iters -> var i = 0; var c = 0L; while (c < iters) { escapeArr[(c and ESC_MASK).toInt()] = xs[i] / ys[i]; if (++i == n) i = 0; c++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
        }
    }

    // BigDecimal peer (kotlin's idiom baseline; arbitrary-precision, MathContext.DECIMAL128
    // = 34-digit HALF_EVEN). Escape-forced (BigDecimal always allocates); represents every
    // band (no `-` cells).
    private fun loadBandBd(profile: String, band: String): Pair<Array<BigDecimal>, Array<BigDecimal>> {
        val dir = System.getProperty("resources.dir", "resources")
        val path = "$dir/swept/$profile/$band.txt"
        val xs = ArrayList<BigDecimal>(4096); val ys = ArrayList<BigDecimal>(4096)
        File(path).forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachLine
            val f = line.split(" ")
            xs.add(BigDecimal(f[0])); ys.add(BigDecimal(f[1]))
        }
        return Pair(xs.toTypedArray(), ys.toTypedArray())
    }

    private fun sweptBdK(op: Char, xs: Array<BigDecimal>, ys: Array<BigDecimal>): (Long) -> Unit {
        val n = xs.size; val mc = MathContext.DECIMAL128
        return when (op) {
            '+' -> { iters -> var i = 0; var c = 0L; while (c < iters) { bdEsc[(c and ESC_MASK).toInt()] = xs[i].add(ys[i], mc); if (++i == n) i = 0; c++ }; sink = sink xor (bdEsc[0]?.hashCode()?.toLong() ?: 0L) }
            '-' -> { iters -> var i = 0; var c = 0L; while (c < iters) { bdEsc[(c and ESC_MASK).toInt()] = xs[i].subtract(ys[i], mc); if (++i == n) i = 0; c++ }; sink = sink xor (bdEsc[0]?.hashCode()?.toLong() ?: 0L) }
            '*' -> { iters -> var i = 0; var c = 0L; while (c < iters) { bdEsc[(c and ESC_MASK).toInt()] = xs[i].multiply(ys[i], mc); if (++i == n) i = 0; c++ }; sink = sink xor (bdEsc[0]?.hashCode()?.toLong() ?: 0L) }
            else -> { iters -> var i = 0; var c = 0L; while (c < iters) { bdEsc[(c and ESC_MASK).toInt()] = xs[i].divide(ys[i], mc); if (++i == n) i = 0; c++ }; sink = sink xor (bdEsc[0]?.hashCode()?.toLong() ?: 0L) }
        }
    }

    // FMA kernels (Decimal128.fma(a, b, c) = a*b + c): EA-elided + escape-forced.
    private fun sweptEaFmaK(s: Array<Decimal128>, l: Array<Decimal128>, r: Array<Decimal128>): (Long) -> Unit {
        val n = s.size
        return { iters -> var acc = 0L; var i = 0; var c = 0L; while (c < iters) { acc = acc xor Decimal128.fma(l[i], r[i], s[i]).ubdLo64; if (++i == n) i = 0; c++ }; sink = sink xor acc }
    }
    private fun sweptEscFmaK(s: Array<Decimal128>, l: Array<Decimal128>, r: Array<Decimal128>): (Long) -> Unit {
        val n = s.size
        return { iters -> var i = 0; var c = 0L; while (c < iters) { escapeArr[(c and ESC_MASK).toInt()] = Decimal128.fma(l[i], r[i], s[i]); if (++i == n) i = 0; c++ }; sink = sink xor (escapeArr[0]?.ubdLo64 ?: 0L) }
    }

    @Test
    fun swept() {
        val profile = System.getenv("SWEPT_PROFILE")?.takeIf { it.isNotEmpty() } ?: "P-gen"
        // Gradle buffers test stdout, so JSONL goes to a FILE (SWEPT_JSONL_OUT) instead.
        val jsonOut = System.getenv("SWEPT_JSONL_OUT")?.takeIf { it.isNotEmpty() }
        val run = System.getenv("SWEPT_RUN")?.takeIf { it.isNotEmpty() } ?: "Rkosw2"
        val sb = StringBuilder()
        val json = StringBuilder()
        if (jsonOut == null) {
            sb.appendLine("== Kotlin/JVM swept (ns/op, _tte, 4096-avg $profile; median over reps) ==")
            sb.appendLine("ours(EA) = EA-elided 0-alloc lower bound; ours(esc) = escape-forced 32 B/op reified (thru‡ headline)")
            sb.appendLine("op   band     ours(EA)  ours(esc)  bd(BigDecimal)")
        }
        fun emit(imp: String, op: String, cat: String, mode: String, ns: Double) {
            json.append("{\"lang\":\"kotlin\",\"impl\":\"$imp\",\"op\":\"$op\",\"cat\":\"$cat\",")
                .append("\"profile\":\"$profile\",\"arch\":\"arm64\",\"mode\":\"$mode\",")
                .append("\"ns\":${String.format("%.2f", ns)},\"run\":\"$run\"}\n")
        }
        fun row(kind: String, band: String, op: Char, xs: Array<Decimal128>, ys: Array<Decimal128>,
                bx: Array<BigDecimal>, by: Array<BigDecimal>) {
            val ea = measure(sweptEaK(op, xs, ys))
            val esc = measure(sweptEscK(op, xs, ys))
            val bd = measure(sweptBdK(op, bx, by))
            if (jsonOut != null) {
                emit("d128", kind, band, "thru‡", esc); emit("d128", kind, band, "ea", ea)
                emit("BigDecimal", kind, band, "thru", bd)
            } else {
                sb.appendLine(String.format("%-3s  %-3s   %8.2f  %9.2f  bd %9.2f", kind, band, ea, esc, bd))
            }
        }
        fun rowFma(band: String, s: Array<Decimal128>, l: Array<Decimal128>, r: Array<Decimal128>) {
            val ea = measure(sweptEaFmaK(s, l, r))
            val esc = measure(sweptEscFmaK(s, l, r))   // FMA is d128-only (no BigDecimal FMA)
            if (jsonOut != null) {
                emit("d128", "fma", band, "thru‡", esc); emit("d128", "fma", band, "ea", ea)
            } else {
                sb.appendLine(String.format("%-3s  %-3s   %8.2f  %9.2f", "fma", band, ea, esc))
            }
        }
        // Each band's category fixes which op(s) it feeds; the alignment/MIX bands
        // feed both add and sub off one load. FN/FF feed the 3-operand FMA.
        for (band in profileBands(profile)) {
            if (band == "FN" || band == "FF") {
                val (s, l, r) = loadBand3(profile, band); rowFma(band, s, l, r); continue
            }
            // Store cat = band file name minus the underscore ("SQ_ss" -> "SQss").
            val cat = band.replace("_", "")
            val addSub = band == "MIX" ||
                listOf("SQ", "NQ", "MQ", "OQ", "FQ").any { band.startsWith(it) && band.length > 2 }
            when {
                addSub -> {
                    val (xs, ys) = loadBand(profile, band); val (bx, by) = loadBandBd(profile, band)
                    row("add", cat, '+', xs, ys, bx, by); row("sub", cat, '-', xs, ys, bx, by)
                }
                band == "CP" || band == "WP" || band == "XP" -> {
                    val (xs, ys) = loadBand(profile, band); val (bx, by) = loadBandBd(profile, band)
                    row("mul", cat, '*', xs, ys, bx, by)
                }
                else -> {
                    val (xs, ys) = loadBand(profile, band); val (bx, by) = loadBandBd(profile, band)
                    row("div", cat, '/', xs, ys, bx, by)
                }
            }
        }
        if (jsonOut != null) File(jsonOut).writeText(json.toString()) else println(sb)
        if (sink == 0x1234_5678L) println("sink")  // keep sink live
    }
}
