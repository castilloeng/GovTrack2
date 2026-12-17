package mx.govtrack.captura

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Acento = Paleta.Guinda
private val Rojo = Paleta.Error
private val Gris = Paleta.Gris

/** Nombre de municipio para mostrar ("CACAHOATAN" → "Cacahoatán · Chiapas"). */
fun municipioParaMostrar(nombre: String?): String = when (nombre?.uppercase()) {
    null -> "—"
    "CACAHOATAN" -> "Cacahoatán · Chiapas"
    else -> nombre.lowercase().split(' ').joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }
}

/** Pone el acento a los nombres del catálogo, que vienen en mayúsculas sin acentos ("CACAHOATAN" → "CACAHOATÁN"). */
fun municipioConAcento(nombre: String): String = when (nombre.uppercase()) {
    "CACAHOATAN" -> "CACAHOATÁN"
    else -> nombre
}

/**
 * "Revisar y guardar": los datos que leyó el OCR, editables, más los que captura la persona. Al tocar el botón se
 * validan; si todo está bien se pide confirmar antes de guardar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormularioScreen(
    form: Formulario,
    catalogo: CatalogoLocal?,
    municipio: String?,
    frente: ByteArray?,
    reverso: ByteArray?,
    hayLectura: Boolean,
    avisosFotos: List<String> = emptyList(),
    onCambio: (Formulario) -> Unit,
    onGuardar: () -> Unit,
    onVerLectura: () -> Unit,
    onVolver: () -> Unit,
) {
    var intentado by remember { mutableStateOf(false) }
    var confirmando by remember { mutableStateOf(false) }
    var eligiendo by remember { mutableStateOf<String?>(null) }
    var verAviso by remember { mutableStateOf(false) }
    val errores = form.errores(catalogo, desdeIne = hayLectura)
    fun err(campo: String) = if (intentado) errores[campo] else null
    val seccion = form.seccionNumero()
    // Con las fotos, los datos de la credencial no se editan (salvo la sección, por ahora).
    val bloq = hayLectura
    val ineConError = if (hayLectura) CAMPOS_LECTURA.filterKeys { it in errores } else emptyMap()

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onVolver) { Text("‹ Atrás") }
            Text("Revisar y guardar", fontWeight = FontWeight.SemiBold, fontSize = 18.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Box(Modifier.padding(horizontal = 30.dp))
        }

        if (frente != null || reverso != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((titulo, foto) in listOf("INE FRENTE" to frente, "INE REVERSO" to reverso)) {
                    Column(Modifier.weight(1f)) {
                        Text(titulo, fontSize = 10.sp, color = Gris)
                        if (foto != null) Miniatura(foto, Modifier.fillMaxWidth().height(90.dp).background(Color.Black, RoundedCornerShape(8.dp)))
                    }
                }
            }
        }

        if (avisosFotos.isNotEmpty()) {
            Surface(color = Paleta.GuindaSuave, shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("⚠ La foto parece una copia, no la credencial real", color = Paleta.Aviso, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    for (a in avisosFotos) Text(a, fontSize = 13.sp)
                    Text("Es solo un aviso: si es la credencial original puedes continuar, o repite las fotos con buena luz.", fontSize = 12.sp, color = Gris)
                    OutlinedButton(onClick = onVolver) { Text("Repetir las fotos") }
                }
            }
        }

        Text("Datos del ciudadano", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))
        Text(
            if (hayLectura) "🔒 Los datos de la credencial se leyeron de la INE y no se pueden cambiar." else "Captura manual: escribe los datos de la credencial.",
            color = Gris,
            fontSize = 13.sp,
        )
        if (ineConError.isNotEmpty()) {
            Surface(color = Paleta.GuindaSuave, shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("No se leyó bien: ${ineConError.values.joinToString(", ")}.", color = Paleta.Aviso, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Repite las fotos de la credencial con buena luz y sin reflejos.", fontSize = 13.sp)
                    OutlinedButton(onClick = onVolver) { Text("Repetir las fotos") }
                }
            }
        }

        Campo("Nombre(s)", form.nombres, { onCambio(form.copy(nombres = it)) }, err("nombres"), mayusculas = true, bloqueado = bloq)
        Campo("Apellido paterno", form.apellidoPaterno, { onCambio(form.copy(apellidoPaterno = it)) }, err("apellidoPaterno"), mayusculas = true, bloqueado = bloq)
        Campo("Apellido materno", form.apellidoMaterno, { onCambio(form.copy(apellidoMaterno = it)) }, err("apellidoMaterno"), mayusculas = true, bloqueado = bloq)
        Campo("Clave de elector", form.claveElector, { onCambio(form.copy(claveElector = it.uppercase())) }, err("claveElector"), mayusculas = true, bloqueado = bloq)
        Campo("CURP", form.curp, { onCambio(form.copy(curp = it.uppercase())) }, err("curp"), mayusculas = true, bloqueado = bloq)
        Campo("Fecha de nacimiento (dd/mm/aaaa)", form.fechaNacimiento, { onCambio(form.copy(fechaNacimiento = it)) }, err("fechaNacimiento"), teclado = KeyboardType.Number, bloqueado = bloq)
        Campo("Teléfono", form.telefono, { onCambio(form.copy(telefono = it)) }, err("telefono"), teclado = KeyboardType.Phone, pista = "10 dígitos")
        Campo("Ocupación", form.ocupacion, { onCambio(form.copy(ocupacion = it)) }, err("ocupacion"), pista = "Ej. Comerciante, ama de casa, estudiante")
        Campo("Correo electrónico (opcional)", form.correo, { onCambio(form.copy(correo = it)) }, err("correo"), teclado = KeyboardType.Email)

        Etiqueta("Sexo")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for ((valor, texto) in listOf("H" to "Hombre", "M" to "Mujer")) {
                val activo = form.sexo == valor
                if (activo) Button(onClick = { onCambio(form.copy(sexo = valor)) }, enabled = !bloq, modifier = Modifier.weight(1f)) { Text(texto) }
                else OutlinedButton(onClick = { onCambio(form.copy(sexo = valor)) }, enabled = !bloq, modifier = Modifier.weight(1f)) { Text(texto) }
            }
        }
        err("sexo")?.let { Mensaje(it) }

        Campo("Domicilio", form.domicilio, { onCambio(form.copy(domicilio = it)) }, err("domicilio"), mayusculas = true, lineas = 3, bloqueado = bloq)

        Etiqueta("Municipio (dónde capturas)")
        Surface(color = Paleta.Oscuro, shape = RoundedCornerShape(20.dp)) {
            Text(municipioParaMostrar(municipio), color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        }

        Campo("Sección (de la INE; editable por ahora)", form.seccion, { onCambio(form.copy(seccion = it.filter { c -> c.isDigit() }.take(4), coloniaId = null, casillaId = null)) }, err("seccion"), teclado = KeyboardType.Number)
        Campo("Año de registro", form.anioRegistro, { onCambio(form.copy(anioRegistro = it.filter { c -> c.isDigit() }.take(4))) }, err("anioRegistro"), teclado = KeyboardType.Number, bloqueado = bloq)
        Campo("Vigencia", form.vigencia, { onCambio(form.copy(vigencia = it.filter { c -> c.isDigit() }.take(4))) }, err("vigencia"), teclado = KeyboardType.Number, bloqueado = bloq)

        Text("Información política", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
        Selector("Colonia", catalogo?.colonia(form.coloniaId)?.let { "${it.nombre}${it.cp?.let { cp -> " · $cp" } ?: ""}" }, "Elegir colonia", catalogo != null) { eligiendo = "colonia" }
        Selector(
            "Casilla",
            catalogo?.casillas?.firstOrNull { it.id == form.casillaId }?.let { "Sección ${it.seccion} · ${it.tipo}" },
            if (catalogo?.casillasDe(seccion)?.isEmpty() != false) "Sin casillas para esta sección" else "Elegir casilla",
            catalogo?.casillasDe(seccion)?.isNotEmpty() == true,
        ) { eligiendo = "casilla" }
        Campo("Zona", form.zona, { onCambio(form.copy(zona = it)) }, null)
        Campo("Ruta", form.ruta, { onCambio(form.copy(ruta = it)) }, null)
        Campo("Distrito local", form.distritoLocal, { onCambio(form.copy(distritoLocal = it)) }, null)
        Campo("Distrito federal", form.distritoFederal, { onCambio(form.copy(distritoFederal = it)) }, null)

        Text("Estatus", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((codigo, texto) in ESTATUS) {
                FilterChip(
                    selected = form.estatus == codigo,
                    onClick = { onCambio(form.copy(estatus = if (form.estatus == codigo) null else codigo)) },
                    label = { Text(texto) },
                )
            }
        }

        Text("Notas", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
        Campo("Observaciones", form.notas, { onCambio(form.copy(notas = it)) }, null, pista = "Ej. Volver a visitar el sábado.", lineas = 3)

        Text("Aviso de privacidad", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = form.acepto, onCheckedChange = { onCambio(form.copy(acepto = it)) })
            Text("La persona aceptó el aviso de privacidad", fontSize = 14.sp, modifier = Modifier.weight(1f))
        }
        TextButton(onClick = { verAviso = true }) { Text("Leer el aviso de privacidad") }
        err("acepto")?.let { Mensaje(it) }

        Button(
            onClick = {
                intentado = true
                if (errores.isEmpty()) confirmando = true
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Revisar y guardar") }
        if (intentado && errores.isNotEmpty()) Mensaje("Hay ${errores.size} campo${if (errores.size == 1) "" else "s"} por corregir (marcados en rojo).")
        Text("Se guarda en el dispositivo y se sincroniza solo cuando haya internet.", color = Gris, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        if (hayLectura) TextButton(onClick = onVerLectura, modifier = Modifier.fillMaxWidth()) { Text("Ver cómo se leyó la credencial", color = Gris) }
        Box(Modifier.height(24.dp))
    }

    if (confirmando) {
        AlertDialog(
            onDismissRequest = { confirmando = false },
            title = { Text("Confirma la información", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Revisa que todo esté correcto antes de guardar.", color = Gris, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                    val colonia = catalogo?.colonia(form.coloniaId)?.nombre
                    for ((k, v) in listOf(
                        "Nombre" to form.nombreCompleto(),
                        "Fecha de nac." to form.fechaNacimiento,
                        "Clave elector" to form.claveElector,
                        "CURP" to form.curp,
                        "Teléfono" to form.telefono,
                        "Ocupación" to form.ocupacion,
                        "Correo" to form.correo,
                        "Municipio" to municipioParaMostrar(municipio).replace(" · ", ", "),
                        "Sección" to form.seccion,
                        "Colonia" to colonia.orEmpty(),
                        "Estatus" to etiquetaEstatus(form.estatus).orEmpty(),
                    )) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text(k, color = Gris, fontSize = 13.sp, modifier = Modifier.weight(0.4f))
                            Text(v.ifBlank { "—" }, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.6f))
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { Button(onClick = { confirmando = false; onGuardar() }) { Text("Confirmar y guardar") } },
            dismissButton = { OutlinedButton(onClick = { confirmando = false }) { Text("Editar") } },
        )
    }

    if (verAviso) {
        AlertDialog(
            onDismissRequest = { verAviso = false },
            title = { Text("Aviso de privacidad") },
            text = { Text(AVISO_PRIVACIDAD, fontSize = 13.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { verAviso = false }) { Text("Cerrar") } },
        )
    }

    when (eligiendo) {
        "colonia" -> if (catalogo != null) {
            val lista = catalogo.coloniasDe(seccion)
            SelectorDialog(
                titulo = if (catalogo.existeSeccion(seccion)) "Colonias de la sección $seccion" else "Colonias",
                opciones = lista.map { it.id to "${it.nombre}${it.cp?.let { cp -> " · $cp" } ?: ""}" },
                onQuitar = { onCambio(form.copy(coloniaId = null)); eligiendo = null },
                onElegir = { onCambio(form.copy(coloniaId = it)); eligiendo = null },
                onCerrar = { eligiendo = null },
            )
        }
        "casilla" -> if (catalogo != null) {
            SelectorDialog(
                titulo = "Casillas de la sección $seccion",
                opciones = catalogo.casillasDe(seccion).map { it.id to it.tipo },
                onQuitar = { onCambio(form.copy(casillaId = null)); eligiendo = null },
                onElegir = { onCambio(form.copy(casillaId = it)); eligiendo = null },
                onCerrar = { eligiendo = null },
            )
        }
    }
}

@Composable
private fun Etiqueta(texto: String) = Text(texto.uppercase(), fontSize = 11.sp, color = Gris, fontWeight = FontWeight.SemiBold)

@Composable
private fun Mensaje(texto: String) = Text(texto, color = Rojo, fontSize = 12.sp)

@Composable
private fun Campo(
    etiqueta: String,
    valor: String,
    onCambio: (String) -> Unit,
    error: String?,
    mayusculas: Boolean = false,
    teclado: KeyboardType = KeyboardType.Text,
    pista: String? = null,
    lineas: Int = 1,
    bloqueado: Boolean = false,
) {
    OutlinedTextField(
        value = valor,
        onValueChange = onCambio,
        label = { Text(etiqueta) },
        placeholder = pista?.let { { Text(it) } },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = lineas == 1,
        minLines = lineas,
        readOnly = bloqueado,
        trailingIcon = if (bloqueado) ({ Text("🔒") }) else null,
        colors = if (bloqueado) {
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Paleta.Bloqueado,
                unfocusedContainerColor = Paleta.Bloqueado,
                focusedBorderColor = Paleta.BordeBloqueado,
                unfocusedBorderColor = Paleta.BordeBloqueado,
            )
        } else {
            OutlinedTextFieldDefaults.colors()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = teclado,
            capitalization = if (mayusculas) KeyboardCapitalization.Characters else KeyboardCapitalization.Sentences,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Campo que no se escribe: se toca y abre una lista para elegir. */
@Composable
private fun Selector(etiqueta: String, valor: String?, pista: String, habilitado: Boolean, onClick: () -> Unit) {
    Column {
        Etiqueta(etiqueta)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Paleta.Borde),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clickable(enabled = habilitado, onClick = onClick),
        ) {
            Text(
                valor ?: pista,
                color = if (valor != null) Color.Unspecified else Gris,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun SelectorDialog(
    titulo: String,
    opciones: List<Pair<Int, String>>,
    onQuitar: () -> Unit,
    onElegir: (Int) -> Unit,
    onCerrar: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    val filtradas = opciones.filter { IneParser.fold(it.second).contains(IneParser.fold(q.trim())) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(titulo, fontSize = 16.sp) },
        text = {
            Column {
                if (opciones.size > 8) {
                    OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("Buscar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                LazyColumn(Modifier.height(320.dp)) {
                    items(filtradas, key = { it.first }) { (id, texto) ->
                        Text(texto, modifier = Modifier.fillMaxWidth().clickable { onElegir(id) }.padding(vertical = 12.dp))
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onQuitar) { Text("Quitar selección") } },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}
