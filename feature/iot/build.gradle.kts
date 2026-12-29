plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.iot"
}

dependencies {
    implementation(projects.protocol.iot)
    implementation(projects.core.security)
    implementation(libs.androidx.core.ktx)
    testImplementation(testFixtures(projects.protocol.iot))
}
