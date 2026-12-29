plugins {
    alias(libs.plugins.nexcontrol.jvm.library)
    alias(libs.plugins.kotlin.serialization)
    `java-test-fixtures`
}

dependencies {
    api(projects.core.model)
    api(projects.core.common)
    api(projects.core.security)
    implementation(projects.core.logging)
    implementation(libs.javax.inject)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testFixturesApi(libs.kotlinx.coroutines.core)
    testFixturesApi(projects.core.model)
    testFixturesApi(projects.core.security)
}
