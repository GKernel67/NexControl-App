import com.android.build.api.dsl.ApplicationExtension
import com.nexcontrol.buildlogic.configureJavaCompileOptions
import com.nexcontrol.buildlogic.configureKotlinCompilerOptions
import com.nexcontrol.buildlogic.configureLint
import com.nexcontrol.buildlogic.configurePackaging
import com.nexcontrol.buildlogic.configureTestOptions
import com.nexcontrol.buildlogic.configureTests
import com.nexcontrol.buildlogic.libs
import com.nexcontrol.buildlogic.versionInt
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        extensions.configure<ApplicationExtension> {
            compileSdk = libs.versionInt("compileSdk")
            defaultConfig {
                minSdk = libs.versionInt("minSdk")
                targetSdk = libs.versionInt("targetSdk")
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            configureJavaCompileOptions(compileOptions)
            lint {
                configureLint(this)
                checkDependencies = true
            }
            configureTestOptions(testOptions)
            configurePackaging(packaging)
        }
        configureKotlinCompilerOptions()
        configureTests()
    }
}
