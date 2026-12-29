package com.nexcontrol.core.model

import java.time.Instant

enum class CredentialKind { PASSWORD, PRIVATE_KEY, TOKEN, CERTIFICATE }

/**
 * Metadata for a secret. The secret material itself is only ever stored in the encrypted vault under
 * [id]; this object is safe to show, log and back up (minus the vault).
 */
data class Credential(
    val id: CredentialId,
    val kind: CredentialKind,
    val label: String,
    /** For private keys: e.g. `ssh-ed25519 SHA256:…`; never key material. */
    val publicInfo: String = "",
    val createdAt: Instant,
)
