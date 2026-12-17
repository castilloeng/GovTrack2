package mx.govtrack.captura

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Datos inventados: no corresponden a ninguna persona. */
class ConciliacionTest {
    private val hoy = LocalDate.of(2026, 12, 17)

    private val frente = """
        NOMBRE
        PÉREZ
        GÓMEZ
        JUAN CARLOS
        DOMICILIO
        C REFORMA 123
        CLAVE DE ELECTOR PRGMJN85031507H100
        CURP PEGJ850315HCSRRN03
        FECHA DE NACIMIENTO 15/03/1985
        SEXO H
        SECCIÓN 1234
        EMISIÓN 2019 VIGENCIA 2029
    """.trimIndent()

    private val reverso = """
        IDMEX1234567890<<0123456789012
        8503150M2901019MEX<<<<<<<<<<<0
        PEREZ<GOMEZ<<JUAN<CARLOS<<<<<<
    """.trimIndent()

    private fun conc(f: String = frente, r: String = reverso) =
        Conciliacion.conciliar(IneParser.parseFrente(f), IneParser.parseReverso(r), hoy)

    @Test
    fun siTodoCoincideNoCambiaNada() {
        val c = conc()
        assertEquals(emptyList<String>(), c.notas)
        assertEquals("PÉREZ", c.frente.apellidoPaterno)
        assertEquals("15/03/1985", c.frente.fechaNacimiento)
    }

    @Test
    fun sinReversoDevuelveElFrenteTalCual() {
        val f = IneParser.parseFrente(frente)
        assertEquals(f, Conciliacion.conciliar(f, null, hoy).frente)
    }

    @Test
    fun completaLoQueElFrenteNoLeyo() {
        val sinDatos = "NOMBRE\nPEREZ\nGOMEZ\nJUAN CARLOS\nCLAVE DE ELECTOR PRGMJN85031507H100"
        val c = conc(sinDatos)
        assertEquals("15/03/1985", c.frente.fechaNacimiento)
        assertEquals("H", c.frente.sexo)
        assertEquals("2029", c.frente.vigencia)
    }

    @Test
    fun corrigeLetrasSueltasConservandoLosAcentos() {
        val mal = frente.replace("PÉREZ", "PÉRFZ").replace("JUAN CARLOS", "JUAN CARLOS")
        val c = conc(mal)
        assertEquals("PÉREZ", c.frente.apellidoPaterno)
        assertTrue(c.notas.any { it.startsWith("Apellidos corregidos") })
        val malNombre = frente.replace("JUAN CARLOS", "JUAN CARLOZ")
        assertEquals("JUAN CARLOS", conc(malNombre).frente.nombres)
    }

    @Test
    fun noInventaCorreccionesSiLosNombresSeParecenPoco() {
        val otro = frente.replace("PÉREZ", "LOPEZ")
        assertEquals("LOPEZ", conc(otro).frente.apellidoPaterno)
    }

    @Test
    fun corrigeLaFechaDeLaCurpConElReverso() {
        // La CURP trae un mes mal leído (03 → 08): no pasa su dígito verificador, pero el reverso sí.
        val mal = frente.replace("PEGJ850315HCSRRN03", "PEGJ850815HCSRRN03").replace("15/03/1985", "15/08/1985")
        val f = IneParser.parseFrente(mal)
        assertTrue(!f.curpValida)
        val c = Conciliacion.conciliar(f, IneParser.parseReverso(reverso), hoy)
        assertEquals("PEGJ850315HCSRRN03", c.frente.curp)
        assertTrue(c.frente.curpValida)
        assertEquals("15/03/1985", c.frente.fechaNacimiento)
    }

    @Test
    fun corrigeLaVigenciaConElReversoQueTieneDigitoVerificador() {
        val c = conc(frente.replace("VIGENCIA 2029", "VIGENCIA 2028"))
        assertEquals("2029", c.frente.vigencia)
    }

    @Test
    fun siSeContradicenYLaCurpEsValidaSoloAvisa() {
        val otroReverso = reverso.replace("8503150M", "8504150M") // ese dígito verificador ya no cuadra: no se usa
        val c = conc(r = otroReverso)
        assertEquals("15/03/1985", c.frente.fechaNacimiento)
        assertNull(c.notas.firstOrNull { it.contains("Fecha") })
    }

    @Test
    fun elSiglotSaleDeLaCurpOPorEdadMinima() {
        // Nacido en 2005 (CURP con letra en la posición 17): el MRZ trae solo "05".
        val c = Conciliacion.conciliar(
            IneParser.parseFrente("NOMBRE\nPEREZ\nGOMEZ\nJUAN"),
            Reverso(emptyList(), "050315", true, "M", "301231", true, listOf("PEREZ", "GOMEZ"), "JUAN", ""),
            hoy,
        )
        assertEquals("15/03/2005", c.frente.fechaNacimiento)
    }

    @Test
    fun elMrzConLaMLeidaComoHSigueSirviendo() {
        val r = IneParser.parseReverso("IDMEX1234567890<<0123456789012\n8503150H29010 19MEX<<<<<<<<<<<0\nPEREZ<GOMEZ<<JUAN<CARLOS<<<<<<")
        assertEquals("M", r.sexo)
        assertTrue(r.nacimientoOk && r.vencimientoOk)
    }

    @Test
    fun sinProblemasSiTodoCuadra() {
        assertEquals(emptyMap<String, String>(), conc().problemas)
    }

    @Test
    fun siElReversoNoSeLeyoPideRepetirLasFotos() {
        val c = conc(r = "IDMEX1234567890<<0123456789012\nPEREZ<GOMEZ<<JUAN<CARLOS<<<<<<")
        assertTrue(c.problemas.containsKey("reverso"))
    }

    @Test
    fun siLaCurpNoPasaSuDigitoPideRepetir() {
        val c = conc(frente.replace("PEGJ850315HCSRRN03", "PEGJ850315HCSRRN04"))
        assertTrue(c.problemas.containsKey("curp"))
    }

    @Test
    fun siFrenteYReversoSeContradicenPideRepetir() {
        val c = conc(r = reverso.replace("PEREZ<GOMEZ", "RAMIREZ<LUNA"))
        assertTrue(c.problemas.containsKey("apellidoPaterno"))
    }
}
