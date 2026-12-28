// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
//
// Transcendental microbenchmark for the Kotlin port (D48KotlinWorkOrder.md K-12),
// JVM only: exp, exp10, log, log10, pow, pown n > 0, pown n < 0 and compound
// (CompoundD48OnePlusXWorkOrder.md), each over its 64-input pool from the transcendental
// benchmark pools (resources/d48/bench_pool.txt, named for the D48 work that created them; the
// same pools every port's transcendental benchmark runs, ties-to-even), cycled one input
// per call. Ops call the public flag-free extension functions (`exp()`,
// `pow(Decimal128)`, `pow(Int)`, ...).
//
// Java's TranscBench harness: inputs are read from a `@Volatile` array each
// iteration (no hoisting), each result is stored into a heap array slot (Escape
// Analysis cannot scalar-replace it, so the result allocation is paid), the slots
// are reduced into a sink after each run (through the public `toBid128`; this
// module can't see `internal`), a ~300 ms warmup per op (C2), min over 7 reps.
// Reports ns / op and heap bytes / op (post-warmup, ThreadMXBean
// getThreadAllocatedBytes).
//
// IMPORTANT: benchmark the PRODUCTION config — build with VERIFY_ENABLED = false
// (a local edit, reverted after; the repo default is `true`).
//
// Run: ./gradlew :benchmark:run -q --console=plain -PmainClass=bench.transc.TranscBench
@file:JvmName("TranscBench")

package bench.transc

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.compound
import com.decimal128.kotlin.exp
import com.decimal128.kotlin.exp10
import com.decimal128.kotlin.log
import com.decimal128.kotlin.log10
import com.decimal128.kotlin.logp1
import com.decimal128.kotlin.log2p1
import com.decimal128.kotlin.log10p1
import com.decimal128.kotlin.expm1
import com.decimal128.kotlin.exp10m1
import com.decimal128.kotlin.pow
import com.decimal128.kotlin.pown
import com.decimal128.kotlin.toBid128
import java.io.File
import java.lang.management.ManagementFactory

private const val POOL = 64                 // inputs per op (power of two => `and` mask)
private const val POOL_MASK = POOL - 1

private object State {
    // @Volatile => the JIT re-reads the pool reference each iteration (no hoisting).
    @Volatile @JvmField var xs: Array<Decimal128> = emptyArray()
    @Volatile @JvmField var ys: Array<Decimal128> = emptyArray()
    @Volatile @JvmField var ns: IntArray = IntArray(0)
    @JvmField var sink: Long = 0
}

// Result objects escape here (a heap array store EA cannot see through).
private const val ESC_MASK = 0x3FF
private val DESC = arrayOfNulls<Decimal128>(ESC_MASK + 1)
private val BID = LongArray(2)

private fun sink() {
    var s = 0L
    for (d in DESC) {
        if (d != null) {
            d.toBid128(BID)
            s = s xor BID[0]
        }
    }
    State.sink = State.sink xor s
}

private fun interface K {
    fun run(n: Long)
}

private val TMX = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

private fun warmup(k: K) {
    val ws = System.nanoTime()
    while (System.nanoTime() - ws < 300_000_000L) {
        k.run(1L shl 12)
    }
}

private fun measure(k: K): Double {
    warmup(k)
    var calib = 1L shl 10                       // calibrate per-op cost
    var perOp = 1.0
    while (calib <= (1L shl 30)) {
        val t0 = System.nanoTime()
        k.run(calib)
        val dt = System.nanoTime() - t0
        if (dt > 3_000_000) {
            perOp = dt.toDouble() / calib
            break
        }
        calib = calib shl 3
    }
    val iters = maxOf(10_000L, (100_000_000.0 / maxOf(perOp, 0.05)).toLong())
    var best = Double.MAX_VALUE
    for (r in 0 until 7) {
        val t0 = System.nanoTime()
        k.run(iters)
        val dt = System.nanoTime() - t0
        best = minOf(best, dt.toDouble() / iters)
    }
    return best
}

// Heap bytes allocated per op, post-warmup (so EA-elided allocations don't count).
private fun allocBytesPerOp(k: K): Double {
    warmup(k)
    val m = 200_000L
    val tid = Thread.currentThread().threadId()
    val b0 = TMX.getThreadAllocatedBytes(tid)
    k.run(m)
    val b1 = TMX.getThreadAllocatedBytes(tid)
    return (b1 - b0).toDouble() / m
}

private fun kernel(op: String): K = when (op) {
    "exp" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].exp(); i++ }
        sink()
    }
    "exp10" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].exp10(); i++ }
        sink()
    }
    "log" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].log(); i++ }
        sink()
    }
    "log10" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].log10(); i++ }
        sink()
    }
    "logp1" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].logp1(); i++ }
        sink()
    }
    "log2p1" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].log2p1(); i++ }
        sink()
    }
    "log10p1" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].log10p1(); i++ }
        sink()
    }
    "expm1" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].expm1(); i++ }
        sink()
    }
    "exp10m1" -> K { n ->
        var i = 0L
        while (i < n) { DESC[i.toInt() and ESC_MASK] = State.xs[i.toInt() and POOL_MASK].exp10m1(); i++ }
        sink()
    }
    "pow" -> K { n ->
        var i = 0L
        while (i < n) {
            val j = i.toInt() and POOL_MASK
            DESC[i.toInt() and ESC_MASK] = State.xs[j].pow(State.ys[j])
            i++
        }
        sink()
    }
    "compound" -> K { n ->
        var i = 0L
        while (i < n) {
            val j = i.toInt() and POOL_MASK
            DESC[i.toInt() and ESC_MASK] = State.xs[j].compound(State.ns[j])
            i++
        }
        sink()
    }
    else -> K { n ->                            // pown_pos, pown_neg
        var i = 0L
        while (i < n) {
            val j = i.toInt() and POOL_MASK
            DESC[i.toInt() and ESC_MASK] = State.xs[j].pown(State.ns[j])
            i++
        }
        sink()
    }
}

// Load one op's pool: `op x [y|n]` lines of bench_pool.txt, exactly POOL of them.
private fun load(lines: List<String>, op: String) {
    val xs = arrayOfNulls<Decimal128>(POOL)
    val ys = arrayOfNulls<Decimal128>(POOL)
    val ns = IntArray(POOL)
    var k = 0
    for (line in lines) {
        val f = line.trim().split(Regex("\\s+"))
        if (f.size < 2 || f[0].startsWith("#") || f[0] != op) continue
        check(k < POOL) { "$op: more than $POOL pool lines" }
        xs[k] = checkNotNull(Decimal128.parse(f[1])) { "$op: bad x ${f[1]}" }
        if (op == "pow") {
            ys[k] = checkNotNull(Decimal128.parse(f[2])) { "$op: bad y ${f[2]}" }
        } else if (op.startsWith("pown") || (op == "compound")) {
            ns[k] = f[2].toInt()
        }
        k += 1
    }
    check(k == POOL) { "$op: $k pool lines, want $POOL" }
    State.xs = Array(POOL) { xs[it]!! }
    State.ys = Array(POOL) { ys[it] ?: Decimal128.ZERO }
    State.ns = ns
}

fun main() {
    val resourcesDir = System.getProperty("resources.dir", "resources")
    val lines = File(File(resourcesDir, "d48"), "bench_pool.txt").readLines()
    val ops = arrayOf(
        "exp", "exp10", "log", "log10", "pow", "pown_pos", "pown_neg", "compound",
        "logp1", "log2p1", "log10p1", "expm1", "exp10m1"
    )
    println("== Kotlin transcendentals (bench_pool.txt, 64 inputs/op, ties-to-even) ==")
    println("op            ns/op   bytes/op")
    for (op in ops) {
        load(lines, op)
        val k = kernel(op)
        val ns = measure(k)
        val bpo = allocBytesPerOp(k)
        println(String.format("%-9s  %9.1f  %9.1f", op, ns, bpo))
    }
    if (State.sink == 0x1234_5678L) println("sink")    // keep the sink live
}
