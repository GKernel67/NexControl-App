buildscript {
    val jvmOnly = providers.gradleProperty("nexcontrol.jvmOnly").orNull.toBoolean()
    repositories {
        if (!jvmOnly) {
            google {
                content {
                    includeGroupByRegex("com\\.android.*")
                    includeGroupByRegex("com\\.google\\.android.*")
                    includeGroupByRegex("com\\.google\\.testing.*")
                    includeGroupByRegex("androidx.*")
                }
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        // Loading every build plugin once, in the root classloader, avoids the "plugin loaded multiple
        // times" class of problems; build-logic only compiles against them.
        classpath(libs.kotlin.gradlePlugin)
        classpath(libs.kotlin.serializationPlugin)
        if (!jvmOnly) {
            classpath(libs.android.gradlePlugin)
            classpath(libs.compose.gradlePlugin)
            classpath(libs.ksp.gradlePlugin)
            classpath(libs.hilt.gradlePlugin)
            classpath(libs.room.gradlePlugin)
        }
    }
}
