plugins {
    alias(libs.plugins.nexcontrol.android.library)
    alias(libs.plugins.nexcontrol.hilt)
}

android {
    namespace = "com.nexcontrol.core.platform"
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.logging)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(testFixtures(projects.core.domain))
}
