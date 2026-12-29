pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Restrict Google Maven to the groups it actually hosts so that everything else resolves
        // straight from Maven Central (and so JVM-only builds never touch Google Maven).
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.android.*")
                includeGroupByRegex("com\\.google\\.testing.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "NexControl"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

/**
 * `-Pnexcontrol.jvmOnly=true` builds only the pure Kotlin/JVM modules (protocol engines, domain,
 * security primitives). Useful on machines without the Android SDK; CI builds everything.
 */
val jvmOnly = providers.gradleProperty("nexcontrol.jvmOnly").orNull.toBoolean()

// Pure Kotlin/JVM modules: no Android dependencies, fully unit-testable on the JVM.
include(
    ":core:model",
    ":core:common",
    ":core:logging",
    ":core:security",
    ":core:domain",
    ":protocol:terminal",
    ":protocol:ssh",
    ":protocol:rdp",
    ":protocol:sql",
    ":protocol:iot",
    ":core:automation",
)

if (!jvmOnly) {
    include(
        ":app",
        ":core:ui",
        ":core:data",
        ":core:platform",
        ":feature:home",
        ":feature:connections",
        ":feature:settings",
        ":feature:ssh",
        ":feature:web",
        ":feature:rdp",
        ":feature:iot",
        ":protocol:freerdp",
    )
}
