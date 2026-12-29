package com.nexcontrol.core.platform

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG

/** The system screens where a strong biometric can be enrolled, best first; the caller tries them in order. */
object BiometricEnrollment {
    fun intents(): List<Intent> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            add(Intent(Settings.ACTION_FINGERPRINT_ENROLL))
        }
        add(Intent(Settings.ACTION_SECURITY_SETTINGS))
    }
}
