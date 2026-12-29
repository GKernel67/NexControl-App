package com.nexcontrol.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun VersionCatalog.library(alias: String): Provider<MinimalExternalModuleDependency> =
    findLibrary(alias).orElseThrow { IllegalArgumentException("Unknown library alias '$alias'") }

fun VersionCatalog.versionInt(alias: String): Int =
    findVersion(alias).orElseThrow { IllegalArgumentException("Unknown version alias '$alias'") }
        .requiredVersion.toInt()

fun VersionCatalog.versionString(alias: String): String =
    findVersion(alias).orElseThrow { IllegalArgumentException("Unknown version alias '$alias'") }
        .requiredVersion

/** Shared Kotlin compiler settings for every module (JVM and Android). */
fun Project.configureKotlinCompilerOptions() {
    val target = JvmTarget.fromTarget(libs.versionString("jvmTarget"))
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(target)
            freeCompilerArgs.addAll(
                "-Xjsr305=strict",
                "-opt-in=kotlin.RequiresOptIn",
            )
        }
    }
}

/** Consistent, readable test output; integration tests opt in through environment variables. */
fun Project.configureTests() {
    tasks.withType<Test>().configureEach {
        testLogging {
            events("failed", "skipped")
            exceptionFormat = TestExceptionFormat.FULL
            showStandardStreams = false
        }
        maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    }
}
