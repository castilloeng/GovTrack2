package mx.govtrack.captura

import java.time.LocalDate

/** Frente ya conciliado con el reverso, y qué se tomó del reverso (para mostrarlo en el diagnóstico). */
data class Conciliado(
    val frente: Frente,
    val notas: List<String>,
    /** Campo → motivo, cuando algo no se leyó bien o frente y reverso se contradicen: hay que repetir las fotos. */
    val problemas: Map<String, String> = emptyMap(),
)

/**
 * Varios datos salen dos veces en la credencial: en el frente (fondo con dibujo, holograma, brillos) y en la zona MRZ
 * del reverso (letra para máquinas, con dígitos verificadores en las fechas). Aquí se usa el reverso para completar y
 * corregir lo que el OCR leyó mal en el frente. Reglas:
 *  · el reverso solo manda donde tiene dígito verificador válido (fecha de nacimiento y vigencia);
 *  · el sexo y los nombres no tienen dígito: solo completan lo que falta o corrigen hasta 2 letras sueltas;
 *  · si el frente y el reverso se contradicen y los dos son confiables, no se cambia nada y se avisa en las notas.
 * No usa Android: se prueba con pruebas unitarias normales.
 */
object Conciliacion {
    private const val ANIOS_MINIMO_VOTANTE = 18

    fun conciliar(f: Frente, r: Reverso?, hoy: LocalDate = LocalDate.now()): Conciliado {
        if (r == null) return Conciliado(f, emptyList(), problemasDe(f, null, hoy))
        val notas = mutableListOf<String>()
        var x = f

        // ---- Fecha de nacimiento (el MRZ trae dígito verificador).
        val nacMrz = if (r.nacimiento != null && r.nacimientoOk) fechaMrz(r.nacimiento, x.curp, hoy) else null
        if (nacMrz != null) {
            val mrzAaMmDd = r.nacimiento!!
            if (x.curp != null && !x.curpValida && x.curp.substring(4, 10) != mrzAaMmDd) {
                // La CURP no pasó su dígito verificador y su fecha no coincide con el reverso: se prueba corregirla.
                val arreglada = x.curp.substring(0, 4) + mrzAaMmDd + x.curp.substring(10)
                if (IneParser.curpDigitoOk(arreglada) && IneParser.fechaDeCurp(arreglada) != null) {
                    x = x.copy(curp = arreglada, curpValida = true, fechaNacimiento = IneParser.fechaDeCurp(arreglada))
                    notas += "CURP corregida con la fecha de nacimiento del reverso."
                }
            }
            val fechaCurp = x.curp?.let { IneParser.fechaDeCurp(it) }
            if (fechaCurp != null) {
                // La fecha de la CURP manda: si el frente o el reverso dicen otra, se usa la de la CURP.
                if (x.fechaNacimiento != fechaCurp) notas += "Fecha de nacimiento tomada de la CURP (el frente decía ${x.fechaNacimiento})."
                x = x.copy(fechaNacimiento = fechaCurp)
                if (nacMrz != fechaCurp) notas += "La fecha del reverso no coincide con la CURP: se usó la de la CURP."
            } else if (x.fechaNacimiento == null) {
                x = x.copy(fechaNacimiento = nacMrz)
                notas += "Fecha de nacimiento tomada del reverso."
            } else if (x.fechaNacimiento != nacMrz) {
                if (x.curpValida) {
                    notas += "La fecha de nacimiento del frente (CURP) y la del reverso no coinciden: revisa las fotos."
                } else {
                    x = x.copy(fechaNacimiento = nacMrz)
                    notas += "Fecha de nacimiento corregida con el reverso."
                }
            }
        }

        // ---- Sexo (MRZ: M = hombre, F = mujer; sin dígito verificador, solo completa).
        val sexoMrz = when (r.sexo) { "M" -> "H"; "F" -> "M"; else -> null }
        if (sexoMrz != null) {
            if (x.sexo == null) {
                x = x.copy(sexo = sexoMrz)
                notas += "Sexo tomado del reverso."
            } else if (x.sexo != sexoMrz) {
                notas += "El sexo del frente y el del reverso no coinciden: revisa las fotos."
            }
        }

        // ---- Vigencia (año de vencimiento del MRZ, con dígito verificador).
        if (r.vencimiento != null && r.vencimientoOk) {
            val anio = (2000 + r.vencimiento.take(2).toInt()).toString()
            if (x.vigencia == null) {
                x = x.copy(vigencia = anio)
                notas += "Vigencia tomada del reverso."
            } else if (x.vigencia != anio) {
                x = x.copy(vigencia = anio)
                notas += "Vigencia corregida con el reverso (el frente decía ${f.vigencia})."
            }
        }

        // ---- Apellidos y nombre.
        if (r.apellidos.isNotEmpty()) x = conciliarApellidos(x, r.apellidos, notas)
        if (r.nombres != null) {
            val actual = x.nombres
            if (actual == null) {
                x = x.copy(nombres = r.nombres)
                notas += "Nombre(s) tomados del reverso (sin acentos)."
            } else {
                corregirLetras(listOf(actual), r.nombres.replace(" ", ""), truncable = true)?.let {
                    x = x.copy(nombres = it[0])
                    notas += "Nombre(s) corregidos con el reverso."
                }
            }
        }
        return Conciliado(x, notas, problemasDe(x, r, hoy))
    }

    /**
     * Qué campos no son confiables después de conciliar: la CURP sin dígito verificador válido, la clave de elector
     * que no cuadra con la CURP, el reverso cuya zona MRZ no se leyó con sus dígitos verificadores, y lo que el
     * frente y el reverso dicen distinto. Con alguno de estos, el formulario pide repetir las fotos.
     */
    internal fun problemasDe(f: Frente, r: Reverso?, hoy: LocalDate): Map<String, String> {
        val p = linkedMapOf<String, String>()
        if (f.curp != null && !f.curpValida) p["curp"] = "La CURP no pasó su dígito verificador"
        if (f.curp != null && f.claveElector != null &&
            (f.curp.substring(4, 10) != f.claveElector.substring(6, 12) || f.curp[10] != f.claveElector[14])
        ) p["claveElector"] = "La clave de elector no coincide con la CURP"
        if (r == null) return p

        val mrzLeido = r.nacimiento != null && r.nacimientoOk && r.vencimiento != null && r.vencimientoOk
        if (!mrzLeido) {
            p["reverso"] = "No se leyeron bien las líneas con < < < del reverso"
            return p
        }
        val nacMrz = fechaMrz(r.nacimiento!!, f.curp, hoy)
        val fechaCurp = f.curp?.let { IneParser.fechaDeCurp(it) }
        if (fechaCurp == null && f.fechaNacimiento != null && nacMrz != null && f.fechaNacimiento != nacMrz) p["fechaNacimiento"] = "No coincide con el reverso"
        val sexoMrz = when (r.sexo) { "M" -> "H"; "F" -> "M"; else -> null }
        if (f.sexo != null && sexoMrz != null && f.sexo != sexoMrz) p["sexo"] = "No coincide con el reverso"
        if (r.apellidos.isNotEmpty() && listOfNotNull(f.apellidoPaterno, f.apellidoMaterno).isNotEmpty() &&
            compacto(listOfNotNull(f.apellidoPaterno, f.apellidoMaterno).joinToString("")) != compacto(r.apellidos.joinToString(""))
        ) p["apellidoPaterno"] = "Los apellidos no coinciden con el reverso"
        if (r.nombres != null && f.nombres != null) {
            val a = compacto(f.nombres)
            val b = compacto(r.nombres)
            // El MRZ corta a 30 caracteres: si el del reverso es más corto, basta con que sea el inicio.
            if (a != b && !(b.length < a.length && a.startsWith(b))) p["nombres"] = "El nombre no coincide con el reverso"
        }
        return p
    }

    private fun compacto(s: String) = IneParser.fold(s).filter { it.isLetterOrDigit() }

    private fun conciliarApellidos(f: Frente, mrz: List<String>, notas: MutableList<String>): Frente {
        var x = f
        val referencia = mrz.joinToString("")
        val partes = listOfNotNull(x.apellidoPaterno, x.apellidoMaterno)
        if (partes.isEmpty()) {
            // Sin apellidos en el frente: solo se completan si el reverso trae uno o dos (sin ambigüedad).
            if (mrz.size <= 2) {
                x = x.copy(apellidoPaterno = mrz[0], apellidoMaterno = mrz.getOrNull(1))
                notas += "Apellidos tomados del reverso (sin acentos)."
            }
            return x
        }
        corregirLetras(partes, referencia, truncable = false)?.let { corregidos ->
            x = if (x.apellidoPaterno != null && x.apellidoMaterno != null) {
                x.copy(apellidoPaterno = corregidos[0], apellidoMaterno = corregidos[1])
            } else x.copy(apellidoPaterno = corregidos[0])
            notas += "Apellidos corregidos con el reverso."
        }
        return x
    }

    /**
     * Compara las letras de [partes] (con sus espacios y acentos) con [referencia] (sin acentos ni espacios). Si
     * difieren en 1 o 2 letras sueltas, devuelve las partes con esas letras cambiadas por las de la referencia; si
     * coinciden o difieren demasiado, null. Con [truncable] la referencia puede ser más corta (el MRZ corta a 30).
     */
    internal fun corregirLetras(partes: List<String>, referencia: String, truncable: Boolean): List<String>? {
        val letras = partes.flatMap { p -> p.filter { it != ' ' }.toList() }
        val n = if (letras.size == referencia.length) letras.size
        else if (truncable && referencia.length in 1 until letras.size) referencia.length
        else return null
        val originalPlano = letras.take(n).joinToString("") { IneParser.fold(it.toString()) }
        if (originalPlano.length != n) return null // algún carácter cambió de largo al quitar acentos
        val distintas = (0 until n).filter { originalPlano[it] != referencia[it] }
        if (distintas.isEmpty() || distintas.size > 2 || distintas.size * 5 > n) return null
        val arregladas = letras.toMutableList()
        for (i in distintas) arregladas[i] = referencia[i]
        var k = 0
        return partes.map { p ->
            buildString {
                for (c in p) if (c == ' ') append(c) else append(arregladas[k++])
            }
        }
    }

    /** AAMMDD del MRZ → dd/MM/aaaa. El siglo sale de la CURP si la hay (dígito = 19xx, letra = 20xx). */
    private fun fechaMrz(aammdd: String, curp: String?, hoy: LocalDate): String? {
        val yy = aammdd.substring(0, 2).toIntOrNull() ?: return null
        val mm = aammdd.substring(2, 4).toIntOrNull() ?: return null
        val dd = aammdd.substring(4, 6).toIntOrNull() ?: return null
        val siglo = when {
            curp != null && curp.length == 18 && IneParser.fechaDeCurp(curp, hoy) != null ->
                IneParser.fechaDeCurp(curp, hoy)!!.takeLast(4).toInt() - yy
            // Sin CURP: quien tiene credencial ya es mayor de edad, así que un año reciente es de 19xx.
            2000 + yy > hoy.year - ANIOS_MINIMO_VOTANTE -> 1900
            else -> 2000
        }
        return try {
            val d = LocalDate.of(siglo + yy, mm, dd)
            "%02d/%02d/%04d".format(d.dayOfMonth, d.monthValue, d.year)
        } catch (e: java.time.DateTimeException) {
            null
        }
    }
}
