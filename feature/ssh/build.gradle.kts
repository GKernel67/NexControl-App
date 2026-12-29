plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.ssh"
}

dependencies {
    implementation(projects.protocol.ssh)
    implementation(projects.protocol.terminal)
    implementation(projects.core.platform)
    implementation(libs.androidx.core.ktx)
}
