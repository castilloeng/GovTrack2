package mx.govtrack.captura

/**
 * Cuándo la credencial "está lista" para la foto automática. La cámara pasa cuadros en vivo por el OCR y, si el
 * texto leído cumple esto varias veces seguidas, dispara sola. Si el OCR logra leer el dato clave, es porque la
 * credencial está enfocada, completa dentro del marco y sin un reflejo que la tape.
 * No usa Android: se prueba con pruebas unitarias normales.
 */
object Deteccion {
    /** Cuadros buenos seguidos que se piden antes de disparar (con ~0.4 s entre cuadros, unos 0.8 s quieta). */
    const val CUADROS_SEGUIDOS = 2

    /** Frente: la CURP se leyó completa y su dígito verificador coincide (o hay CURP y clave de elector con formato). */
    fun frenteListo(texto: String): Boolean {
        val f = IneParser.parseFrente(texto)
        return f.curpValida || (f.curp != null && f.claveElector != null)
    }

    /** Reverso: se leyeron las líneas de la zona MRZ y los dígitos verificadores de sus fechas coinciden. */
    fun reversoListo(texto: String): Boolean {
        val r = IneParser.parseReverso(texto)
        return r.mrz.size >= 2 && (r.nacimientoOk || r.vencimientoOk)
    }
}
