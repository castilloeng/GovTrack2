package mx.govtrack.captura.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import mx.govtrack.captura.BuildConfig

/** Servidor y token. Mientras el login esté pendiente, el token sale de `local.properties` (ver app/build.gradle.kts). */
object Config {
    val url: String = BuildConfig.API_URL.trimEnd('/')
    val token: String = BuildConfig.API_TOKEN
}

class RespuestaHttp(val codigo: Int, val cuerpo: String)

/** No hubo respuesta del servidor (sin internet, servidor caído, tiempo agotado). Se reintenta después. */
class SinConexion(causa: Throwable) : Exception(causa.message, causa)

/** El servidor rechazó el token (401): reintentar no sirve. */
class SesionInvalida : Exception("La sesión no es válida")

/** Cliente mínimo de la API (rutas bajo /api) con el token como Bearer. */
object Api {
    fun get(ruta: String) = pedir("GET", ruta, null, null)

    fun postJson(ruta: String, json: String) = pedir("POST", ruta, json.toByteArray(Charsets.UTF_8), "application/json")

    fun putImagen(ruta: String, bytes: ByteArray, mime: String) = pedir("PUT", ruta, bytes, mime)

    private fun pedir(metodo: String, ruta: String, cuerpo: ByteArray?, tipo: String?): RespuestaHttp {
        val c = URL("${Config.url}/api$ruta").openConnection() as HttpURLConnection
        try {
            c.requestMethod = metodo
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer ${Config.token}")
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
