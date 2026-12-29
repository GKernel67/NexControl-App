plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.settings"
}

dependencies {
    implementation(projects.core.platform)
    implementation(projects.core.security)
    implementation(projects.protocol.ssh)
    implementation(libs.androidx.biometric)
}
