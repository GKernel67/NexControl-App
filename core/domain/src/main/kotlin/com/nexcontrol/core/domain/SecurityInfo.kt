package com.nexcontrol.core.domain

/** Where the vault encryption key is held, for the Security settings screen. */
enum class VaultProtection { STRONGBOX, TRUSTED_ENVIRONMENT, SOFTWARE, UNKNOWN }

interface SecurityInfo {
    fun vaultProtection(): VaultProtection
}
