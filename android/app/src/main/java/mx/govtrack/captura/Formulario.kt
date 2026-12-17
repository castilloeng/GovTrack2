package mx.govtrack.captura

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.json.JSONObject

/**
 * Campos que salen de la credencial. Cuando se capturó con las fotos, no se pueden modificar (la sección es la
 * excepción, por ahora, para poder hacer pruebas). Si no se leyeron bien, se repiten las fotos.
 */
val CAMPOS_INE = linkedMapOf(
    "nombres" to "Nombre(s)",
    "apellidoPaterno" to "Apellido paterno",
    "apellidoMaterno" to "Apellido materno",
    "claveElector" to "Clave de elector",
    "curp" to "CURP",
    "fechaNacimiento" to "Fecha de nacimiento",
    "sexo" to "Sexo",
    "domicilio" to "Domicilio",
    "anioRegistro" to "Año de registro",
    "vigencia" to "Vigencia",
)

/** Lo que se muestra al pedir repetir las fotos: los campos de la INE más el reverso (zona MRZ). */
val CAMPOS_LECTURA = LinkedHashMap(CAMPOS_INE).apply { put("reverso", "Reverso (líneas < < <)") }

val ESTATUS = listOf(
    "SIMPATIZANTE" to "Simpatizante",
    "MILITANTE" to "Militante",
    "LIDERAZGO" to "Liderazgo",
    "INDECISO" to "Indeciso",
    "BENEFICIARIO" to "Beneficiario",
    "REP_CASILLA" to "Rep Casilla",
    "PROMOTOR" to "Promotor",
    "VOLUNTARIO" to "Voluntario",
)

fun etiquetaEstatus(codigo: String?) = ESTATUS.firstOrNull { it.first == codigo }?.second

/**
 * Lo que la persona revisa y corrige antes de guardar. Todo son textos tal como se escriben en pantalla;
 * `errores()` dice qué no se puede guardar todavía y `payload()` arma el cuerpo de `POST /api/movil/ciudadanos`.
 * No usa Android, así que se prueba con pruebas unitarias normales.
 */
data class Formulario(
    val nombres: String = "",
    val apellidoPaterno: String = "",
    val apellidoMaterno: String = "",
    val claveElector: String = "",
    val curp: String = "",
    val telefono: String = "",
    val ocupacion: String = "",
    val correo: String = "",
    /** "H", "M" o "" (sin elegir). */
    val sexo: String = "",
    /** dd/mm/aaaa */
    val fechaNacimiento: String = "",
    val domicilio: String = "",
    val seccion: String = "",
    val anioRegistro: String = "",
    val vigencia: String = "",
    val coloniaId: Int? = null,
    val casillaId: Int? = null,
    val zona: String = "",
    val ruta: String = "",
    val distritoLocal: String = "",
    val distritoFederal: String = "",
    val estatus: String? = null,
    val notas: String = "",
    /** La persona aceptó el aviso de privacidad. */
    val acepto: Boolean = false,
    /** Campos que no se leyeron bien o contradicen al reverso (campo → motivo); con ellos hay que repetir las fotos. */
    val problemas: Map<String, String> = emptyMap(),
) {
    fun nombreCompleto(): String = listOf(nombres, apellidoPaterno, apellidoMaterno).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    fun seccionNumero(): Int? = seccion.trim().toIntOrNull()

    /** Campo → mensaje. Vacío = se puede guardar. Las claves son los nombres de los campos de esta clase. */
    fun errores(catalogo: CatalogoLocal? = null, desdeIne: Boolean = false): Map<String, String> = buildMap {
        if (desdeIne) putAll(problemas)
        // Con las fotos, estos datos no se pueden teclear: si no se leyeron, hay que repetir la foto.
        if (desdeIne && curp.isBlank()) put("curp", "No se leyó la CURP")
        if (desdeIne && claveElector.isBlank()) put("claveElector", "No se leyó la clave de elector")
        // El apellido materno puede no existir; el resto de la credencial siempre lo trae.
        if (desdeIne && fechaNacimiento.isBlank()) put("fechaNacimiento", "No se leyó la fecha de nacimiento")
        if (desdeIne && domicilio.isBlank()) put("domicilio", "No se leyó el domicilio")
        if (desdeIne && anioRegistro.isBlank()) put("anioRegistro", "No se leyó el año de registro")
        if (desdeIne && vigencia.isBlank()) put("vigencia", "No se leyó la vigencia")
        if (nombres.isBlank()) put("nombres", "Escribe el nombre")
        if (apellidoPaterno.isBlank()) put("apellidoPaterno", "Escribe el apellido paterno")
        if (sexo != "H" && sexo != "M") put("sexo", "Elige hombre o mujer")
        if (!telefono.filter { it.isDigit() }.let { it.length == 10 } || telefono.any { !it.isDigit() && it !in " -()" }) {
            put("telefono", "Debe tener 10 dígitos")
        }
        if (ocupacion.isBlank()) put("ocupacion", "Escribe la ocupación")
        if (correo.isNotBlank() && !Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(correo.trim())) put("correo", "El correo no es válido")
        if (curp.isNotBlank() && !IneParser.CURP_RE.matches(curp.trim().uppercase())) put("curp", "La CURP no tiene el formato correcto (18 caracteres)")
        if (claveElector.isNotBlank() && !IneParser.CLAVE_RE.matches(claveElector.trim().uppercase())) put("claveElector", "La clave de elector no tiene el formato correcto (18 caracteres)")
        if (fechaNacimiento.isNotBlank() && Captura.fechaIso(fechaNacimiento.trim())?.let(::fechaReal) != true) put("fechaNacimiento", "Usa el formato dd/mm/aaaa")
        val sec = seccionNumero()
        if (sec == null || sec !in 1..9999) put("seccion", "Escribe la sección (número)")
        else if (catalogo != null && !catalogo.existeSeccion(sec)) put("seccion", "La sección $sec no es de este municipio")
        for ((campo, valor) in listOf("anioRegistro" to anioRegistro, "vigencia" to vigencia)) {
            if (valor.isNotBlank() && valor.trim().toIntOrNull()?.let { it in 1900..2100 } != true) put(campo, "Escribe un año de 4 dígitos")
        }
        if (!acepto) put("acepto", "Hace falta que la persona acepte el aviso de privacidad")
    }

    /**
     * @param consentimiento momento en que se aceptó el aviso de privacidad.
     * @throws IllegalStateException si hay errores de validación.
     */
    fun payload(uuid: String, municipioId: Int, consentimiento: Instant, capturado: Instant = consentimiento): JSONObject {
        check(errores().isEmpty()) { "El formulario tiene errores" }
        fun ts(i: Instant) = i.truncatedTo(ChronoUnit.SECONDS).toString()
        fun JSONObject.texto(clave: String, valor: String, mayusculas: Boolean = false) {
            val v = valor.trim().let { if (mayusculas) it.uppercase() else it }
            if (v.isNotEmpty()) put(clave, v)
        }
        return JSONObject().apply {
            put("uuid", uuid)
            put("municipio_id", municipioId)
            texto("nombres", nombres, true)
            texto("apellido_paterno", apellidoPaterno, true)
            texto("apellido_materno", apellidoMaterno, true)
            texto("curp", curp, true)
            texto("clave_elector", claveElector, true)
            Captura.fechaIso(fechaNacimiento.trim())?.let { put("fecha_nacimiento", it) }
            put("sexo", sexo)
            texto("domicilio", domicilio, true)
            put("seccion", seccionNumero())
            anioRegistro.trim().toIntOrNull()?.let { put("anio_registro", it) }
            vigencia.trim().toIntOrNull()?.let { put("vigencia", it) }
            put("telefono", telefono.filter { it.isDigit() })
            texto("correo", correo.lowercase())
            texto("ocupacion", ocupacion)
            coloniaId?.let { put("colonia_id", it) }
            casillaId?.let { put("casilla_id", it) }
            texto("zona", zona)
            texto("ruta", ruta)
            texto("distrito_local", distritoLocal)
            texto("distrito_federal", distritoFederal)
            estatus?.let { put("estatus", it) }
            texto("notas", notas)
            put("consentimiento_at", ts(consentimiento))
            put("capturado_at", ts(capturado))
        }
    }

    companion object {
        /** Prellena el formulario con lo que leyó el OCR (si hay) y con los últimos valores usados. */
        fun desdeIne(f: Frente?, catalogo: CatalogoLocal?, ultimos: Map<String, String> = emptyMap(), problemas: Map<String, String> = emptyMap()): Formulario {
            val base = Formulario(
                zona = ultimos["zona"].orEmpty(),
                ruta = ultimos["ruta"].orEmpty(),
                distritoLocal = ultimos["distritoLocal"].orEmpty(),
                distritoFederal = ultimos["distritoFederal"].orEmpty(),
            )
            if (f == null) return base
            val domicilio = f.domicilio.joinToString(", ")
            // Primero la que leyó el OCR junto a su etiqueta; si no, la única sección del catálogo que aparezca en el texto.
            val seccion = f.seccion?.toIntOrNull()
                ?: catalogo?.let { IneParser.seccionEnTexto(f.textoCrudo, it.secciones, listOfNotNull(f.anioRegistro, f.vigencia, f.emision)) }
            return base.copy(
                nombres = f.nombres.orEmpty(),
                apellidoPaterno = f.apellidoPaterno.orEmpty(),
                apellidoMaterno = f.apellidoMaterno.orEmpty(),
                claveElector = f.claveElector.orEmpty(),
                curp = f.curp.orEmpty(),
                sexo = f.sexo.orEmpty(),
                fechaNacimiento = f.fechaNacimiento.orEmpty(),
                domicilio = domicilio,
                // La INE la imprime con ceros a la izquierda (0165).
                seccion = seccion?.toString().orEmpty(),
                anioRegistro = f.anioRegistro.orEmpty(),
                vigencia = f.vigencia.orEmpty(),
                coloniaId = catalogo?.let { Sugerencias.colonia(domicilio, seccion, it)?.id },
                problemas = problemas,
            )
        }
    }
}

private fun fechaReal(iso: String): Boolean = try {
    val d = LocalDate.parse(iso)
    d.isBefore(LocalDate.now().plusDays(1)) && d.year >= 1900
} catch (e: DateTimeException) {
    false
}
