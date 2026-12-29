import androidx.biometric.BiometricPrompt
import com.nexcontrol.core.platform.BiometricResult
import com.nexcontrol.core.platform.biometricErrorResult
import org.junit.Test
import kotlin.test.assertEquals

class BiometricErrorsTest {
    @Test
    fun everyPromptErrorHasADeliberateOutcome() {
        val expected = mapOf(
            BiometricPrompt.ERROR_NEGATIVE_BUTTON to BiometricResult.Cancelled(byUser = true),
            BiometricPrompt.ERROR_USER_CANCELED to BiometricResult.Cancelled(byUser = true),
            BiometricPrompt.ERROR_TIMEOUT to BiometricResult.Cancelled(byUser = true),
            BiometricPrompt.ERROR_CANCELED to BiometricResult.Cancelled(byUser = false),
            BiometricPrompt.ERROR_LOCKOUT to BiometricResult.Lockout,
            BiometricPrompt.ERROR_LOCKOUT_PERMANENT to BiometricResult.Lockout,
            BiometricPrompt.ERROR_HW_UNAVAILABLE to BiometricResult.Unavailable,
            BiometricPrompt.ERROR_HW_NOT_PRESENT to BiometricResult.Unavailable,
            BiometricPrompt.ERROR_NO_BIOMETRICS to BiometricResult.Unavailable,
            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL to BiometricResult.Unavailable,
            BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED to BiometricResult.Unavailable,
            BiometricPrompt.ERROR_UNABLE_TO_PROCESS to BiometricResult.Failed,
            BiometricPrompt.ERROR_NO_SPACE to BiometricResult.Failed,
            BiometricPrompt.ERROR_VENDOR to BiometricResult.Failed,
        )
        expected.forEach { (code, result) -> assertEquals(result, biometricErrorResult(code), "error $code") }
    }
}
