package mx.govtrack.captura

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Heurísticas para avisar cuando la foto parece una copia (fotocopia, impresión o pantalla) y no la credencial real.
 * No es una prueba de autenticidad: una impresión a color de buena calidad puede pasar. Solo **avisa**, nunca bloquea.
 * El análisis sobre los pixeles (`analizar`) no usa Android y se prueba con pruebas unitarias.
 */
object Autenticidad {
    /** Saturación media por debajo de la cual el frente se considera casi en blanco y negro (fotocopia). */
    const val SATURACION_MINIMA = 0.07

    /**
     * Prominencia del pico de periodicidad a partir de la cual se sospecha trama de pantalla o impresión. Una INE real
     * ya da 0.19 a 0.22 (el guilloché y el microtexto son periódicos), así que el umbral queda muy por encima: solo
     * una trama fuerte, como el moiré de una pantalla, lo rebasa.
     */
    const val PERIODICIDAD_MAXIMA = 0.40

    /** Fracción de pixeles quemados (casi blancos) a partir de la cual hay un reflejo fuerte. */
    const val REFLEJO_MAXIMO = 0.10

    private const val ANCHO_ANALISIS = 800

    data class Resultado(
        val saturacion: Double,
        val periodicidad: Double,
        val reflejo: Double,
        val motivos: List<String>,
    ) {
        /** true si conviene avisar al líder (los reflejos solos no cuentan: se resuelven repitiendo la foto). */
        val sospechosa: Boolean get() = motivos.any { it != MOTIVO_REFLEJO }
        fun resumen(): String = "saturación %.3f · periodicidad %.3f · reflejo %.3f".format(saturacion, periodicidad, reflejo)
    }

    const val MOTIVO_BYN = "Parece una fotocopia en blanco y negro."
    const val MOTIVO_TRAMA = "Se nota una trama como de pantalla o impresión."
    const val MOTIVO_REFLEJO = "Hay un reflejo fuerte: repite la foto sin brillos."

    /** Reduce la foto y la analiza. `frente`: el frente de la INE es a color; el reverso es casi blanco y no se mide. */
    fun desdeBitmap(bmp: Bitmap, frente: Boolean): Resultado {
        val e = ANCHO_ANALISIS.toFloat() / bmp.width
        val w = if (e < 1f) ANCHO_ANALISIS else bmp.width
        val h = if (e < 1f) (bmp.height * e).toInt().coerceAtLeast(1) else bmp.height
        val chico = if (e < 1f) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
        val px = IntArray(w * h)
        chico.getPixels(px, 0, w, 0, 0, w, h)
        if (chico !== bmp) chico.recycle()
        return analizar(px, w, h, frente)
    }

    fun analizar(px: IntArray, ancho: Int, alto: Int, frente: Boolean): Resultado {
        // Luminancia (0..255) y saturación media (HSV) de los pixeles que no son casi negros.
        val lum = FloatArray(px.size)
        var sat = 0.0
        var nSat = 0
        var quemados = 0
        for (i in px.indices) {
            val r = (px[i] shr 16) and 0xFF
            val g = (px[i] shr 8) and 0xFF
            val b = px[i] and 0xFF
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            if (mx > 40) { sat += (mx - mn).toDouble() / mx; nSat++ }
            val l = 0.299f * r + 0.587f * g + 0.114f * b
            lum[i] = l
            if (l > 245f) quemados++
        }
        val saturacion = if (nSat > 0) sat / nSat else 0.0
        val reflejo = if (px.isNotEmpty()) quemados.toDouble() / px.size else 0.0
        val periodicidad = max(periodicidadEn(lum, ancho, alto, horizontal = true), periodicidadEn(lum, ancho, alto, horizontal = false))

        val motivos = buildList {
            if (frente && saturacion < SATURACION_MINIMA) add(MOTIVO_BYN)
            if (periodicidad > PERIODICIDAD_MAXIMA) add(MOTIVO_TRAMA)
            if (reflejo > REFLEJO_MAXIMO) add(MOTIVO_REFLEJO)
        }
        return Resultado(saturacion, periodicidad, reflejo, motivos)
    }

    /**
     * Busca un patrón que se repite a un periodo fijo de 3 a 16 pixeles (pixeles de una pantalla, puntos de una
     * impresión): la autocorrelación de los cambios de brillo tiene un pico claro en ese periodo, que se mide contra
     * sus vecinos. El texto y las imágenes normales decaen sin picos marcados.
     */
    private fun periodicidadEn(lum: FloatArray, ancho: Int, alto: Int, horizontal: Boolean): Double {
        val largo = if (horizontal) ancho else alto
        val lineas = if (horizontal) alto else ancho
        if (largo < 64 || lineas < 8) return 0.0
        val maxLag = 18
        val acum = DoubleArray(maxLag + 1)
        val paso = max(1, lineas / 60)
        var usadas = 0
        val d = FloatArray(largo - 1)
        var l = lineas / 8 // se evitan los bordes, donde está el fondo del marco
        while (l < lineas - lineas / 8) {
            for (i in 0 until largo - 1) {
                val a = if (horizontal) lum[l * ancho + i] else lum[i * ancho + l]
                val b = if (horizontal) lum[l * ancho + i + 1] else lum[(i + 1) * ancho + l]
                d[i] = b - a
            }
            val c0 = d.fold(0.0) { s, v -> s + v * v }
            if (c0 > 1.0) {
                for (k in 1..maxLag) {
                    var s = 0.0
                    for (i in 0 until d.size - k) s += d[i] * d[i + k]
                    acum[k] += s / c0
                }
                usadas++
            }
            l += paso
        }
        if (usadas == 0) return 0.0
        val r = DoubleArray(maxLag + 1) { acum[it] / usadas }
        var mejor = 0.0
        for (k in 4..maxLag - 2) {
            val prominencia = r[k] - (r[k - 2] + r[k + 2]) / 2.0
            if (r[k] > r[k - 1] && r[k] > r[k + 1] && prominencia > mejor) mejor = prominencia
        }
        return abs(mejor)
    }
}
