package mx.govtrack.captura.data

import android.content.ContentValues
import android.content.Context
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mx.govtrack.captura.CatalogoLocal
import mx.govtrack.captura.Formulario
import org.json.JSONArray
import org.json.JSONObject

data class Fila(val uuid: String, val nombre: String, val seccion: Int?, val estado: String, val detalle: String?, val creadoMs: Long)

data class EstadoUi(
    val usuario: String? = null,
    /** El ADMIN le habilitó "Ingresar manualmente (sin OCR)"; por omisión no. Viene de GET /me. */
    val capturaManual: Boolean = false,
    val municipio: String? = null,
    val filas: List<Fila> = emptyList(),
    /** Registros que cuentan: enviados y pendientes (no los duplicados ni los rechazados). */
    val total: Int = 0,
    val hoy: Int = 0,
    val semana: Int = 0,
    val pendientes: Int = 0,
    val enLinea: Boolean = true,
    val sincronizando: Boolean = false,
    val mensaje: String? = null,
)

/**
 * Todo lo que toca la base local y el servidor. Guardar un registro nunca necesita internet:
 * queda PENDIENTE y `sincronizar()` lo sube cuando hay conexión.
 */
object Repositorio {
    private lateinit var contexto: Context
    private lateinit var bd: Bd
    private val candado = Mutex()
    private val _estado = MutableStateFlow(EstadoUi())
    val estado: StateFlow<EstadoUi> = _estado

    fun iniciar(ctx: Context, enLinea: Boolean) {
        contexto = ctx.applicationContext
        bd = Bd(contexto)
        _estado.update { it.copy(enLinea = enLinea) }
        recargar()
    }

    fun enLinea(valor: Boolean) = _estado.update { it.copy(enLinea = valor) }

    // ---------------------------------------------------------------- lectura

    private fun kv(clave: String): String? =
        bd.readableDatabase.rawQuery("SELECT valor FROM kv WHERE clave = ?", arrayOf(clave)).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun guardarKv(clave: String, valor: String) {
        bd.writableDatabase.execSQL("INSERT INTO kv (clave, valor) VALUES (?, ?) ON CONFLICT (clave) DO UPDATE SET valor = excluded.valor", arrayOf(clave, valor))
    }

    /** Primer municipio permitido al usuario (id, nombre), o null si aún no se ha sincronizado. */
    fun municipioActual(): Pair<Int, String>? {
        val lista = kv("municipios")?.let { JSONArray(it) } ?: return null
        if (lista.length() == 0) return null
        val m = lista.getJSONObject(0)
        return m.getInt("id") to m.getString("nombre")
    }

    /** Catálogo (secciones, colonias, casillas) guardado para capturar sin conexión. */
    fun catalogo(municipioId: Int): JSONObject? = kv("catalogo:$municipioId")?.let { JSONObject(it) }

    /** Catálogo del municipio actual, ya parseado, o null si aún no se ha sincronizado. */
    fun catalogoLocal(): CatalogoLocal? = municipioActual()?.let { catalogo(it.first) }?.let { CatalogoLocal.desde(it) }

    /** Últimos valores de zona, ruta y distritos: se repiten de un registro al siguiente. */
    fun ultimos(): Map<String, String> {
        val o = kv("ultimos")?.let { JSONObject(it) } ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    fun guardarUltimos(f: Formulario) {
        val o = JSONObject(mapOf("zona" to f.zona, "ruta" to f.ruta, "distritoLocal" to f.distritoLocal, "distritoFederal" to f.distritoFederal))
        guardarKv("ultimos", o.toString())
    }

    fun recargar() {
        val db = bd.readableDatabase
        val filas = db.rawQuery("SELECT uuid, nombre, seccion, estado, detalle, creado_ms FROM registro ORDER BY creado_ms DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Fila(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getInt(2), c.getString(3), c.getString(4), c.getLong(5)))
                }
            }
        }
        val cuentan = filas.filter { it.estado == Estado.ENVIADO || it.estado == Estado.PENDIENTE }
        val zona = ZoneId.systemDefault()
        val hoy = LocalDate.now(zona)
        val lunes = hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        fun dia(f: Fila) = Instant.ofEpochMilli(f.creadoMs).atZone(zona).toLocalDate()
        val me = kv("me")?.let { JSONObject(it) }
        val usuario = me?.optString("nombre")?.ifBlank { null }
        _estado.update {
            it.copy(
                usuario = usuario,
                capturaManual = me?.optBoolean("captura_manual", false) ?: false,
                municipio = municipioActual()?.second,
                filas = filas,
                total = cuentan.size,
                hoy = cuentan.count { f -> dia(f) == hoy },
                semana = cuentan.count { f -> !dia(f).isBefore(lunes) },
                pendientes = filas.count { f -> f.estado == Estado.PENDIENTE },
            )
        }
    }

    // -------------------------------------------------------------- escritura

    /** Guarda el registro en el teléfono (PENDIENTE). No necesita internet. */
    fun guardarRegistro(payload: JSONObject, nombre: String, creado: Instant = Instant.now()) {
        val v = ContentValues().apply {
            put("uuid", payload.getString("uuid"))
            put("municipio_id", payload.getInt("municipio_id"))
            put("payload", payload.toString())
            put("nombre", nombre)
            if (payload.has("seccion")) put("seccion", payload.getInt("seccion"))
            put("estado", Estado.PENDIENTE)
            put("creado_ms", creado.toEpochMilli())
        }
        bd.writableDatabase.insertOrThrow("registro", null, v)
        recargar()
    }

    /** Foto o firma de un registro: se copia a la carpeta privada y se sube después de enviar el registro. */
    fun guardarArchivo(uuid: String, tipo: String, bytes: ByteArray) {
        val dir = File(contexto.filesDir, "pendientes/$uuid").apply { mkdirs() }
        val f = File(dir, tipo.lowercase())
        f.writeBytes(bytes)
        bd.writableDatabase.execSQL("INSERT OR REPLACE INTO archivo (uuid, tipo, ruta) VALUES (?, ?, ?)", arrayOf(uuid, tipo, f.absolutePath))
    }

    // ---------------------------------------------------------- sincronización

    /**
     * Sube lo pendiente y baja lo nuevo. Devuelve false si hay que reintentar más tarde (sin conexión o
     * error del servidor); true si terminó o si el problema no se arregla reintentando (sesión inválida).
     */
    suspend fun sincronizar(): Boolean = candado.withLock {
        _estado.update { it.copy(sincronizando = true, mensaje = null) }
        var reintentar = false
        var mensaje: String? = null
        try {
            withContext(Dispatchers.IO) {
                if (Sesion.token == null) throw SesionInvalida()
                enviarRegistros()
                subirArchivos()
                descargarCuenta()
                traerMisRegistros()
            }
        } catch (e: SinConexion) {
            reintentar = true
            mensaje = "Sin conexión con el servidor"
        } catch (e: SesionInvalida) {
            // Token vencido o teléfono revocado: se pide un código nuevo. Lo pendiente se queda en el teléfono.
            if (Sesion.token != null) Sesion.cerrar("Este teléfono ya no está autorizado. Pide un código nuevo al administrador.")
        } catch (e: ErrorServidor) {
            reintentar = true
            mensaje = e.message
        }
        withContext(Dispatchers.IO) { recargar() }
        _estado.update { it.copy(sincronizando = false, mensaje = mensaje) }
        !reintentar
    }

    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Sincroniza ya, sin esperar al trabajo programado (que, tras un fallo, queda en espera con reintentos cada vez
     * más largos). Se usa al abrir la app y cuando vuelve la conexión; el candado evita que se encimen.
     */
    fun sincronizarAhora() {
        ambito.launch { sincronizar() }
    }

    /** Canjea el código de invitación. Devuelve el mensaje de error, o null si el teléfono quedó activado. */
    suspend fun activar(codigo: String): String? = withContext(Dispatchers.IO) {
        try {
            val r = Api.activar(codigo, "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            if (r.codigo != 200) return@withContext mensajeDe(r)
            Sesion.guardar(JSONObject(r.cuerpo).getString("token"))
            sincronizarAhora()
            null
        } catch (e: SinConexion) {
            "Sin conexión con el servidor. Revisa tu internet."
        } catch (e: SesionInvalida) {
            "No se pudo activar"
        }
    }

    private class ErrorServidor(mensaje: String) : Exception(mensaje)

    private fun mensajeDe(r: RespuestaHttp): String =
        runCatching { JSONObject(r.cuerpo).optString("error") }.getOrNull()?.ifBlank { null } ?: "Error ${r.codigo}"

    private fun enviarRegistros() {
        val db = bd.writableDatabase
        val pendientes = db.rawQuery("SELECT uuid, payload FROM registro WHERE estado = ? ORDER BY creado_ms", arrayOf(Estado.PENDIENTE)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
        }
        for ((uuid, payload) in pendientes) {
            val r = Api.postJson("/movil/ciudadanos", payload)
            when (r.codigo) {
                200, 201 -> marcar(uuid, Estado.ENVIADO, null, JSONObject(r.cuerpo).optInt("id").takeIf { it > 0 })
                409 -> {
                    val dup = runCatching { JSONObject(r.cuerpo).optJSONObject("duplicado") }.getOrNull()
                    val detalle = if (dup != null) "Ya estaba registrado por ${dup.optString("capturado_por")} el ${dup.optString("fecha").take(10)}" else mensajeDe(r)
                    marcar(uuid, Estado.DUPLICADO, detalle, null)
                }
                400, 403, 404 -> marcar(uuid, Estado.ERROR, mensajeDe(r), null)
                else -> throw ErrorServidor("El servidor respondió ${r.codigo}")
            }
        }
    }

    private fun marcar(uuid: String, estado: String, detalle: String?, remoteId: Int?) {
        val v = ContentValues().apply {
            put("estado", estado)
            put("detalle", detalle)
            put("remote_id", remoteId)
        }
        bd.writableDatabase.update("registro", v, "uuid = ?", arrayOf(uuid))
        // Un registro que no se aceptó no necesita sus fotos.
        if (estado != Estado.ENVIADO) descartarArchivos(uuid)
    }

    private fun descartarArchivos(uuid: String) {
        File(contexto.filesDir, "pendientes/$uuid").deleteRecursively()
        bd.writableDatabase.delete("archivo", "uuid = ?", arrayOf(uuid))
    }

    /** Fotos y firma de registros ya enviados. Se borran del teléfono en cuanto el servidor las recibe. */
    private fun subirArchivos() {
        val db = bd.writableDatabase
        val lista = db.rawQuery(
            "SELECT a.uuid, a.tipo, a.ruta FROM archivo a JOIN registro r ON r.uuid = a.uuid WHERE r.estado = ?",
            arrayOf(Estado.ENVIADO),
        ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getString(2))) } }
        for ((uuid, tipo, ruta) in lista) {
            val archivo = File(ruta)
            if (archivo.exists()) {
                val bytes = archivo.readBytes()
                val mime = if (bytes.size > 3 && bytes[0] == 0x89.toByte()) "image/png" else "image/jpeg"
                val r = Api.putImagen("/movil/ciudadanos/$uuid/archivos/$tipo", bytes, mime)
                if (r.codigo >= 500) throw ErrorServidor("El servidor respondió ${r.codigo}")
                // 200 = subido. Un 4xx no se arregla reintentando: se descarta para no atascar la cola.
            }
            archivo.delete()
            db.delete("archivo", "uuid = ? AND tipo = ?", arrayOf(uuid, tipo))
        }
    }

    /** Usuario, municipios permitidos y sus catálogos (para capturar sin conexión). */
    private fun descargarCuenta() {
        val me = Api.get("/me")
        if (me.codigo == 200) guardarKv("me", me.cuerpo)
        val muns = Api.get("/municipios")
        if (muns.codigo != 200) throw ErrorServidor("No se pudieron leer los municipios (${muns.codigo})")
        guardarKv("municipios", muns.cuerpo)
        val lista = JSONArray(muns.cuerpo)
        for (i in 0 until lista.length()) {
            val id = lista.getJSONObject(i).getInt("id")
            val cat = Api.get("/movil/municipios/$id/catalogo")
            if (cat.codigo == 200) guardarKv("catalogo:$id", cat.cuerpo)
        }
    }

    /** Registros del usuario que ya están en el servidor (por ejemplo, capturados desde otro teléfono). */
    private fun traerMisRegistros() {
        var pagina = 1
        while (true) {
            val r = Api.get("/movil/ciudadanos?limite=100&pagina=$pagina")
            if (r.codigo != 200) return
            val filas = JSONObject(r.cuerpo).getJSONArray("filas")
            for (i in 0 until filas.length()) {
                val f = filas.getJSONObject(i)
                val v = ContentValues().apply {
                    put("uuid", f.getString("uuid"))
                    put("municipio_id", 0)
                    put("payload", "{}")
                    put("nombre", f.getString("nombre"))
                    if (!f.isNull("seccion")) put("seccion", f.getInt("seccion"))
                    put("estado", Estado.ENVIADO)
                    put("creado_ms", Instant.parse(f.getString("created_at")).toEpochMilli())
                }
                bd.writableDatabase.insertWithOnConflict("registro", null, v, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
            }
            if (filas.length() < 100) return
            pagina++
        }
    }
}
