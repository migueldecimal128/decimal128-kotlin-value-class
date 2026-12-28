// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

import kotlinx.cinterop.refTo
import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.getenv

// Native actual: read the resource off the filesystem. On desktop native
// (macOS/Linux) Gradle runs the test task with cwd = module dir, so the corpora —
// which live once in the shared decimal128-resources submodule mounted at
// <repo>/resources — resolve via ../resources/rosetta. The iOS simulator runs the
// test in a sandboxed container with a different cwd, so the relative path fails;
// there the build injects the absolute corpus root through DECIMAL128_RESOURCES
// (same convention as the wasmJs Node tests). Prefer that base when set, else fall
// back to the relative path. fileName is "/<suite>/<name>".
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun loadTestResourceAsString(fileName: String): String? {
    val base = getenv("DECIMAL128_RESOURCES")?.toKString() ?: "../resources/rosetta"
    return readFileOrNull("$base$fileName")
}

// The resources root is the parent of DECIMAL128_RESOURCES (which names
// resources/rosetta), else ../resources relative to the module dir.
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun loadResourcesFileAsString(relPath: String): String? {
    val rosetta = getenv("DECIMAL128_RESOURCES")?.toKString()
    val root = if (rosetta != null) rosetta.trimEnd('/').substringBeforeLast('/') else "../resources"
    return readFileOrNull("$root/$relPath")
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun readFileOrNull(path: String): String? {
    val file = fopen(path, "r") ?: return null
    try {
        val sb = StringBuilder()
        val buffer = ByteArray(4096)
        while (true) {
            val read = fread(buffer.refTo(0), 1u, buffer.size.toULong(), file)
            if (read == 0UL) break
            sb.append(buffer.decodeToString(0, read.toInt()))
        }
        return sb.toString()
    } finally {
        fclose(file)
    }
}
