import com.android.build.api.dsl.LibraryExtension
import com.nexcontrol.buildlogic.configureJavaCompileOptions
import com.nexcontrol.buildlogic.configureKotlinCompilerOptions
import com.nexcontrol.buildlogic.configureLint
import com.nexcontrol.buildlogic.configurePackaging
import com.nexcontrol.buildlogic.configureTestOptions
import com.nexcontrol.buildlogic.configureTests
import com.nexcontrol.buildlogic.libs
import com.nexcontrol.buildlogic.library
import com.nexcontrol.buildlogic.versionInt
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        extensions.configure<LibraryExtension> {
            compileSdk = libs.versionInt("compileSdk")
            defaultConfig {
                minSdk = libs.versionInt("minSdk")
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                if (file("consumer-rules.pro").exists()) consumerProguardFiles("consumer-rules.pro")
            }
            configureJavaCompileOptions(compileOptions)
            lint { configureLint(this) }
            configureTestOptions(testOptions)
            configurePackaging(packaging)
        }
        configureKotlinCompilerOptions()
        configureTests()
        dependencies {
            add("testImplementation", libs.library("kotlin-test"))
            add("testImplementation", libs.library("junit4"))
            add("testImplementation", libs.library("kotlinx-coroutines-test"))
            add("testImplementation", libs.library("turbine"))
            add("testImplementation", libs.library("robolectric"))
            add("testImplementation", libs.library("androidx-test-core"))
            add("testImplementation", libs.library("androidx-test-ext-junit"))
        }
    }
}
