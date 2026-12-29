package com.nexcontrol.core.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.BiometricToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Strong (Class 3) biometrics only: weak face unlock is not accepted for unlocking stored infrastructure
 * credentials, and the device credential is never offered: the in-app PIN stays the single root of trust
 * and the only fallback.
 *
 * The AES key lives in the Android Keystore, needs a strong biometric authentication for every use and is
 * invalidated by the system when a biometric is enrolled or removed. Enabling encrypts a random token with
 * it; unlocking decrypts that token with the cipher handed back by the prompt.
 */
@Singleton
class KeystoreBiometricGate @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) : BiometricGate {

    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }
    private val promptShowing = AtomicBoolean(false)

    override fun capability(): BiometricCapability {
        val manager = BiometricManager.from(context)
        val strong = manager.canAuthenticate(BIOMETRIC_STRONG)
        val weak = manager.canAuthenticate(BIOMETRIC_WEAK)
        val packages = context.packageManager
        val fingerprint = packages.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        val face = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && packages.hasSystemFeature(PackageManager.FEATURE_FACE)
        val iris = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && packages.hasSystemFeature(PackageManager.FEATURE_IRIS)
        val strongLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) buttonLabel(BIOMETRIC_STRONG) else null
        val weakLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) buttonLabel(BIOMETRIC_WEAK) else null
        // Face counts as weak when only the weak set can authenticate, or when the platform words the strong
        // and weak sets differently (e.g. "Use fingerprint" vs "Use fingerprint or face").
        val faceIsWeak = face && fingerprint && (
            (weak == BiometricManager.BIOMETRIC_SUCCESS && strong != BiometricManager.BIOMETRIC_SUCCESS) ||
                (strongLabel != null && weakLabel != null && strongLabel != weakLabel)
            )
        val status = when (strong) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricCapability.Status.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricCapability.Status.NOT_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE, BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED ->
                BiometricCapability.Status.NO_HARDWARE
            else -> BiometricCapability.Status.UNAVAILABLE
        }
        val kind = when {
            fingerprint && (faceIsWeak || !face) && !iris -> BiometricKind.FINGERPRINT
            face && !fingerprint && !iris -> BiometricKind.FACE
            else -> BiometricKind.GENERIC
        }
        return BiometricCapability(status, kind, weakFaceIgnored = faceIsWeak, buttonLabel = strongLabel)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun buttonLabel(authenticators: Int): String? = runCatching {
        context.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
            ?.getStrings(authenticators)?.buttonLabel?.toString()
    }.getOrNull()

    override suspend fun enroll(activity: FragmentActivity): BiometricResult {
        if (!capability().available) return BiometricResult.Unavailable
        val cipher = withContext(Dispatchers.IO) {
            runCatching {
                deleteKey()
                Cipher.getInstance(AesGcmCipher.TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, generateKey()) }
            }.getOrNull()
        } ?: return BiometricResult.Failed
        val outcome = prompt(activity, BiometricPurpose.ENABLE, cipher)
        if (outcome !is PromptOutcome.Authenticated) {
            withContext(Dispatchers.IO) { deleteKey() }
            return (outcome as PromptOutcome.Error).result
        }
        return withContext(Dispatchers.IO) {
            val secret = BiometricToken.newSecret()
            try {
                val ciphertext = outcome.cipher.doFinal(secret)
                settings.setBiometricToken(BiometricToken.create(secret, outcome.cipher.iv, ciphertext).encode())
                BiometricResult.Success
            } catch (e: GeneralSecurityException) {
                deleteKey()
                BiometricResult.Failed
            } finally {
                secret.fill(0)
            }
        }
    }

    override suspend fun authenticate(activity: FragmentActivity, purpose: BiometricPurpose): BiometricResult {
        if (promptShowing.get()) return BiometricResult.Busy
        val prepared = withContext(Dispatchers.IO) { prepareDecryption() }
        val (token, cipher) = when (prepared) {
            is Prepared.Ready -> prepared.token to prepared.cipher
            Prepared.Invalidated -> return BiometricResult.KeyInvalidated
            Prepared.Failed -> return BiometricResult.Failed
        }
        if (!capability().available) return BiometricResult.Unavailable
        return when (val outcome = prompt(activity, purpose, cipher)) {
            is PromptOutcome.Error -> outcome.result
            is PromptOutcome.Authenticated -> withContext(Dispatchers.IO) {
                try {
                    val plain = outcome.cipher.doFinal(token.ciphertext)
                    val matches = token.matches(plain)
                    plain.fill(0)
                    if (matches) BiometricResult.Success else BiometricResult.Failed
                } catch (e: GeneralSecurityException) {
                    BiometricResult.Failed
                }
            }
        }
    }

    override suspend fun disable() = withContext(Dispatchers.IO) {
        settings.setBiometricToken(null)
        runCatching { deleteKey() }
        Unit
    }

    private sealed interface Prepared {
        class Ready(val token: BiometricToken, val cipher: Cipher) : Prepared
        data object Invalidated : Prepared
        data object Failed : Prepared
    }

    /** A missing key or token while biometric unlock is on means the same as an invalidated key: PIN, then re-enable. */
    private suspend fun prepareDecryption(): Prepared {
        val token = settings.biometricToken()?.let(BiometricToken::decode) ?: return Prepared.Invalidated
        val key = runCatching { keyStore.getKey(ALIAS, null) as? SecretKey }.getOrNull() ?: return Prepared.Invalidated
        return try {
            val cipher = Cipher.getInstance(AesGcmCipher.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmCipher.TAG_BITS, token.iv))
            Prepared.Ready(token, cipher)
        } catch (e: KeyPermanentlyInvalidatedException) {
            Prepared.Invalidated
        } catch (e: GeneralSecurityException) {
            Prepared.Failed
        }
    }

    private sealed interface PromptOutcome {
        class Authenticated(val cipher: Cipher) : PromptOutcome
        class Error(val result: BiometricResult) : PromptOutcome
    }

    private suspend fun prompt(activity: FragmentActivity, purpose: BiometricPurpose, cipher: Cipher): PromptOutcome {
        if (!promptShowing.compareAndSet(false, true)) return PromptOutcome.Error(BiometricResult.Busy)
        try {
            return withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val executor = ContextCompat.getMainExecutor(activity)
                    val prompt = BiometricPrompt(
                        activity,
                        executor,
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                val authenticated = result.cryptoObject?.cipher
                                if (continuation.isActive) {
                                    continuation.resume(
                                        authenticated?.let(PromptOutcome::Authenticated) ?: PromptOutcome.Error(BiometricResult.Failed),
                                    )
                                }
                            }

                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                if (continuation.isActive) continuation.resume(PromptOutcome.Error(biometricErrorResult(errorCode)))
                            }
                        },
                    )
                    continuation.invokeOnCancellation { executor.execute { prompt.cancelAuthentication() } }
                    prompt.authenticate(promptInfo(purpose), BiometricPrompt.CryptoObject(cipher))
                }
            }
        } finally {
            promptShowing.set(false)
        }
    }

    private fun promptInfo(purpose: BiometricPurpose): BiometricPrompt.PromptInfo {
        val (title, subtitle, negative) = when (purpose) {
            BiometricPurpose.UNLOCK -> Triple(R.string.biometric_title, R.string.biometric_subtitle, R.string.biometric_negative)
            BiometricPurpose.ENABLE -> Triple(R.string.biometric_enable_title, R.string.biometric_enable_subtitle, R.string.biometric_cancel)
            BiometricPurpose.CONFIRM_ACTION -> Triple(R.string.biometric_confirm_title, R.string.biometric_confirm_subtitle, R.string.biometric_negative)
        }
        return BiometricPrompt.PromptInfo.Builder()
            .setTitle(context.getString(title))
            .setSubtitle(context.getString(subtitle))
            .setNegativeButtonText(context.getString(negative))
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
    }

    private fun generateKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AesGcmCipher.KEY_BITS)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply {
                // Every use needs a strong biometric, never the device credential.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                } else {
                    // Before Android 11, -1 means "authenticate for each operation", which only a biometric
                    // CryptoObject can do.
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(-1)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    private fun deleteKey() {
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "nexcontrol.biometric.v1"
    }
}
