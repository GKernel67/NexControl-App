plugins {
    alias(libs.plugins.nexcontrol.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(projects.core.common)
    api(projects.core.model)
    implementation(libs.bouncycastle.prov)
    implementation(libs.kotlinx.serialization.json)
}
