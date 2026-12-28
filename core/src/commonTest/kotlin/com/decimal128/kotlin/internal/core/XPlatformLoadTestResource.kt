// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

// Cross-platform test-resource loader (the single KMP seam for the rosetta /
// golden conformance harness). fileName is classpath-style with a leading '/'
// (e.g. "/golden/kotlin_logexp.txt"). Resources live once under
// core/src/jvmTest/resources/...; the JVM actual reads them off the classpath,
// the native actual off the filesystem relative to the module dir.
expect fun loadTestResourceAsString(fileName: String): String?

// The second seam (D48KotlinWorkOrder.md K-11): a file of the shared
// decimal128-resources submodule by its path relative to the submodule root
// (e.g. "d48/ops.txt"), for data outside resources/rosetta. JVM: the
// `resources.dir` system property; native and wasm: the parent of
// DECIMAL128_RESOURCES (which names resources/rosetta), else ../resources.
// Null if absent.
expect fun loadResourcesFileAsString(relPath: String): String?
