package mx.govtrack.captura

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Imágenes sintéticas: solo prueban que cada heurística se activa donde debe y no en una foto "normal". */
class AutenticidadTest {
    private val w = 400
    private val h = 250

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Fondo pastel con degradado y algo de ruido, como el frente de una INE. */
    private fun credencialColor(): IntArray {
        val rnd = Random(1)
        return IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            rgb(200 + x / 10 + rnd.nextInt(-6, 6), 170 + y / 8 + rnd.nextInt(-6, 6), 190 + rnd.nextInt(-6, 6))
        }
    }

    @Test
    fun unaFotoAColoresNoSeMarca() {
        val r = Autenticidad.analizar(credencialColor(), w, h, frente = true)
        assertFalse(r.resumen(), r.sospechosa)
    }

    @Test
    fun unaFotocopiaEnGrisesSeMarca() {
        val gris = credencialColor().map { val g = (((it shr 16) and 0xFF) + ((it shr 8) and 0xFF) + (it and 0xFF)) / 3; rgb(g, g, g) }.toIntArray()
        val r = Autenticidad.analizar(gris, w, h, frente = true)
        assertTrue(r.motivos.contains(Autenticidad.MOTIVO_BYN))
        // El reverso es casi blanco por naturaleza: no se mide el color.
        assertFalse(Autenticidad.analizar(gris, w, h, frente = false).motivos.contains(Autenticidad.MOTIVO_BYN))
    }

    @Test
    fun unaTramaRegularSeMarca() {
        val base = credencialColor()
        val trama = IntArray(w * h) { i ->
            val x = i % w
            val v = (20 * sin(2 * PI * x / 6.0)).toInt()
            val p = base[i]
            rgb(((p shr 16) and 0xFF) + v, ((p shr 8) and 0xFF) + v, (p and 0xFF) + v)
        }
        val r = Autenticidad.analizar(trama, w, h, frente = true)
        assertTrue(r.resumen(), r.motivos.contains(Autenticidad.MOTIVO_TRAMA))
    }

    @Test
    fun unReflejoSoloAvisaPeroNoEsSospecha() {
        val base = credencialColor()
        val brillo = IntArray(w * h) { i -> if (i % w < w / 3) rgb(255, 255, 255) else base[i] }
        val r = Autenticidad.analizar(brillo, w, h, frente = true)
        assertTrue(r.motivos.contains(Autenticidad.MOTIVO_REFLEJO))
        assertFalse(r.sospechosa)
    }
}
