// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

// JVM actual: read the resource off the test classpath.
actual fun loadTestResourceAsString(fileName: String): String? =
    object {}.javaClass.getResourceAsStream(fileName)?.bufferedReader()?.readText()

// JVM actual: resources.dir is set on every JVM test task (core/build.gradle.kts).
actual fun loadResourcesFileAsString(relPath: String): String? {
    val root = System.getProperty("resources.dir") ?: return null
    val f = java.io.File(root, relPath)
    return if (f.isFile) f.readText() else null
}
