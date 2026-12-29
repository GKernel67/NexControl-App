plugins {
    alias(libs.plugins.nexcontrol.jvm.library)
    alias(libs.plugins.kotlin.serialization)
    `java-test-fixtures`
}

dependencies {
    api(projects.core.common)
    api(projects.core.model)
    implementation(projects.core.logging)
    implementation(libs.kotlinx.serialization.json)
    api(libs.okhttp)
    testImplementation(libs.okhttp.mockwebserver)
    // FakeHomeAssistant: a scripted Home Assistant websocket API, also used by feature:iot tests.
    testFixturesApi(libs.okhttp.mockwebserver)
    testFixturesImplementation(libs.kotlinx.serialization.json)
}
