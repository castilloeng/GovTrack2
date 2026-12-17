package mx.govtrack.captura

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Desbloqueo con la huella, el rostro, el PIN o el patrón del propio teléfono. */
object Bloqueo {
    private const val PERMITIDO = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** false si el teléfono no tiene ningún bloqueo de pantalla configurado. */
    fun disponible(actividad: FragmentActivity): Boolean =
        BiometricManager.from(actividad).canAuthenticate(PERMITIDO) == BiometricManager.BIOMETRIC_SUCCESS

    fun pedir(actividad: FragmentActivity, alDesbloquear: () -> Unit, alFallar: (String) -> Unit) {
        val prompt = BiometricPrompt(
            actividad,
            ContextCompat.getMainExecutor(actividad),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = alDesbloquear()

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = alFallar(errString.toString())
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Desbloquear GovCapture")
            .setSubtitle("Usa tu huella, PIN o patrón")
            .setAllowedAuthenticators(PERMITIDO)
            .build()
        prompt.authenticate(info)
    }
}
