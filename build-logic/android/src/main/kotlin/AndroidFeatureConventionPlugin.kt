import com.nexcontrol.buildlogic.libs
import com.nexcontrol.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** A user-facing feature: Compose UI + ViewModels + Hilt, depending only on core modules. */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("nexcontrol.android.library")
        pluginManager.apply("nexcontrol.android.compose")
        pluginManager.apply("nexcontrol.hilt")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")
        dependencies {
            add("implementation", project(":core:model"))
            add("implementation", project(":core:common"))
            add("implementation", project(":core:domain"))
            add("implementation", project(":core:logging"))
            add("implementation", project(":core:ui"))
            add("implementation", libs.library("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.library("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.library("androidx-navigation-compose"))
            add("implementation", libs.library("androidx-hilt-navigation-compose"))
            add("implementation", libs.library("androidx-hilt-viewmodel-compose"))
            add("testImplementation", testFixtures(project(":core:domain")))
            add("implementation", libs.library("androidx-compose-material-iconsExtended"))
            add("implementation", libs.library("kotlinx-serialization-json"))
            add("implementation", libs.library("kotlinx-coroutines-android"))
        }
    }
}
