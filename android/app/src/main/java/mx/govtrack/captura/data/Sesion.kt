package mx.govtrack.captura.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Token del teléfono (se obtiene al canjear el código de invitación). Se guarda cifrado con AES-GCM y una
 * llave del Android Keystore, que no sale del teléfono ni entra en las copias de seguridad.
 */
object Sesion {
    private const val ALIAS = "govtrack_token"
    private lateinit var prefs: SharedPreferences

    @Volatile
    var token: String? = null
        private set

    private val _activa = MutableStateFlow(false)

    /** true si el teléfono ya está activado (hay token guardado). */
    val activa: StateFlow<Boolean> = _activa

    private val _aviso = MutableStateFlow<String?>(null)

    /** Por qué se pide un código otra vez (token vencido o revocado). */
    val aviso: StateFlow<String?> = _aviso

    fun iniciar(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("sesion", Context.MODE_PRIVATE)
        token = prefs.getString("token", null)?.let { runCatching { descifrar(it) }.getOrNull() }
        _activa.value = token != null
    }

    fun guardar(nuevo: String) {
        prefs.edit().putString("token", cifrar(nuevo)).apply()
        token = nuevo
        _aviso.value = null
        _activa.value = true
    }

    /** Olvida el token (vencido o revocado). Los registros pendientes se conservan en el teléfono. */
    fun cerrar(motivo: String?) {
        prefs.edit().remove("token").apply()
        token = null
        _aviso.value = motivo
        _activa.value = false
    }

    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun cifrar(texto: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave()) }
        val dato = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(dato, Base64.NO_WRAP)
    }

    private fun descifrar(guardado: String): String {
        val (iv, dato) = guardado.split(":").let { Base64.decode(it[0], Base64.NO_WRAP) to Base64.decode(it[1], Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, iv)) }
        return String(c.doFinal(dato), Charsets.UTF_8)
    }
}
