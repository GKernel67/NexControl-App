plugins {
    alias(libs.plugins.nexcontrol.jvm.library)
}

dependencies {
    api(projects.core.common)
    api(projects.core.model)
    api(projects.core.security)
    implementation(projects.core.logging)
    implementation(libs.bouncycastle.prov)
}
