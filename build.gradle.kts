plugins {
    kotlin("multiplatform") version "2.5.20-dev-6958" apply false
    kotlin("jvm") version "2.5.20-dev-6958" apply false
    id("com.vanniktech.maven.publish") version "0.37.0" apply false
}

group = "com.decimal128"
version = "1.0.0-beta1" // single source of truth; published modules read rootProject.version

// Value classes (JEP 401) are a preview feature of JDK 28. The JVM build uses the JDK 28
// early-access build (openjdk-28-ea+26, ~/Library/Java/JavaVirtualMachines/jdk-28-ea26.jdk;
// selected via jvmToolchain(28)). Kotlin emits Valhalla value classes only with
// -Xvalhalla-value-classes, which requires JVM target 28 and -Xjvm-enable-preview;
// -Xfull-value-classes admits non-@JvmInline (multi-field) `value class` declarations.
// Every JVM test and run step must pass --enable-preview.
subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget("28"))
            freeCompilerArgs.addAll("-Xvalhalla-value-classes", "-Xjvm-enable-preview", "-Xfull-value-classes")
        }
    }
    // JUnit Platform: Gradle 9.0's class-file scanner cannot read class-file v72 (JDK 28) and,
    // under JUnit 4, hands every class (companions, file facades, data carriers) to the runner.
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        jvmArgs("--enable-preview")
    }
    tasks.withType<JavaExec>().configureEach {
        jvmArgs("--enable-preview")
    }
}
