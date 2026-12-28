// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT
@file:JvmName("TelcoBench")

package bench.telco

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.DecimalContext
import com.decimal128.kotlin.Rounding
import com.decimal128.kotlin.quantized
import com.decimal128.kotlin.toDecimal128
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileWriter

private const val INNUMLEN = 8

// Portable big-endian 64-bit integer reader
private fun readBeUint64(b: ByteArray): Long =
    ((b[0].toLong() and 0xFF) shl 56) or
    ((b[1].toLong() and 0xFF) shl 48) or
    ((b[2].toLong() and 0xFF) shl 40) or
    ((b[3].toLong() and 0xFF) shl 32) or
    ((b[4].toLong() and 0xFF) shl 24) or
    ((b[5].toLong() and 0xFF) shl 16) or
    ((b[6].toLong() and 0xFF) shl 8) or
    (b[7].toLong() and 0xFF)

fun main(args: Array<String>) {
    var sumT = Decimal128.ZERO
    var sumB = Decimal128.ZERO
    var sumD = Decimal128.ZERO

    val baserate = Decimal128.parseOrNaN("0.0013")
    val distrate = Decimal128.parseOrNaN("0.00894")
    val basetax = Decimal128.parseOrNaN("0.0675")
    val disttax = Decimal128.parseOrNaN("0.0341")
    val quantumHundredth = Decimal128.parseOrNaN("0.01")

    val ctxHalfEven = DecimalContext(Rounding.TIES_TO_EVEN)
    val ctxTowardZero = DecimalContext(Rounding.TOWARD_ZERO)

    // Default input: the 1e6 primary workload from the decimal128-resources
    // submodule, located via the absolute `resources.dir` the run task injects.
    val resourcesDir = System.getProperty("resources.dir", "resources")
    var filein = "$resourcesDir/telco/expon180.1e6b"
    var fileou = System.getProperty("java.io.tmpdir") + "/benchmark/telco/out/kotlin/telco.out"
    var calc = true
    var tax = true

    var j = 0
    for (arg in args) {
        if (arg.startsWith("-")) {
            when (arg) {
                "-nocalc" -> calc = false
                "-notax" -> tax = false
                else -> println("Flag '$arg' ignored")
            }
        } else {
            j++
            when (j) {
                1 -> filein = arg
                2 -> fileou = arg
                else -> println("Extra parameter '$arg' ignored")
            }
        }
    }

    println("telco decimal128-kotlin benchmark; processing '$filein'")

    val outf = File(fileou)
    outf.parentFile.mkdirs()
    if (outf.exists()) {
        outf.delete()
    }

    val tStart = System.nanoTime()
    var numbers = 0

    BufferedInputStream(FileInputStream(filein)).use { inp ->
        BufferedWriter(FileWriter(fileou)).use { oup ->
            val buffer = ByteArray(INNUMLEN)
            while (inp.read(buffer) == INNUMLEN) {
                numbers++
                val outStr: String

                if (calc) {
                    val duration = readBeUint64(buffer)
                    val calltype = (duration and 0x01L).toInt()

                    val n = duration.toULong().toDecimal128()
                    val rate = if (calltype == 0) baserate else distrate
                    var p = rate * n

                    // Round price to 2 decimal places using round-half-even
                    p = ctxHalfEven.quantized(p, quantumHundredth)

                    var t = p
                    if (tax) {
                        // Truncate basic tax to 2 decimal places (round toward zero)
                        var b = p * basetax
                        b = ctxTowardZero.quantized(b, quantumHundredth)
                        sumB = sumB + b
                        t = t + b

                        if (calltype != 0) {
                            // Truncate distance tax to 2 decimal places (round toward zero)
                            var d = p * disttax
                            d = ctxTowardZero.quantized(d, quantumHundredth)
                            sumD = sumD + d
                            t = t + d
                        }
                    }
                    sumT = sumT + t
                    outStr = t.toString()
                } else {
                    outStr = "0.77"
                }

                oup.write(outStr + "\r\n")
            }
        }
    }

    val tFinis = System.nanoTime()
    val totalUs = (tFinis - tStart) / 1000.0

    println("-- telco Kotlin benchmark result --")
    println("   $numbers numbers read from '$filein'")
    println("   Time per number: ${"%7.3f".format(totalUs / numbers)}us [$numbers]")
    println("--")
    println("   sumT = $sumT")
    println("   sumB = $sumB")
    println("   sumD = $sumD")
}
