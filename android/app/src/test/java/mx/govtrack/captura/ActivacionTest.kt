package mx.govtrack.captura

import org.junit.Assert.assertEquals
import org.junit.Test

class ActivacionTest {
    @Test fun daFormatoAlCodigo() {
        assertEquals("HDBY-WM7T", darFormato("hdbywm7t"))
        assertEquals("HDBY-WM7T", darFormato("hdby-wm7t"))
        assertEquals("HDB", darFormato("h d b"))
        assertEquals("HDBY-WM7T", darFormato("HDBY-WM7T-extra"))
        assertEquals("", darFormato("--"))
    }
}
