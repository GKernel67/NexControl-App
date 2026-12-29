plugins {
    alias(libs.plugins.nexcontrol.android.library)
}

// FreeRDP engine: prebuilt native libraries (third_party/freerdp/build.sh) plus the JNI bridge.
android {
    namespace = "com.nexcontrol.protocol.freerdp"
}

dependencies {
    api(projects.protocol.rdp)
    implementation(projects.core.logging)
    implementation(libs.kotlinx.coroutines.android)
}
