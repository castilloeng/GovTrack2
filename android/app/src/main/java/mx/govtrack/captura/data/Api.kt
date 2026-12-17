package mx.govtrack.captura.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import mx.govtrack.captura.BuildConfig

/** Servidor (de `local.properties` en desarrollo; ver app/build.gradle.kts). El token vive en [Sesion]. */
object Config {
    val url: String = BuildConfig.API_URL.trimEnd('/')
}

class RespuestaHttp(val codigo: Int, val cuerpo: String)

/** No hubo respuesta del servidor (sin internet, servidor caído, tiempo agotado). Se reintenta después. */
class SinConexion(causa: Throwable) : Exception(causa.message, causa)

/** El servidor rechazó el token (401): reintentar no sirve. */
class SesionInvalida : Exception("La sesión no es válida")

/** Cliente mínimo de la API (rutas bajo /api) con el token como Bearer. */
object Api {
    fun get(ruta: String) = pedir("GET", ruta, null, null)

    /** Canjea el código de invitación por el token del teléfono (la única llamada sin token). */
    fun activar(codigo: String, nombreEquipo: String): RespuestaHttp {
        val json = org.json.JSONObject().put("codigo", codigo).put("nombre", nombreEquipo).toString()
        return pedir("POST", "/movil/activar", json.toByteArray(Charsets.UTF_8), "application/json", conToken = false)
    }

    fun postJson(ruta: String, json: String) = pedir("POST", ruta, json.toByteArray(Charsets.UTF_8), "application/json")

    fun putImagen(ruta: String, bytes: ByteArray, mime: String) = pedir("PUT", ruta, bytes, mime)

    private fun pedir(metodo: String, ruta: String, cuerpo: ByteArray?, tipo: String?, conToken: Boolean = true): RespuestaHttp {
        val c = URL("${Config.url}/api$ruta").openConnection() as HttpURLConnection
        try {
            c.requestMethod = metodo
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            if (conToken) {
                val token = Sesion.token ?: throw SesionInvalida()
                c.setRequestProperty("Authorization", "Bearer $token")
            }
            c.setRequestProperty("Accept", "application/json")
            if (cuerpo != null) {
                c.doOutput = true
                c.setFixedLengthStreamingMode(cuerpo.size)
                c.setRequestProperty("Content-Type", tipo)
                c.outputStream.use { it.write(cuerpo) }
            }
            val codigo = c.responseCode
            val flujo = if (codigo >= 400) c.errorStream else c.inputStream
            val texto = flujo?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (codigo == 401) throw SesionInvalida()
            return RespuestaHttp(codigo, texto)
        } catch (e: IOException) {
            throw SinConexion(e)
        } finally {
            c.disconnect()
        }
    }
}
