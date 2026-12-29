package com.nexcontrol.protocol.ssh

import net.schmizz.sshj.common.SecurityUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

/**
 * sshj needs the full BouncyCastle provider (X25519, Ed25519, ChaCha20-Poly1305). Android ships a
 * stripped provider that is also named "BC", so it is replaced. The real provider is appended at the
 * lowest priority and sshj is told to use it by name, so the platform's default (Conscrypt) still
 * serves everything else, including TLS and the Android Keystore.
 */
object SshSecurity {
    @Volatile
    private var installed = false

    @Synchronized
    fun install() {
        if (installed) return
        val existing = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (existing == null || existing.javaClass.name != BouncyCastleProvider::class.java.name) {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
            Security.addProvider(BouncyCastleProvider())
        }
        SecurityUtils.setRegisterBouncyCastle(false)
        SecurityUtils.setSecurityProvider(BouncyCastleProvider.PROVIDER_NAME)
        installed = true
    }
}
