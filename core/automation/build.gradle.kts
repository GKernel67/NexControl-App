plugins {
    alias(libs.plugins.nexcontrol.jvm.library)
}

dependencies {
    api(projects.core.model)
    api(projects.core.common)
    api(projects.core.domain)
    implementation(projects.core.logging)
}
