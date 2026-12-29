plugins {
    alias(libs.plugins.nexcontrol.android.library)
    alias(libs.plugins.nexcontrol.android.compose)
}

android {
    namespace = "com.nexcontrol.core.ui"
}

dependencies {
    api(projects.core.model)
    api(projects.core.common)
    api(libs.androidx.compose.material.iconsExtended)
    api(libs.androidx.compose.material3.navigationSuite)
    implementation(libs.androidx.core.ktx)
}
