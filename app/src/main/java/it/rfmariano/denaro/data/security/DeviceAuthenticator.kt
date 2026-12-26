package it.rfmariano.denaro.data.security

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface DeviceAuthenticationResult {
    data object Success : DeviceAuthenticationResult
    data object Canceled : DeviceAuthenticationResult
    data object NotConfigured : DeviceAuthenticationResult
    data object Error : DeviceAuthenticationResult
}

interface DeviceAuthenticator {
    suspend fun authenticate(
        title: String,
        subtitle: String,
    ): DeviceAuthenticationResult

    fun openSecuritySettings()
}

class AndroidDeviceAuthenticator(
    private val activity: FragmentActivity,
) : DeviceAuthenticator {
    private val allowedAuthenticators: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

    override suspend fun authenticate(
        title: String,
        subtitle: String,
    ): DeviceAuthenticationResult {
        val availability = BiometricManager.from(activity).canAuthenticate(allowedAuthenticators)
        if (availability == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
            return DeviceAuthenticationResult.NotConfigured
        }
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            return DeviceAuthenticationResult.Error
        }

        return suspendCancellableCoroutine { continuation ->
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult,
                    ) {
                        if (continuation.isActive) {
                            continuation.resume(DeviceAuthenticationResult.Success)
                        }
                    }

                    override fun onAuthenticationError(
                        errorCode: Int,
                        errString: CharSequence,
                    ) {
                        if (!continuation.isActive) return
                        continuation.resume(
                            when (errorCode) {
                                BiometricPrompt.ERROR_CANCELED,
                                BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                                BiometricPrompt.ERROR_USER_CANCELED,
                                    -> DeviceAuthenticationResult.Canceled

                                BiometricPrompt.ERROR_NO_BIOMETRICS,
                                BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                                    -> DeviceAuthenticationResult.NotConfigured

                                else -> DeviceAuthenticationResult.Error
                            },
                        )
                    }
                },
            )
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(allowedAuthenticators)
                .setConfirmationRequired(false)
                .build()
            continuation.invokeOnCancellation { prompt.cancelAuthentication() }
            prompt.authenticate(promptInfo)
        }
    }

    override fun openSecuritySettings() {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                        putExtra(
                            Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                            allowedAuthenticators,
                        )
                    },
                )
            }
            add(Intent(Settings.ACTION_SECURITY_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Fall back to the next settings screen.
            }
        }
    }
}
