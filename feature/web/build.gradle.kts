plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.web"
}

dependencies {
    implementation(libs.androidx.core.ktx)
}
