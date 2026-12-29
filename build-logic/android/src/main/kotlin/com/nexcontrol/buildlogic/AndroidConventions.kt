package com.nexcontrol.buildlogic

import com.android.build.api.dsl.CompileOptions
import com.android.build.api.dsl.Lint
import com.android.build.api.dsl.Packaging
import com.android.build.api.dsl.TestOptions
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

internal fun Project.configureJavaCompileOptions(options: CompileOptions) {
    val javaVersion = JavaVersion.toVersion(libs.versionString("jvmTarget"))
    options.sourceCompatibility = javaVersion
    options.targetCompatibility = javaVersion
    options.isCoreLibraryDesugaringEnabled = true
    dependencies {
        add("coreLibraryDesugaring", libs.library("android-desugarJdkLibs"))
    }
}

internal fun Project.configureLint(lint: Lint) {
    lint.abortOnError = true
    lint.warningsAsErrors = false
    lint.checkReleaseBuilds = true
    lint.xmlReport = true
    lint.htmlReport = true
    lint.lintConfig = rootProject.file("config/lint.xml")
}

internal fun configureTestOptions(testOptions: TestOptions) {
    // Robolectric needs merged Android resources to render Compose UI in JVM tests.
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all { test ->
        test.systemProperty("robolectric.logging.enabled", "false")
        // Hilt's test-side KSP generates sources even in modules without tests, which would otherwise
        // trip Gradle's "no tests discovered" check.
        test.failOnNoDiscoveredTests.set(false)
    }
}

internal fun configurePackaging(packaging: Packaging) {
    packaging.resources.excludes += setOf(
        "/META-INF/{AL2.0,LGPL2.1}",
        "/META-INF/versions/9/OSGI-INF/MANIFEST.MF",
        "/META-INF/DEPENDENCIES",
        "/META-INF/INDEX.LIST",
        "/META-INF/LICENSE*.md",
        "/META-INF/NOTICE*.md",
        "/META-INF/BCKEY.DSA",
        "/META-INF/BCKEY.SF",
    )
}
