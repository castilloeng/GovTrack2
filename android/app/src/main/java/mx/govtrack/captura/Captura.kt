package mx.govtrack.captura

/** Utilidades de formato para lo que se lee de la INE. No usa Android. */
object Captura {
    /** "NOMBRES APELLIDO-PATERNO APELLIDO-MATERNO", como en la lista del prototipo. */
    fun nombreCompleto(f: Frente): String =
        listOfNotNull(f.nombres, f.apellidoPaterno, f.apellidoMaterno).joinToString(" ").trim()

    /** dd/MM/aaaa → aaaa-MM-dd (null si no tiene ese formato). */
    fun fechaIso(dmy: String?): String? {
        val m = dmy?.let { Regex("^(\\d{2})/(\\d{2})/(\\d{4})$").find(it) } ?: return null
        return "${m.groupValues[3]}-${m.groupValues[2]}-${m.groupValues[1]}"
    }
}
