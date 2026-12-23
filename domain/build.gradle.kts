import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    api(libs.kotlinx.serialization.json)
    // Test-only: the engine is tested against the same catalog JSON the fake API serves.
    testImplementation(project(":backend"))
    testImplementation(libs.junit)
}

tasks.test {
    maxParallelForks = 2
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
    }
}
