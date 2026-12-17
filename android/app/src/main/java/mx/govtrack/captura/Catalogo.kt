package mx.govtrack.captura

import org.json.JSONObject

data class ColoniaCat(val id: Int, val nombre: String, val cp: String?, val secciones: List<Int>)
data class CasillaCat(val id: Int, val seccion: Int, val tipo: String)

/** Catálogo del municipio que la app guarda para capturar sin conexión (`GET /api/movil/municipios/:mid/catalogo`). */
class CatalogoLocal(val secciones: List<Int>, val colonias: List<ColoniaCat>, val casillas: List<CasillaCat>) {
    fun existeSeccion(numero: Int?) = numero != null && numero in secciones

    /** Colonias de esa sección; si la sección no está en el catálogo (o no tiene colonias), todas. */
    fun coloniasDe(seccion: Int?): List<ColoniaCat> {
        if (!existeSeccion(seccion)) return colonias
        return colonias.filter { seccion in it.secciones }.ifEmpty { colonias }
    }

    /** Casillas de esa sección (vacío si no está en el catálogo). */
    fun casillasDe(seccion: Int?): List<CasillaCat> = if (seccion == null) emptyList() else casillas.filter { it.seccion == seccion }

    fun colonia(id: Int?) = colonias.firstOrNull { it.id == id }

    companion object {
        fun desde(json: JSONObject): CatalogoLocal {
            val s = json.getJSONArray("secciones")
            val c = json.getJSONArray("colonias")
            val k = json.getJSONArray("casillas")
            return CatalogoLocal(
                secciones = List(s.length()) { s.getJSONObject(it).getInt("numero") },
                colonias = List(c.length()) {
                    val o = c.getJSONObject(it)
                    val ss = o.getJSONArray("secciones")
                    ColoniaCat(o.getInt("id"), o.getString("nombre"), o.optString("cp").ifBlank { null }, List(ss.length()) { i -> ss.getInt(i) })
                },
                casillas = List(k.length()) {
                    val o = k.getJSONObject(it)
                    CasillaCat(o.getInt("id"), o.getInt("seccion"), o.getString("tipo"))
                },
            )
        }
    }
}

/** Ayudas para prellenar el formulario. */
object Sugerencias {
    // Abreviaturas con que la INE escribe el tipo de asentamiento ("BARR GUADALUPE", "COL CENTRO", "EJ BENITO JUAREZ").
    private val TIPOS = setOf("BARR", "BARRIO", "COL", "COLONIA", "FRACC", "FRACCIONAMIENTO", "EJ", "EJIDO", "CANT", "CANTON", "LOC", "LOCALIDAD", "FRAC")

    private fun palabras(s: String): List<String> =
        IneParser.fold(s).replace(Regex("[^A-Z0-9 ]"), " ").split(' ').filter { it.isNotEmpty() }

    /**
     * Colonia del catálogo cuyo nombre aparece completo, como palabras, en el domicilio de la INE.
     * Se prefieren las colonias de la sección y, entre varias, la de nombre más largo. Devuelve null si no hay ninguna.
     */
    fun colonia(domicilio: String, seccion: Int?, catalogo: CatalogoLocal): ColoniaCat? {
        val texto = palabras(domicilio).filter { it !in TIPOS }
        if (texto.isEmpty()) return null
        fun aparece(c: ColoniaCat): Boolean {
            val nombre = palabras(c.nombre).filter { it !in TIPOS }
            if (nombre.isEmpty()) return false
            return (0..texto.size - nombre.size).any { i -> texto.subList(i, i + nombre.size) == nombre }
        }
        val enSeccion = catalogo.coloniasDe(seccion)
        return enSeccion.filter(::aparece).maxByOrNull { palabras(it.nombre).joinToString("").length }
            ?: catalogo.colonias.filter(::aparece).maxByOrNull { palabras(it.nombre).joinToString("").length }
    }
}
