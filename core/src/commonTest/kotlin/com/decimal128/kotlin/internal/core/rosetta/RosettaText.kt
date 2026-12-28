// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

// Rosetta — the text primitives (Rosetta.md §5 support, §13). Every string/token
// operation the parsers and dialect need is named here, so the host's string API
// lives in ONE place. An absent index is the -1 sentinel.
object RosettaText {

    // Tokenize on runs of space/tab, dropping empty tokens.
    fun splitWhitespace(s: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        val n = s.length
        while (i < n) {
            while (i < n && (s[i] == ' ' || s[i] == '\t')) {
                i += 1
            }
            if (i >= n) {
                break
            }
            val start = i
            while (i < n && s[i] != ' ' && s[i] != '\t') {
                i += 1
            }
            out.add(s.substring(start, i))
        }
        return out
    }

    // Split into lines on newline, KEEPING empty lines so line-oriented callers
    // can drop blanks themselves. A trailing '\r' is dropped so CRLF input is
    // normalized (some dectest corpora are CRLF).
    fun splitLines(s: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        val n = s.length
        var i = 0
        while (i < n) {
            if (s[i] == '\n') {
                val end = if (i > start && s[i - 1] == '\r') i - 1 else i
                out.add(s.substring(start, end))
                start = i + 1
            }
            i += 1
        }
        val end = if (n > start && s[n - 1] == '\r') n - 1 else n
        out.add(s.substring(start, end))
        return out
    }

    // True iff `s` starts with `prefix`.
    fun hasPrefix(s: String, prefix: String): Boolean = s.startsWith(prefix)

    // The first `n` characters of `s` (clamped).
    fun take(s: String, n: Int): String {
        val k = minOf(maxOf(n, 0), s.length)
        return s.substring(0, k)
    }

    // `s` with its first `n` characters removed (clamped).
    fun drop(s: String, n: Int): String {
        val k = minOf(maxOf(n, 0), s.length)
        return s.substring(k)
    }

    // `s` with leading/trailing space and tab removed.
    fun trim(s: String): String {
        var lo = 0
        var hi = s.length
        while (lo < hi && (s[lo] == ' ' || s[lo] == '\t')) {
            lo += 1
        }
        while (hi > lo && (s[hi - 1] == ' ' || s[hi - 1] == '\t')) {
            hi -= 1
        }
        return s.substring(lo, hi)
    }

    // `s` with every occurrence of `ch` removed.
    fun removingChar(s: String, ch: Char): String {
        val sb = StringBuilder(s.length)
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            if (c != ch) {
                sb.append(c)
            }
            i += 1
        }
        return sb.toString()
    }

    // True iff every character of `s` is one of `allowed`. Vacuously true for the
    // empty string.
    fun allCharsIn(s: String, allowed: String): Boolean {
        var i = 0
        val n = s.length
        while (i < n) {
            if (allowed.indexOf(s[i]) < 0) {
                return false
            }
            i += 1
        }
        return true
    }

    // The index of the first element equal to `target`, or -1 if absent.
    fun indexOf(items: List<String>, target: String): Int = items.indexOf(target)
}
