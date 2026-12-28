// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

// Manual application-style benchmark module (JVM only): Cowlishaw's telco.
// Not a shipping module — depends on :core, run with `./gradlew :benchmark:run`.
plugins {
    kotlin("jvm")
    application
}

repositories {
    mavenCentral()
    maven("https://redirector.kotlinlang.org/maven/dev")
}

dependencies {
    implementation(project(":core"))
}

kotlin {
    jvmToolchain(28)
}

application {
    mainClass.set(project.findProperty("mainClass") as String? ?: "bench.telco.TelcoBench")
}

// The JVM has no compile-time source-path anchor, so hand the run task the
// absolute path to the decimal128-resources submodule (cwd-independent).
tasks.named<JavaExec>("run") {
    systemProperty("resources.dir", rootProject.file("resources").absolutePath)
}
