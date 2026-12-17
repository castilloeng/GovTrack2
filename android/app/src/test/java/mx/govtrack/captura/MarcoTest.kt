package mx.govtrack.captura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarcoTest {
    private fun relacion(f: Fraccion, ancho: Float, alto: Float) = ((f.der - f.izq) * ancho) / ((f.abajo - f.arriba) * alto)

    @Test
    fun enVerticalElMarcoOcupaCasiTodoElAnchoYTieneFormaDeCredencial() {
        val f = Marco.fracciones(1080f, 2400f)
        assertEquals(0.88f, f.der - f.izq, 0.001f)
        assertEquals(Marco.RELACION, relacion(f, 1080f, 2400f), 0.01f)
    }

    @Test
    fun elMarcoEstaCentradoEnHorizontalYNoSeSaleDeLaVista() {
        for ((w, h) in listOf(1080f to 2400f, 720f to 1640f, 1600f to 720f, 1000f to 1000f)) {
            val f = Marco.fracciones(w, h)
            assertEquals("centrado en $w x $h", 0.5f, (f.izq + f.der) / 2f, 0.001f)
            assertTrue(f.izq >= 0f && f.arriba >= 0f && f.der <= 1f && f.abajo <= 1f)
            assertEquals(Marco.RELACION, relacion(f, w, h), 0.01f)
        }
    }

    @Test
    fun enUnaVistaAnchaSeLimitaPorElAlto() {
        val f = Marco.fracciones(2400f, 1080f)
        assertEquals(0.6f, f.abajo - f.arriba, 0.001f)
    }

    @Test
    fun elMargenAgrandaElMarcoSinSalirseDeLaImagen() {
        val f = Marco.fracciones(1080f, 2400f)
        val m = Marco.conMargen(f)
        assertTrue(m.izq < f.izq && m.der > f.der && m.arriba < f.arriba && m.abajo > f.abajo)
        val casiTodo = Marco.conMargen(Fraccion(0.01f, 0.01f, 0.99f, 0.99f), 0.5f)
        assertEquals(0f, casiTodo.izq, 0f)
        assertEquals(1f, casiTodo.der, 0f)
    }

    @Test
    fun recortaEnPixeles() {
        val r = Marco.recorte(Fraccion(0.1f, 0.2f, 0.9f, 0.6f), 1000, 2000)
        assertEquals(listOf(100, 400, 800, 800), r.toList())
    }

    @Test
    fun elRecorteSiempreTienePixelesYCabeEnLaImagen() {
        val r = Marco.recorte(Fraccion(-0.5f, -0.5f, 1.5f, 1.5f), 300, 400)
        assertEquals(listOf(0, 0, 300, 400), r.toList())
        val diminuto = Marco.recorte(Fraccion(0.5f, 0.5f, 0.5f, 0.5f), 300, 400)
        assertTrue(diminuto[2] >= 1 && diminuto[3] >= 1)
    }
}
