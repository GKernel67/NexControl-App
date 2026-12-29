plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.rdp"
}

dependencies {
    implementation(projects.protocol.freerdp)
    implementation(projects.protocol.rdp)
    implementation(projects.core.security)
    implementation(libs.androidx.core.ktx)
}
