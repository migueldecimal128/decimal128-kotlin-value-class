// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    kotlin("multiplatform")
}

repositories {
    mavenCentral()
    maven("https://redirector.kotlinlang.org/maven/dev")
}

// Shared test-support module: a multiplatform BigInt used as the oracle for
// the primitive/core/wrapper conformance suites. BigInt lives in commonMain
// so consuming modules can use it from their commonTest source sets.
kotlin {
    jvm()
    macosArm64()
    linuxX64()
    iosArm64() // match core: consuming modules' iosArm64 tests resolve the oracle
    iosSimulatorArm64()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { nodejs() } // so consuming modules' wasmJs tests resolve the oracle

    jvmToolchain(28)

    sourceSets {
        val jvmTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
