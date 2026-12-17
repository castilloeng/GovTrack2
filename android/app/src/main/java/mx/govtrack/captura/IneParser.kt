package mx.govtrack.captura

import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate

/** Datos leídos del frente de la credencial. Todo es texto del OCR; nada se da por bueno sin revisión. */
data class Frente(
    val apellidoPaterno: String?,
    val apellidoMaterno: String?,
    val nombres: String?,
    val domicilio: List<String>,
    val codigoPostal: String?,
    val curp: String?,
    /** Formato correcto, fecha real y dígito verificador que coincide. */
    val curpValida: Boolean,
    val claveElector: String?,
    val claveValida: Boolean,
    /** dd/MM/aaaa, sacada de la CURP (si es válida) o del texto. */
    val fechaNacimiento: String?,
    /** H o M. */
    val sexo: String?,
    val seccion: String?,
    val vigencia: String?,
    val emision: String?,
    val anioRegistro: String?,
    val textoCrudo: String,
)

/** Datos de la zona de lectura mecánica (MRZ) del reverso. */
data class Reverso(
    val mrz: List<String>,
    /** AAMMDD tal como viene en el MRZ. */
    val nacimiento: String?,
    val nacimientoOk: Boolean,
    /** M o F, como lo escribe el MRZ. */
    val sexo: String?,
    /** AAMMDD. */
    val vencimiento: String?,
    val vencimientoOk: Boolean,
    val apellidos: List<String>,
    val nombres: String?,
    val textoCrudo: String,
)

/** Una comprobación cruzada entre campos. `ok == null` significa que faltó un dato para compararla. */
data class Verificacion(val descripcion: String, val ok: Boolean?)

/**
 * Extrae los campos del INE a partir del texto que devuelve el OCR. No usa Android, así que se
 * prueba con pruebas unitarias normales.
 */
object IneParser {
    internal val CURP_RE = Regex("^[A-Z]{4}\\d{6}[HM][A-Z]{2}[B-DF-HJ-NP-TV-Z]{3}[A-Z0-9]\\d$")
    internal val CLAVE_RE = Regex("^[A-Z]{6}\\d{8}[HM]\\d{3}$")
    private const val ROLES_CURP = "LLLLDDDDDDSLLCCCAD"
    private const val ROLES_CLAVE = "LLLLLLDDDDDDDDSDDD"
    private const val DICCIONARIO_CURP = "0123456789ABCDEFGHIJKLMNÑOPQRSTUVWXYZ"

    // Confusiones típicas del OCR entre números y letras.
    private val DIGITO_A_LETRA = mapOf('0' to 'O', '1' to 'I', '2' to 'Z', '5' to 'S', '8' to 'B', '6' to 'G')
    private val LETRA_A_DIGITO = mapOf('O' to '0', 'Q' to '0', 'D' to '0', 'I' to '1', 'L' to '1', 'Z' to '2', 'S' to '5', 'B' to '8', 'G' to '6')

    private val STOP_NOMBRE = Regex(
        "^(DOMICILIO|FECHA|SEXO|CLAVE|CURP|ANO DE|ESTADO|SECCION|LOCALIDAD|EMISION|VIGENCIA|MUNICIPIO|" +
            "INSTITUTO|CREDENCIAL|MEXICO|ELECTOR|REGISTRO)",
    )
    private val STOP_DOMICILIO = Regex(
        "^(CLAVE|CURP|ANO DE|ESTADO|SECCION|LOCALIDAD|EMISION|VIGENCIA|MUNICIPIO|FECHA|SEXO|REGISTRO|NOMBRE)",
    )
    private val SOLO_LETRAS = Regex("^[A-Z .'-]{2,}$")

    // ---------------------------------------------------------------- frente

    fun parseFrente(raw: String): Frente {
        val lineas = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val plano = lineas.joinToString("\n") { fold(it) }

        val curp = buscar(lineas, ROLES_CURP, CURP_RE)
        val curpValida = curp != null && curpDigitoOk(curp) && fechaDeCurp(curp) != null
        val clave = buscar(lineas, ROLES_CLAVE, CLAVE_RE)

        val nombre = bloque(lineas, Regex("^NOMBRE\\b"), STOP_NOMBRE, 3) { SOLO_LETRAS.matches(it) }
        val (paterno, materno, nombres) = when (nombre.size) {
            0 -> Triple(null, null, null)
            1 -> Triple(null, null, nombre[0])
            2 -> Triple(nombre[0], null, nombre[1])
            else -> Triple(nombre[0], nombre[1], nombre.drop(2).joinToString(" "))
        }

        val domicilio = bloque(lineas, Regex("^DOMICILIO\\b"), STOP_DOMICILIO, 4) { it.length >= 3 }
        val cp = domicilio.firstNotNullOfOrNull { Regex("\\b(\\d{5})\\b").find(it)?.groupValues?.get(1) }

        val fechaTexto = Regex("(\\d{2})[/\\-. ](\\d{2})[/\\-. ]((?:19|20)\\d{2})").find(plano)
            ?.let { "${it.groupValues[1]}/${it.groupValues[2]}/${it.groupValues[3]}" }
        // La fecha de la CURP manda sobre la que se lea del texto del frente.
        val fecha = (if (curp != null) fechaDeCurp(curp) else null) ?: fechaTexto

        val sexoTexto = Regex("SEXO\\s*[:.]?\\s*([HM])\\b").find(plano)?.groupValues?.get(1)
        val sexo = (if (curp != null) curp[10].toString() else null) ?: sexoTexto ?: clave?.get(14)?.toString()

        return Frente(
            apellidoPaterno = paterno,
            apellidoMaterno = materno,
            nombres = nombres,
            domicilio = domicilio,
            codigoPostal = cp,
            curp = curp,
            curpValida = curpValida,
            claveElector = clave,
            claveValida = clave != null,
            fechaNacimiento = fecha,
            sexo = sexo,
            seccion = seccion(plano),
            vigencia = Regex("VIGENCIA\\s*[:.]?\\s*(\\d{4})").find(plano)?.groupValues?.get(1),
            emision = Regex("EMISION\\s*[:.]?\\s*(\\d{4})").find(plano)?.groupValues?.get(1),
            anioRegistro = Regex("ANO DE REGISTRO\\s*[:.]?\\s*(\\d{4})").find(plano)?.groupValues?.get(1),
            textoCrudo = raw,
        )
    }

    /**
     * Sección electoral. La INE la imprime con ceros a la izquierda (0165) y, según el modelo y el orden en que el
     * OCR entregue las líneas, puede venir: junto a su etiqueta ("SECCIÓN 0165"), separada de ella por otra etiqueta
     * ("SECCIÓN LOCALIDAD" y debajo "0165 0001") o dentro de la fila de claves "07 019 0165 0001"
     * (estado, municipio, sección, localidad).
     */
    private fun seccion(plano: String): String? =
        Regex("SECCION[^\\d]{0,30}(\\d{3,4})").find(plano)?.groupValues?.get(1)
            ?: Regex("\\b\\d{2}\\s+\\d{3}\\s+(\\d{3,4})\\s+\\d{4}\\b").find(plano)?.groupValues?.get(1)

    /**
     * Último recurso cuando no se encontró la etiqueta: un número de 3 o 4 dígitos del texto que sea una sección
     * del catálogo del municipio (sin contar los años). Solo se usa si es uno solo; si hay dudas, devuelve null.
     */
    fun seccionEnTexto(texto: String, secciones: List<Int>, excluir: List<String> = emptyList()): Int? {
        val candidatas = Regex("\\b\\d{3,4}\\b").findAll(fold(texto)).map { it.value }
            .filter { it !in excluir }
            .mapNotNull { it.toIntOrNull() }
            .filter { it in secciones }
            .distinct().toList()
        return candidatas.singleOrNull()
    }

    // --------------------------------------------------------------- reverso

    private val MRZ_LINEA2 = Regex("([0-9OIBSZ]{7})([MFH])([0-9OIBSZ]{7})MEX")

    fun parseReverso(raw: String): Reverso {
        val compactas = raw.lines().map { compactarMrz(it) }.filter { it.length >= 10 }

        val l1 = compactas.firstOrNull { it.contains("IDMEX") }?.let { it.substring(it.indexOf("IDMEX")) }

        var nacimiento: String? = null
        var nacimientoOk = false
        var sexo: String? = null
        var vencimiento: String? = null
        var vencimientoOk = false
        var l2: String? = null
        for (c in compactas) {
            val m = MRZ_LINEA2.find(c) ?: continue
            val g1 = aDigitos(m.groupValues[1])
            val g3 = aDigitos(m.groupValues[3])
            nacimiento = g1.substring(0, 6)
            nacimientoOk = mrzDigito(nacimiento) == g1[6].digitToInt()
            // El OCR a veces lee la M del MRZ como H (los dos son hombre en la CURP, pero el MRZ solo usa M y F).
            sexo = if (m.groupValues[2] == "H") "M" else m.groupValues[2]
            vencimiento = g3.substring(0, 6)
            vencimientoOk = mrzDigito(vencimiento) == g3[6].digitToInt()
            l2 = c
            break
        }

        val l3 = compactas.firstOrNull {
            it.contains("<<") && it.count { ch -> ch.isLetter() } >= 8 && !it.contains("IDMEX") && it != l2
        }
        var apellidos = emptyList<String>()
        var nombres: String? = null
        if (l3 != null) {
            val partes = l3.trim('<').split("<<").filter { it.isNotBlank() }
            apellidos = partes.getOrNull(0)?.split('<')?.filter { it.isNotBlank() } ?: emptyList()
            nombres = partes.getOrNull(1)?.split('<')?.filter { it.isNotBlank() }?.joinToString(" ")
        }

        return Reverso(
            mrz = listOfNotNull(l1, l2, l3),
            nacimiento = nacimiento,
            nacimientoOk = nacimientoOk,
            sexo = sexo,
            vencimiento = vencimiento,
            vencimientoOk = vencimientoOk,
            apellidos = apellidos,
            nombres = nombres,
            textoCrudo = raw,
        )
    }

    // --------------------------------------------------------- verificaciones

    fun verificar(f: Frente?, r: Reverso?): List<Verificacion> {
        val out = mutableListOf<Verificacion>()
        if (f != null) {
            out += Verificacion("CURP: formato, fecha y dígito verificador", if (f.curp == null) null else f.curpValida)
            out += Verificacion("Clave de elector: formato", if (f.claveElector == null) null else f.claveValida)
            out += Verificacion("Sección leída", if (f.seccion == null) null else true)
            if (f.curp != null && f.claveElector != null) {
                out += Verificacion("Fecha de la CURP = fecha de la clave de elector", f.curp.substring(4, 10) == f.claveElector.substring(6, 12))
                out += Verificacion("Sexo de la CURP = sexo de la clave de elector", f.curp[10] == f.claveElector[14])
            }
        }
        if (r != null) {
            out += Verificacion("MRZ: dígitos verificadores de las fechas", if (r.nacimiento == null) null else r.nacimientoOk && r.vencimientoOk)
        }
        if (f != null && r != null) {
            out += Verificacion(
                "Fecha de nacimiento: CURP = MRZ",
                if (f.curp == null || r.nacimiento == null) null else f.curp.substring(4, 10) == r.nacimiento,
            )
            out += Verificacion(
                "Sexo: CURP = MRZ",
                if (f.curp == null || r.sexo == null) null else (f.curp[10] == 'H') == (r.sexo == "M"),
            )
            out += Verificacion(
                "Apellido paterno: frente = MRZ",
                if (f.apellidoPaterno == null || r.apellidos.isEmpty()) null else fold(f.apellidoPaterno).replace(" ", "") == r.apellidos[0].replace(" ", ""),
            )
            out += Verificacion(
                "Nombre(s): frente = MRZ",
                if (f.nombres == null || r.nombres == null) null else fold(f.nombres).replace(" ", "") == r.nombres.replace(" ", ""),
            )
            out += Verificacion(
                "Vigencia: frente = MRZ",
                if (f.vigencia == null || r.vencimiento == null) null else f.vigencia.takeLast(2) == r.vencimiento.take(2),
            )
        }
        return out
    }

    // ------------------------------------------------------------- utilidades

    /** Mayúsculas y sin acentos (la Ñ queda como N): solo para comparar y buscar etiquetas. */
    internal fun fold(s: String): String =
        Normalizer.normalize(s.uppercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private fun compactar(s: String): String = fold(s).filter { it in 'A'..'Z' || it in '0'..'9' }

    private fun compactarMrz(s: String): String =
        fold(s)
            .map { if (it in "«‹〈《([{") '<' else it }
            .filter { it in 'A'..'Z' || it in '0'..'9' || it == '<' }
            .joinToString("")

    private fun aDigitos(s: String): String = s.map { LETRA_A_DIGITO[it] ?: it }.joinToString("")

    /** Primero busca una coincidencia exacta; si no hay, la busca corrigiendo hasta 3 confusiones letra/número. */
    private fun buscar(lineas: List<String>, roles: String, regex: Regex): String? {
        val compactas = lineas.map { compactar(it) }
        for (c in compactas) {
            for (i in 0..(c.length - 18)) {
                val w = c.substring(i, i + 18)
                if (regex.matches(w)) return w
            }
        }
        var mejor: Pair<String, Int>? = null
        for (c in compactas) {
            for (i in 0..(c.length - 18)) {
                val (s, n) = corregir(c.substring(i, i + 18), roles) ?: continue
                if (n <= 3 && regex.matches(s) && (mejor == null || n < mejor.second)) mejor = s to n
            }
        }
        return mejor?.first
    }

    private fun corregir(w: String, roles: String): Pair<String, Int>? {
        val sb = StringBuilder()
        var n = 0
        for (i in w.indices) {
            val c = w[i]
            when (roles[i]) {
                'L', 'C' -> if (c.isLetter()) sb.append(c) else sb.append(DIGITO_A_LETRA[c] ?: return null).also { n++ }
                'D' -> if (c.isDigit()) sb.append(c) else sb.append(LETRA_A_DIGITO[c] ?: return null).also { n++ }
                'S' -> if (c == 'H' || c == 'M') sb.append(c) else return null
                else -> sb.append(c)
            }
        }
        return sb.toString() to n
    }

    internal fun curpDigitoOk(curp: String): Boolean {
        if (curp.length != 18) return false
        var t = 0
        for (i in 0 until 17) {
            val v = DICCIONARIO_CURP.indexOf(curp[i])
            if (v < 0) return false
            t += v * (18 - i)
        }
        return (10 - t % 10) % 10 == curp[17].digitToInt()
    }

    /**
     * dd/MM/aaaa. El siglo se decide por la edad: un votante tiene entre 18 y 110 años, y de los dos siglos posibles
     * solo uno cumple (así un 1974 no se vuelve 2074 si el OCR confunde el carácter 17 de la CURP). Si ninguno
     * cumple, se usa ese carácter: número = 19xx, letra = 20xx.
     */
    internal fun fechaDeCurp(curp: String, hoy: LocalDate = LocalDate.now()): String? {
        val yy = curp.substring(4, 6).toIntOrNull() ?: return null
        val mm = curp.substring(6, 8).toIntOrNull() ?: return null
        val dd = curp.substring(8, 10).toIntOrNull() ?: return null
        fun fecha(anio: Int) = try { LocalDate.of(anio, mm, dd) } catch (e: DateTimeException) { null }
        val plausibles = listOf(1900 + yy, 2000 + yy).mapNotNull { fecha(it) }
            .filter { java.time.Period.between(it, hoy).years in 18..110 }
        val d = plausibles.singleOrNull() ?: fecha((if (curp[16].isDigit()) 1900 else 2000) + yy) ?: return null
        return "%02d/%02d/%04d".format(d.dayOfMonth, d.monthValue, d.year)
    }

    /** Dígito verificador de la zona MRZ (pesos 7-3-1). */
    internal fun mrzDigito(s: String): Int {
        val pesos = intArrayOf(7, 3, 1)
        var t = 0
        s.forEachIndexed { i, c ->
            val v = when (c) {
                in '0'..'9' -> c - '0'
                in 'A'..'Z' -> c - 'A' + 10
                else -> 0
            }
            t += v * pesos[i % 3]
        }
        return t % 10
    }

    /**
     * Líneas que siguen a una etiqueta (por ejemplo NOMBRE) hasta la siguiente etiqueta.
     * Devuelve el texto original en mayúsculas; `valido` se evalúa sobre la línea sin acentos.
     */
    private fun bloque(
        lineas: List<String>,
        etiqueta: Regex,
        stop: Regex,
        max: Int,
        valido: (String) -> Boolean,
    ): List<String> {
        val plegadas = lineas.map { fold(it) }
        val i = plegadas.indexOfFirst { etiqueta.containsMatchIn(it) }
        if (i < 0) return emptyList()
        val out = mutableListOf<String>()
        val resto = plegadas[i].replace(etiqueta, "").trim()
        if (resto.isNotEmpty() && !stop.containsMatchIn(resto) && valido(resto)) {
            out += lineas[i].uppercase().replace(Regex("^\\s*\\p{L}+\\s*"), "").trim()
        }
        for (j in i + 1 until lineas.size) {
            if (out.size >= max) break
            if (stop.containsMatchIn(plegadas[j])) break
            if (valido(plegadas[j])) out += lineas[j].uppercase().trim()
        }
        return out
    }
}
