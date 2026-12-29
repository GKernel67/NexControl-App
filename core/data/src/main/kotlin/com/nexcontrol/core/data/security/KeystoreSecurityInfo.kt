package com.nexcontrol.core.data.security

import com.nexcontrol.core.domain.SecurityInfo
import com.nexcontrol.core.domain.VaultProtection
import javax.inject.Inject

class KeystoreSecurityInfo @Inject constructor(private val cipher: KeystoreSecretCipher) : SecurityInfo {
    override fun vaultProtection(): VaultProtection = when (cipher.protection()) {
        KeyProtection.STRONGBOX -> VaultProtection.STRONGBOX
        KeyProtection.TRUSTED_ENVIRONMENT -> VaultProtection.TRUSTED_ENVIRONMENT
        KeyProtection.SOFTWARE -> VaultProtection.SOFTWARE
        KeyProtection.UNKNOWN -> VaultProtection.UNKNOWN
    }
}
