// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// Kotlin 2.5.20 dev builds carry -Xvalhalla-value-classes (absent from 2.5.0); they are
// published only to the JetBrains dev repository, so the plugin resolves from there.
pluginManagement {
    repositories {
        maven("https://redirector.kotlinlang.org/maven/dev")
        gradlePluginPortal()
        mavenCentral()
    }
}
rootProject.name = "decimal128-kotlin-value-class"
include("core", "testsupport", "benchmark")
