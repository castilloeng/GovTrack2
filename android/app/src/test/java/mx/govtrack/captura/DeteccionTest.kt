package mx.govtrack.captura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Datos inventados: no corresponden a ninguna persona. */
class DeteccionTest {
    @Test
    fun elFrenteLegibleDisparaLaFotoAutomatica() {
        assertTrue(Deteccion.frenteListo("NOMBRE\nPEREZ\nJUAN\nCLAVE DE ELECTOR PRGMJN85031507H100\nCURP PEGJ850315HCSRRN03"))
    }

    @Test
    fun laCurpConUnaLetraMalLeidaSeCorrigeYSigueValiendo() {
        assertTrue(Deteccion.frenteListo("CURP PEGJ85O315HCSRRN03"))
    }

    @Test
    fun noDisparaSiSoloSeVeLaCabeceraOElTextoEsPoco() {
        assertFalse(Deteccion.frenteListo(""))
        assertFalse(Deteccion.frenteListo("INSTITUTO NACIONAL ELECTORAL\nCREDENCIAL PARA VOTAR"))
        assertFalse(Deteccion.frenteListo("NOMBRE\nPEREZ\nGOMEZ\nJUAN CARLOS\nDOMICILIO\nC REFORMA 123"))
    }

    @Test
    fun unaCurpConDigitoVerificadorMalNoBastaSolaPeroConLaClaveSi() {
        // Dígito verificador incorrecto y sin clave de elector: probablemente mal leída, se espera otro cuadro.
        assertFalse(Deteccion.frenteListo("CURP PEGJ850315HCSRRN09"))
        // Con CURP y clave de elector con formato correcto, se acepta.
        assertTrue(Deteccion.frenteListo("CLAVE DE ELECTOR PRGMJN85031507H100\nCURP PEGJ850315HCSRRN09"))
    }

    @Test
    fun elReversoSeReconocePorSuZonaMrz() {
        assertTrue(Deteccion.reversoListo("IDMEX1234567890<<0123456789012\n8503150M2901019MEX<<<<<<<<<<<0\nPEREZ<GOMEZ<<JUAN<CARLOS<<<<<<"))
    }

    @Test
    fun elReversoSinMrzOConFechasMalLeidasNoDispara() {
        assertFalse(Deteccion.reversoListo("INSTITUTO NACIONAL ELECTORAL\nIDMEX"))
        assertFalse(Deteccion.reversoListo("IDMEX1234567890<<0123456789012\n8503159M2901018MEX<<<<<<<<<<<0\nPEREZ<GOMEZ<<JUAN<CARLOS<<<<<<"))
    }

    @Test
    fun seExigenVariosCuadrosSeguidos() {
        assertTrue(Deteccion.CUADROS_SEGUIDOS >= 2)
        assertEquals(2, Deteccion.CUADROS_SEGUIDOS)
    }
}
