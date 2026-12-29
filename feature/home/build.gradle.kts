plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.home"
}

dependencies {
    implementation(projects.core.platform)
}
