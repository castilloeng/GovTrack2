package mx.govtrack.captura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Datos inventados: no corresponden a ninguna persona. */
class IneParserTest {
    private val frente = """
        INSTITUTO NACIONAL ELECTORAL
        CREDENCIAL PARA VOTAR
        NOMBRE
        PEREZ
        GOMEZ
        JUAN CARLOS
        DOMICILIO
        C REFORMA 123
        COL CENTRO 30700
        TAPACHULA, CHIS.
        CLAVE DE ELECTOR PRGMJN85031507H100
        CURP PEGJ850315HCSRRN03
        AÑO DE REGISTRO 2003 00
        FECHA DE NACIMIENTO 15/03/1985
        SEXO H
        ESTADO 07 MUNICIPIO 089
        SECCIÓN 1234 LOCALIDAD 0001
        EMISIÓN 2019 VIGENCIA 2029
    """.trimIndent()

    private val reverso = """
        IDMEX1234567890<<0123456789012
        8503150M2901019MEX<<<<<<<<<<<0
        PEREZ<GOMEZ<<JUAN<CARLOS<<<<<<
    """.trimIndent()

    @Test
    fun leeElFrente() {
        val f = IneParser.parseFrente(frente)
        assertEquals("PEREZ", f.apellidoPaterno)
        assertEquals("GOMEZ", f.apellidoMaterno)
        assertEquals("JUAN CARLOS", f.nombres)
        assertEquals(listOf("C REFORMA 123", "COL CENTRO 30700", "TAPACHULA, CHIS."), f.domicilio)
        assertEquals("30700", f.codigoPostal)
        assertEquals("PEGJ850315HCSRRN03", f.curp)
        assertTrue(f.curpValida)
        assertEquals("PRGMJN85031507H100", f.claveElector)
        assertEquals("15/03/1985", f.fechaNacimiento)
        assertEquals("H", f.sexo)
        assertEquals("1234", f.seccion)
        assertEquals("2029", f.vigencia)
        assertEquals("2019", f.emision)
    }

    @Test
    fun corrigeConfusionesDeLetraYNumero() {
        val f = IneParser.parseFrente("CURP PEGJ85O315HCSRRN03\nCLAVE DE ELECTOR PRGMJN85O3l507H100")
        assertEquals("PEGJ850315HCSRRN03", f.curp)
        assertTrue(f.curpValida)
        assertEquals("PRGMJN85031507H100", f.claveElector)
    }

    @Test
    fun curpConDigitoVerificadorIncorrectoSeMarcaNoValida() {
        val f = IneParser.parseFrente("CURP PEGJ850315HCSRRN09")
        assertEquals("PEGJ850315HCSRRN09", f.curp)
        assertFalse(f.curpValida)
    }

    @Test
    fun sigloDeLaCurp() {
        assertEquals("20/07/2001", IneParser.fechaDeCurp("LOMA010720MCSPRNA0"))
        assertEquals("15/03/1985", IneParser.fechaDeCurp("PEGJ850315HCSRRN03"))
        assertNull(IneParser.fechaDeCurp("PEGJ851315HCSRRN03"))
        assertTrue(IneParser.curpDigitoOk("LOMA010720MCSPRNA0"))
    }

    @Test
    fun leeElMrzDelReverso() {
        val r = IneParser.parseReverso(reverso)
        assertEquals(3, r.mrz.size)
        assertEquals("850315", r.nacimiento)
        assertTrue(r.nacimientoOk)
        assertEquals("M", r.sexo)
        assertEquals("290101", r.vencimiento)
        assertTrue(r.vencimientoOk)
        assertEquals(listOf("PEREZ", "GOMEZ"), r.apellidos)
        assertEquals("JUAN CARLOS", r.nombres)
    }

    @Test
    fun mrzConSimbolosMalLeidos() {
        val r = IneParser.parseReverso("IDMEX1234567890<<0123456789012\n85O3150M29O1019MEX((((((((((0\nPEREZ<GOMEZ««JUAN<CARLOS<<<<<<")
        assertEquals("850315", r.nacimiento)
        assertEquals("290101", r.vencimiento)
        assertEquals("JUAN CARLOS", r.nombres)
    }

    @Test
    fun verificacionesCruzadas() {
        val v = IneParser.verificar(IneParser.parseFrente(frente), IneParser.parseReverso(reverso))
        assertTrue(v.isNotEmpty())
        val fallos = v.filter { it.ok == false }
        assertTrue("Fallaron: $fallos", fallos.isEmpty())
        assertNotNull(v.firstOrNull { it.descripcion.startsWith("Vigencia") })
    }
}
