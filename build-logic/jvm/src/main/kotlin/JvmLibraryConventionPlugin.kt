import com.nexcontrol.buildlogic.configureKotlinCompilerOptions
import com.nexcontrol.buildlogic.configureTests
import com.nexcontrol.buildlogic.libs
import com.nexcontrol.buildlogic.library
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/**
 * Pure Kotlin/JVM library. These modules ship inside the Android app, so they must only use APIs that
 * exist on Android (minSdk 26): prefer the Kotlin standard library over newer JDK APIs. Android Lint
 * (`checkDependencies`) verifies this in CI.
 */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        val javaVersion = JavaVersion.toVersion(libs.findVersion("jvmTarget").get().requiredVersion)
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = javaVersion
            targetCompatibility = javaVersion
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                freeCompilerArgs.add("-Xjdk-release=${javaVersion.majorVersion}")
            }
        }
        configureKotlinCompilerOptions()
        configureTests()
        dependencies {
            add("testImplementation", libs.library("kotlin-test"))
            add("testImplementation", libs.library("junit4"))
            add("testImplementation", libs.library("kotlinx-coroutines-test"))
            add("testImplementation", libs.library("turbine"))
        }
    }
}
