// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest

plugins {
    kotlin("multiplatform")
    id("com.vanniktech.maven.publish")
}

repositories {
    mavenCentral()
    maven("https://redirector.kotlinlang.org/maven/dev")
}

kotlin {
    jvm()
    macosArm64() // host native target (Apple Silicon)
    linuxX64() // native x86 Linux
    iosArm64() // iOS device (folded-in primitive nativeMain covers all native targets)
    iosSimulatorArm64() // iOS simulator on Apple Silicon
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { nodejs() } // Kotlin/Wasm on a JS host; tests run on Node

    jvmToolchain(28)

    sourceSets {
        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(project(":testsupport"))
            }
        }
        // Rosetta conformance corpora live once in the shared decimal128-resources
        // submodule (mounted at <repo>/resources). Expose resources/rosetta on the
        // jvmTest classpath so the JVM getResourceAsStream loader resolves it at the
        // same roots (/dectest, /fptest, /intel, /native, /golden). The native and
        // wasmJs actuals read the same tree by path (see below / the native actual).
        val jvmTest by getting {
            resources.srcDir(rootDir.resolve("resources/rosetta"))
            // The Cairo vectors (988 MB) are read from the submodule in place
            // (loadResourcesFileAsString), not copied onto the classpath.
            resources.exclude("cairo/**")
        }
    }
}

// Phase 1 (wasmJs bring-up): the corpus-driven conformance tests need the
// Node-fs resource loader (Phase 2). Until then, exclude exactly those four
// resource-reading classes from the wasmJs Node test run so the computational
// suite runs green. The wasmJs node test task is a KotlinJsTest; jvm/native test
// tasks are different types and are unaffected, so they keep running the full set.
// Phase 2: the wasmJs Node tests read the corpus from the shared
// decimal128-resources submodule (resources/rosetta) via Node fs. Hand the loader
// an absolute base path through the environment so it is independent of the Node
// runner's working directory. wasmJsNodeTest is a KotlinJsTest; jvm/native test
// tasks are different types and are unaffected.
tasks.withType<KotlinJsTest>().configureEach {
    environment("DECIMAL128_RESOURCES", rootDir.resolve("resources/rosetta").absolutePath)
}

// The swept microbenchmark (SweptBenchTest, jvmTest) reads the shared swept
// corpus by absolute path (it is NOT on the getResourceAsStream classpath, unlike
// resources/rosetta above). Inject the resources root as a system property,
// mirroring the telco harness's `resources.dir` convention.
tasks.named<Test>("jvmTest") {
    systemProperty("resources.dir", rootDir.resolve("resources").absolutePath)
}

// The iOS simulator runs the test binary in a sandboxed container whose working
// directory is NOT the module dir, so the native loader's relative "../resources"
// path fails there (unlike the macOS/Linux native test tasks). Hand it the same
// absolute corpus root the wasmJs tests get, via DECIMAL128_RESOURCES — but through
// the SIMCTL_CHILD_ prefix, which simctl strips and forwards to the simulated
// process so getenv("DECIMAL128_RESOURCES") resolves inside the simulator.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_DECIMAL128_RESOURCES", rootDir.resolve("resources/rosetta").absolutePath)
}

// --- Maven Central (Central Portal) publication -----------------------------
// vanniktech auto-detects the Kotlin Multiplatform plugin and creates every
// per-target publication (jvm, ios*, macos*, linuxX64, wasmJs) plus the root
// multiplatform metadata module, each with sources + javadoc jars, all GPG-signed.
// The former `primitive` module is folded into this one (package internal.primitive),
// so this is a single self-contained artifact with no extra coordinate.
mavenPublishing {
    publishToMavenCentral() // Central Portal (default host in 0.37.0)
    signAllPublications()

    coordinates("com.decimal128", "decimal128-kotlin-value-class", rootProject.version.toString())

    pom {
        name.set("decimal128-kotlin-value-class")
        description.set("IEEE 754-2019 decimal128 arithmetic for Kotlin Multiplatform.")
        inceptionYear.set("2026")
        url.set("https://github.com/migueldecimal128/decimal128-kotlin-value-class")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("https://opensource.org/licenses/MIT")
            }
        }
        developers {
            developer {
                id.set("migueldecimal128")
                name.set("Miguel")
                email.set("miguel@decimal128.com")
                url.set("https://github.com/migueldecimal128")
            }
        }
        scm {
            url.set("https://github.com/migueldecimal128/decimal128-kotlin-value-class")
            connection.set("scm:git:git://github.com/migueldecimal128/decimal128-kotlin-value-class.git")
            developerConnection.set("scm:git:ssh://git@github.com/migueldecimal128/decimal128-kotlin-value-class.git")
        }
    }
}
