plugins {
    alias(libs.plugins.nexcontrol.android.feature)
}

android {
    namespace = "com.nexcontrol.feature.connections"
}

dependencies {
    implementation(projects.protocol.ssh)
    implementation(projects.protocol.rdp)
    implementation(projects.protocol.sql)
    implementation(projects.protocol.iot)
}
