// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import com.decimal128.kotlin.Decimal128
import com.decimal128.kotlin.internal.interchange.d128_from_dpd64
import com.decimal128.kotlin.internal.primitive.U128
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

// Validates the decimal64 DPD decoder `d128_from_dpd64` against the telco
// benchmark corpus (JVM-only; the cross-platform test-resource seam only exposes
// resources/rosetta, so this filesystem-based cross-check lives in jvmTest).
//
// The telco corpus stores each call duration twice, in parallel files:
//   *.testr / *.1e6r : the duration as a DPD-encoded decimal64 word (8 bytes BE)
//   *.testb / *.1e6b : the SAME duration as a plain big-endian uint64 integer
// Every duration is a small positive integer at exponent 0. So for each 8-byte
// record i:  d128_from_dpd64(testr[i]) must be bitwise-equal to the finite value
// FNZ(+, qExp 0, testb_int[i]).
//
// Files are read in whole 8-byte records; any trailing partial byte (the 10-record
// files carry a trailing 0x0a) is ignored. The 1e6 case is guarded: it is skipped
// (test still passes) when the large files are absent.

private const val REC_LEN = 8

private fun readBeUint64(b: ByteArray, off: Int): Long =
    ((b[off + 0].toLong() and 0xFF) shl 56) or
        ((b[off + 1].toLong() and 0xFF) shl 48) or
        ((b[off + 2].toLong() and 0xFF) shl 40) or
        ((b[off + 3].toLong() and 0xFF) shl 32) or
        ((b[off + 4].toLong() and 0xFF) shl 24) or
        ((b[off + 5].toLong() and 0xFF) shl 16) or
        ((b[off + 6].toLong() and 0xFF) shl 8) or
        (b[off + 7].toLong() and 0xFF)

// Locate the shared decimal128-resources telco directory by walking up from the
// test working directory. Returns null if not found.
private fun findTelcoDir(): File? {
    var dir: File? = File(System.getProperty("user.dir")).absoluteFile
    while (dir != null) {
        val cand = File(dir, "resources/telco")
        if (File(cand, "telco.testr").isFile) {
            return cand
        }
        dir = dir.parentFile
    }
    return null
}

// Cross-check every record in an (r=DPD word, b=integer) telco file pair.
private fun crossCheckPair(rFile: File, bFile: File): Int {
    val rBytes = rFile.readBytes()
    val bBytes = bFile.readBytes()
    val records = minOf(rBytes.size, bBytes.size) / REC_LEN
    assertTrue(records > 0, "no whole records in ${rFile.name}/${bFile.name}")
    var i = 0
    while (i < records) {
        val off = i * REC_LEN
        val dpd64 = readBeUint64(rBytes, off)
        val durationInt = readBeUint64(bBytes, off)
        val expected =
            if (durationInt == 0L) {
                Decimal128.ZERO
            } else {
                decimalFNZ_128(false, 0, U128(durationInt, 0))
            }
        val decoded = d128_from_dpd64(dpd64)
        assertTrue(
            d128_bitwiseEQ(decoded, expected),
            "telco dpd64 mismatch at record $i in ${rFile.name}: dpd64=0x${dpd64.toULong().toString(16)}, duration=$durationInt"
        )
        i++
    }
    return records
}

class TestDpd64Telco {

    @Test
    fun telcoSmoke() {
        val telco = findTelcoDir()
        assertTrue(telco != null, "resources/telco not found (walk-up from ${System.getProperty("user.dir")})")
        val checked = crossCheckPair(File(telco, "telco.testr"), File(telco, "telco.testb"))
        assertTrue(checked >= 10, "expected >= 10 telco.testr records, checked $checked")
    }

    @Test
    fun telcoOneMillion() {
        val telco = findTelcoDir() ?: return // resources absent: skip (still green)
        val rFile = File(telco, "expon180.1e6r")
        val bFile = File(telco, "expon180.1e6b")
        if (!rFile.isFile || !bFile.isFile) {
            return // large corpus absent: skip
        }
        val checked = crossCheckPair(rFile, bFile)
        assertTrue(checked >= 1_000_000, "expected 1e6 telco records, checked $checked")
    }
}
