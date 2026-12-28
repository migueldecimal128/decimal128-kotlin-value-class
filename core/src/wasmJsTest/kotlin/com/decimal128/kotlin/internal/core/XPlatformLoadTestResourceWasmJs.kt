// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.decimal128.kotlin.internal.core

// wasmJs test-resource loader. The corpus lives once in the shared
// decimal128-resources submodule (resources/rosetta); the build hands us its
// absolute path in the DECIMAL128_RESOURCES env var (set on the wasmJsNodeTest
// task), so this is independent of the Node runner's working directory. fileName
// is already "/<suite>/<name>".
//
// Kotlin/Wasm has no `dynamic`: a js(...) call must be the sole expression of a
// top-level function with typed params/return. Error handling is done INSIDE the
// JS (returns null) rather than via a Kotlin try/catch of JsException, which
// depends on WebAssembly.JSTag (recent Node only).

private fun jsEnv(name: String): String? = js("process.env[name] ?? null")

private fun jsReadFileOrNull(absPath: String): String? =
    js("{ try { return require('fs').readFileSync(absPath, 'utf8'); } catch (e) { return null; } }")

actual fun loadTestResourceAsString(fileName: String): String? {
    val base = jsEnv("DECIMAL128_RESOURCES") ?: return null
    return jsReadFileOrNull(base + fileName)
}

// The resources root is the parent of DECIMAL128_RESOURCES (which names
// resources/rosetta).
actual fun loadResourcesFileAsString(relPath: String): String? {
    val rosetta = jsEnv("DECIMAL128_RESOURCES") ?: return null
    return jsReadFileOrNull(rosetta.trimEnd('/').substringBeforeLast('/') + "/" + relPath)
}
