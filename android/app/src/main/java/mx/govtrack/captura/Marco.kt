package mx.govtrack.captura

/** Un rectángulo como fracción (0 a 1) del área que muestra la cámara. */
data class Fraccion(val izq: Float, val arriba: Float, val der: Float, val abajo: Float)

/**
 * Marco con la forma de una credencial (85.6 x 54 mm) que se dibuja sobre la cámara. La foto se recorta a este
 * mismo marco, así que lo que se lee y se guarda es solo la credencial. No usa Android: se prueba con pruebas normales.
 */
object Marco {
    /** ancho / alto de una credencial. */
    const val RELACION = 85.6f / 54f

    private const val ANCHO_MAXIMO = 0.88f // del ancho de la vista
    private const val ALTO_MAXIMO = 0.6f // del alto de la vista
    private const val CENTRO_VERTICAL = 0.5f // al centro de la pantalla: entre los textos de arriba y los botones de abajo

    /** Marco centrado para una vista de [ancho] x [alto] (en vertical ocupa casi todo el ancho). */
    fun fracciones(ancho: Float, alto: Float): Fraccion {
        var w = ancho * ANCHO_MAXIMO
        var h = w / RELACION
        if (h > alto * ALTO_MAXIMO) {
            h = alto * ALTO_MAXIMO
            w = h * RELACION
        }
        val medioAncho = w / ancho / 2f
        val medioAlto = h / alto / 2f
        return Fraccion(0.5f - medioAncho, CENTRO_VERTICAL - medioAlto, 0.5f + medioAncho, CENTRO_VERTICAL + medioAlto)
    }

    /** Agranda el marco un [margen] de su propio tamaño por cada lado (sin salirse de la imagen): tolera un encuadre algo flojo. */
    fun conMargen(f: Fraccion, margen: Float = 0.02f): Fraccion {
        val dx = (f.der - f.izq) * margen
        val dy = (f.abajo - f.arriba) * margen
        return Fraccion((f.izq - dx).coerceAtLeast(0f), (f.arriba - dy).coerceAtLeast(0f), (f.der + dx).coerceAtMost(1f), (f.abajo + dy).coerceAtMost(1f))
    }

    /** Recorte en píxeles (x, y, ancho, alto) de una imagen de [ancho] x [alto]. */
    fun recorte(f: Fraccion, ancho: Int, alto: Int): IntArray {
        val x = (f.izq * ancho).toInt().coerceIn(0, ancho - 1)
        val y = (f.arriba * alto).toInt().coerceIn(0, alto - 1)
        val r = (f.der * ancho).toInt().coerceIn(x + 1, ancho)
        val b = (f.abajo * alto).toInt().coerceIn(y + 1, alto)
        return intArrayOf(x, y, r - x, b - y)
    }
}
