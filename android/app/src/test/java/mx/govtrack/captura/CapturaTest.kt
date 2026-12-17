package mx.govtrack.captura

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Datos inventados: no corresponden a ninguna persona. */
class CapturaTest {
    private val ine = IneParser.parseFrente(
        """
        NOMBRE
        PEREZ
        GOMEZ
        JUAN CARLOS
        DOMICILIO
        C REFORMA 123
        BARR GUADALUPE 30890
        CACAHOATAN, CHIS.
        CLAVE DE ELECTOR PRGMJN85031507H100
        CURP PEGJ850315HCSRRN03
        AÑO DE REGISTRO 2003 00
        FECHA DE NACIMIENTO 15/03/1985
        SEXO H
        SECCIÓN 165
        VIGENCIA 2029
        """.trimIndent(),
    )
    private val catalogo = CatalogoLocal(
        secciones = listOf(163, 164, 165, 166),
        colonias = listOf(
            ColoniaCat(1, "GUADALUPE", "30890", listOf(165)),
            ColoniaCat(2, "CENTRO", "30890", listOf(166, 167)),
            ColoniaCat(3, "GUADALUPE VICTORIA", "30893", listOf(163)),
            ColoniaCat(4, "BELISARIO DOMINGUEZ", "30700", listOf(164)),
        ),
        casillas = listOf(CasillaCat(10, 165, "B"), CasillaCat(11, 165, "C1"), CasillaCat(12, 166, "B")),
    )
    private val ahora = Instant.parse("2026-12-17T03:04:05.678Z")

    private fun completo() = Formulario.desdeIne(ine, catalogo).copy(telefono = "962 123 4567", ocupacion = "Comerciante", acepto = true)

    // ---------------------------------------------------------------- formato

    @Test
    fun nombreCompletoYFecha() {
        assertEquals("JUAN CARLOS PEREZ GOMEZ", Captura.nombreCompleto(ine))
        assertEquals("1985-03-15", Captura.fechaIso("15/03/1985"))
        assertNull(Captura.fechaIso("1985-03-15"))
        assertNull(Captura.fechaIso(null))
    }

    @Test
    fun elParserLeeElAnioDeRegistro() {
        assertEquals("2003", ine.anioRegistro)
    }

    // --------------------------------------------------------------- sección

    private val catalogoReal = CatalogoLocal((163..183).toList(), emptyList(), emptyList())

    @Test
    fun laSeccionVieneConCerosALaIzquierda() {
        val f = IneParser.parseFrente("ESTADO 07 MUNICIPIO 019\nSECCIÓN 0165 LOCALIDAD 0001\nEMISIÓN 2023 VIGENCIA 2033")
        assertEquals("0165", f.seccion)
        assertEquals("165", Formulario.desdeIne(f, catalogoReal).seccion)
    }

    @Test
    fun laSeccionSeparadaDeSuEtiqueta() {
        // El OCR entrega las etiquetas juntas y los valores en la línea siguiente.
        assertEquals("0165", IneParser.parseFrente("ESTADO MUNICIPIO SECCIÓN LOCALIDAD\n07 019 0165 0001").seccion)
        assertEquals("0165", IneParser.parseFrente("SECCIÓN LOCALIDAD\n0165 0001").seccion)
    }

    @Test
    fun laSeccionEnLaFilaDeClaves() {
        assertEquals("0165", IneParser.parseFrente("CURP COED740711HCSHNV07\n07 019 0165 0001\nVIGENCIA 2033").seccion)
    }

    @Test
    fun sinEtiquetaTomaLaUnicaSeccionDelCatalogo() {
        val f = IneParser.parseFrente("NOMBRE\nCHONG\nENG\nDAVID\nCLAVE DE ELECTOR CHENDV74071107H900\nAÑO DE REGISTRO 2001 03\n0165\n0001\nVIGENCIA 2033")
        assertNull(f.seccion)
        assertEquals("165", Formulario.desdeIne(f, catalogoReal).seccion)
    }

    @Test
    fun siHayDudasNoInventaLaSeccion() {
        assertNull(IneParser.seccionEnTexto("SECCION 0165 Y 0170", (163..183).toList()))
        assertNull(IneParser.seccionEnTexto("VIGENCIA 2033 EMISION 2023 0001", (163..183).toList()))
        assertEquals(165, IneParser.seccionEnTexto("AV 0165", (163..183).toList()))
        assertNull(IneParser.seccionEnTexto("AV 0165", (163..183).toList(), excluir = listOf("0165")))
    }

    // -------------------------------------------------------------- prellenado

    @Test
    fun prellenaElFormularioConLoQueLeyoElOcr() {
        val f = Formulario.desdeIne(ine, catalogo)
        assertEquals("JUAN CARLOS", f.nombres)
        assertEquals("PEREZ", f.apellidoPaterno)
        assertEquals("GOMEZ", f.apellidoMaterno)
        assertEquals("PEGJ850315HCSRRN03", f.curp)
        assertEquals("PRGMJN85031507H100", f.claveElector)
        assertEquals("H", f.sexo)
        assertEquals("15/03/1985", f.fechaNacimiento)
        assertEquals("165", f.seccion)
        assertEquals("2003", f.anioRegistro)
        assertEquals("2029", f.vigencia)
        assertEquals("C REFORMA 123, BARR GUADALUPE 30890, CACAHOATAN, CHIS.", f.domicilio)
    }

    @Test
    fun reutilizaLosUltimosValoresDeZonaYRuta() {
        val f = Formulario.desdeIne(null, null, mapOf("zona" to "3", "ruta" to "A", "distritoLocal" to "20", "distritoFederal" to "07"))
        assertEquals("3", f.zona)
        assertEquals("A", f.ruta)
        assertEquals("20", f.distritoLocal)
        assertEquals("07", f.distritoFederal)
        assertEquals("", f.nombres)
    }

    // -------------------------------------------------------------- colonia

    @Test
    fun sugiereLaColoniaDelDomicilioPrefiriendoLaDeLaSeccion() {
        // "GUADALUPE" (sección 165) y "GUADALUPE VICTORIA" (sección 163) aparecen como palabras; gana la de la sección.
        assertEquals(1, Formulario.desdeIne(ine, catalogo).coloniaId)
    }

    @Test
    fun laColoniaMasLargaGanaSiAmbasEstanEnLaSeccion() {
        val cat = CatalogoLocal(listOf(165), listOf(ColoniaCat(1, "GUADALUPE", null, listOf(165)), ColoniaCat(3, "GUADALUPE VICTORIA", null, listOf(165))), emptyList())
        assertEquals(3, Sugerencias.colonia("BARR GUADALUPE VICTORIA 30890", 165, cat)?.id)
        assertEquals(1, Sugerencias.colonia("BARR GUADALUPE 30890", 165, cat)?.id)
    }

    @Test
    fun noSugiereNadaSiNoHayCoincidencia() {
        assertNull(Sugerencias.colonia("C REFORMA 123, CACAHOATAN", 165, catalogo))
        assertNull(Sugerencias.colonia("", 165, catalogo))
    }

    @Test
    fun noConfundePalabrasParciales() {
        val cat = CatalogoLocal(listOf(165), listOf(ColoniaCat(2, "CENTRO", null, listOf(165))), emptyList())
        assertNull(Sugerencias.colonia("C CENTROAMERICA 5", 165, cat))
    }

    @Test
    fun catalogoFiltraColoniasYCasillasPorSeccion() {
        assertEquals(listOf(1), catalogo.coloniasDe(165).map { it.id })
        assertEquals(4, catalogo.coloniasDe(999).size) // sección fuera del catálogo: todas
        assertEquals(listOf("B", "C1"), catalogo.casillasDe(165).map { it.tipo })
        assertTrue(catalogo.casillasDe(999).isEmpty())
    }

    @Test
    fun leeElCatalogoDelServidor() {
        val json = JSONObject(
            """{"secciones":[{"id":1,"numero":163}],
                "colonias":[{"id":7,"nombre":"CENTRO","cp":"30890","secciones":[163,164]},{"id":8,"nombre":"SIN CP","cp":null,"secciones":[]}],
                "casillas":[{"id":9,"seccion":163,"tipo":"B"}]}""",
        )
        val c = CatalogoLocal.desde(json)
        assertEquals(listOf(163), c.secciones)
        assertEquals(listOf(163, 164), c.colonias[0].secciones)
        assertNull(c.colonias[1].cp)
        assertEquals("B", c.casillas[0].tipo)
    }

    // ------------------------------------------------------------ validación

    @Test
    fun unFormularioCompletoNoTieneErrores() {
        assertEquals(emptyMap<String, String>(), completo().errores(catalogo))
    }

    @Test
    fun exigeLoObligatorio() {
        val e = Formulario().errores(catalogo)
        for (campo in listOf("nombres", "apellidoPaterno", "sexo", "telefono", "ocupacion", "seccion", "acepto")) {
            assertTrue("debe exigir $campo", campo in e)
        }
        assertFalse("correo es opcional", "correo" in e)
        assertFalse("CURP es opcional", "curp" in e)
    }

    @Test
    fun exigeElAvisoDePrivacidad() {
        assertTrue("acepto" in completo().copy(acepto = false).errores(catalogo))
    }

    @Test
    fun validaTelefonoCorreoCurpYFechas() {
        val e = completo().copy(telefono = "123", correo = "x@", curp = "XXX", claveElector = "YYY", fechaNacimiento = "31/02/1985", anioRegistro = "99").errores(catalogo)
        assertEquals(setOf("telefono", "correo", "curp", "claveElector", "fechaNacimiento", "anioRegistro"), e.keys)
    }

    @Test
    fun aceptaTelefonoConEspaciosYGuiones() {
        assertFalse("telefono" in completo().copy(telefono = "962-123-4567").errores(catalogo))
        assertTrue("telefono" in completo().copy(telefono = "962 123 456a").errores(catalogo))
    }

    @Test
    fun rechazaUnaSeccionQueNoEsDelMunicipio() {
        assertEquals("La sección 999 no es de este municipio", completo().copy(seccion = "999").errores(catalogo)["seccion"])
        assertFalse("seccion" in completo().copy(seccion = "999").errores(null)) // sin catálogo no se puede saber
    }

    @Test
    fun conLasFotosLaCurpYLaClaveSonObligatorias() {
        val sinLeer = completo().copy(curp = "", claveElector = "")
        assertFalse("sin fotos (captura manual) no se exigen", "curp" in sinLeer.errores(catalogo))
        val e = sinLeer.errores(catalogo, desdeIne = true)
        assertEquals("No se leyó la CURP", e["curp"])
        assertEquals("No se leyó la clave de elector", e["claveElector"])
        assertEquals(emptyMap<String, String>(), completo().errores(catalogo, desdeIne = true))
    }

    @Test
    fun conLasFotosCualquierCampoDeLaIneSinLeerPideRepetirLasFotos() {
        val sinLeer = completo().copy(fechaNacimiento = "", domicilio = "", anioRegistro = "", vigencia = "", apellidoMaterno = "")
        val e = sinLeer.errores(catalogo, desdeIne = true)
        assertEquals(setOf("fechaNacimiento", "domicilio", "anioRegistro", "vigencia"), e.keys)
        assertTrue(sinLeer.errores(catalogo).keys.none { it in CAMPOS_INE })
    }

    @Test
    fun losCamposDeLaIneSonTodosMenosLaSeccion() {
        assertTrue("seccion" !in CAMPOS_INE)
        for (campo in listOf("nombres", "apellidoPaterno", "apellidoMaterno", "claveElector", "curp", "fechaNacimiento", "sexo", "domicilio", "anioRegistro", "vigencia")) {
            assertTrue("$campo viene de la INE", campo in CAMPOS_INE)
        }
        // Lo que captura la persona no está bloqueado.
        for (campo in listOf("telefono", "ocupacion", "correo", "coloniaId", "casillaId", "zona", "ruta", "estatus", "notas")) {
            assertTrue("$campo no viene de la INE", campo !in CAMPOS_INE)
        }
    }

    // --------------------------------------------------------------- payload

    @Test
    fun armaElCuerpoDeLaApi() {
        val p = completo().copy(coloniaId = 1, casillaId = 10, zona = "3", ruta = "A", distritoLocal = "20", distritoFederal = "07", estatus = "SIMPATIZANTE", notas = "Volver", correo = "JUAN@Mail.com")
            .payload("11111111-2222-3333-4444-555555555555", 1, ahora)
        assertEquals("11111111-2222-3333-4444-555555555555", p.getString("uuid"))
        assertEquals(1, p.getInt("municipio_id"))
        assertEquals("JUAN CARLOS", p.getString("nombres"))
        assertEquals("PEGJ850315HCSRRN03", p.getString("curp"))
        assertEquals("1985-03-15", p.getString("fecha_nacimiento"))
        assertEquals("H", p.getString("sexo"))
        assertEquals(165, p.getInt("seccion"))
        assertEquals(2003, p.getInt("anio_registro"))
        assertEquals(2029, p.getInt("vigencia"))
        assertEquals("9621234567", p.getString("telefono"))
        assertEquals("juan@mail.com", p.getString("correo"))
        assertEquals("Comerciante", p.getString("ocupacion"))
        assertEquals(1, p.getInt("colonia_id"))
        assertEquals(10, p.getInt("casilla_id"))
        assertEquals("3", p.getString("zona"))
        assertEquals("07", p.getString("distrito_federal"))
        assertEquals("SIMPATIZANTE", p.getString("estatus"))
        assertEquals("Volver", p.getString("notas"))
        assertEquals("2026-12-17T03:04:05Z", p.getString("consentimiento_at"))
        assertEquals("2026-12-17T03:04:05Z", p.getString("capturado_at"))
    }

    @Test
    fun noMandaLoQueEstaVacio() {
        val p = completo().copy(apellidoMaterno = "", curp = "", claveElector = "", fechaNacimiento = "", domicilio = "", anioRegistro = "", vigencia = "", correo = "", coloniaId = null)
            .payload("11111111-2222-3333-4444-555555555555", 1, ahora)
        for (campo in listOf("apellido_materno", "curp", "clave_elector", "fecha_nacimiento", "domicilio", "anio_registro", "vigencia", "correo", "colonia_id", "casilla_id", "estatus", "notas", "zona")) {
            assertFalse("no debe traer $campo", p.has(campo))
        }
        assertNotNull(p.getString("nombres"))
    }

    @Test
    fun noArmaElCuerpoSiHayErrores() {
        try {
            Formulario().payload("x", 1, ahora)
            fail("debía rechazar un formulario vacío")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("errores"))
        }
    }
}
