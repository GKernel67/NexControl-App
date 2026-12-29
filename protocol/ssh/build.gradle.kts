plugins {
    alias(libs.plugins.nexcontrol.jvm.library)
}

dependencies {
    api(projects.core.common)
    api(projects.core.model)
    api(projects.core.security)
    implementation(projects.core.logging)
    implementation(libs.sshj)
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)
    runtimeOnly(libs.slf4j.nop)
    testImplementation(libs.apache.sshd.core)
}

dependencies {
    testImplementation("net.i2p.crypto:eddsa:0.3.0")
}
