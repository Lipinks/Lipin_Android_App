package androidx.biometric

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider

/**
 * Answers the fingerprint prompt in tests. It lives in the library's package because the library
 * keeps one callback for the whole activity, and only shows it to its own classes.
 */
object Fingerprint {
    fun accepted(activity: FragmentActivity) = callback(activity).onAuthenticationSucceeded(
        BiometricPrompt.AuthenticationResult(null, BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC),
    )

    fun cancelled(activity: FragmentActivity) =
        callback(activity).onAuthenticationError(BiometricPrompt.ERROR_USER_CANCELED, "Cancelled")

    private fun callback(activity: FragmentActivity) =
        ViewModelProvider(activity)[BiometricViewModel::class.java].clientCallback
}
