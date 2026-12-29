plugins {
    alias(libs.plugins.nexcontrol.android.library)
    alias(libs.plugins.nexcontrol.android.room)
    alias(libs.plugins.nexcontrol.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.nexcontrol.core.data"
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.logging)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(testFixtures(projects.core.domain))
}
