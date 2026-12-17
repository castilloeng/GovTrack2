package mx.govtrack.captura

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ok = Paleta.Exito
private val Aviso = Paleta.Aviso
private val Gris = Paleta.Gris

@Composable
fun ResultadoScreen(
    textoFrente: String,
    textoReverso: String,
    analisis: List<String> = emptyList(),
    conciliacion: List<String> = emptyList(),
    onVolver: () -> Unit,
) {
    val ctx = LocalContext.current
    val f = remember(textoFrente) { IneParser.parseFrente(textoFrente) }
    val r = remember(textoReverso) { IneParser.parseReverso(textoReverso) }
    val verificaciones = remember(f, r) { IneParser.verificar(f, r) }
    var copiado by remember { mutableStateOf(false) }

    Column(
        Modifier.background(MaterialTheme.colorScheme.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Cómo se leyó la credencial", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Diagnóstico del OCR: sirve para saber qué campos se leyeron bien. No cambia lo que se guarda.",
            fontSize = 13.sp,
            color = Gris,
        )

        Seccion("Frente") {
            Fila("Apellido paterno", f.apellidoPaterno)
            Fila("Apellido materno", f.apellidoMaterno)
            Fila("Nombre(s)", f.nombres)
            Fila("CURP", f.curp, if (f.curp == null) null else f.curpValida)
            Fila("Clave de elector", f.claveElector, if (f.claveElector == null) null else f.claveValida)
            Fila("Fecha de nacimiento", f.fechaNacimiento)
            Fila("Sexo", f.sexo)
            Fila("Sección", f.seccion)
            Fila("Vigencia", f.vigencia)
            Fila("Emisión", f.emision)
            Fila("Domicilio", f.domicilio.joinToString("\n").ifBlank { null })
            Fila("C.P.", f.codigoPostal)
        }

        Seccion("Reverso (zona MRZ)") {
            r.mrz.forEachIndexed { i, l -> Fila("Línea ${i + 1}", l, mono = true) }
            if (r.mrz.isEmpty()) Fila("MRZ", null)
            Fila("Nacimiento (AAMMDD)", r.nacimiento, if (r.nacimiento == null) null else r.nacimientoOk)
            Fila("Sexo", r.sexo)
            Fila("Vencimiento (AAMMDD)", r.vencimiento, if (r.vencimiento == null) null else r.vencimientoOk)
            Fila("Apellidos", r.apellidos.joinToString(" ").ifBlank { null })
            Fila("Nombre(s)", r.nombres)
        }

        Seccion("Frente + reverso") {
            if (conciliacion.isEmpty()) Text("Los datos de los dos lados coinciden o no hubo nada que completar.", fontSize = 13.sp, color = Gris)
            conciliacion.forEach { Text("· $it", fontSize = 13.sp) }
        }

        if (analisis.isNotEmpty()) Seccion("Análisis de la foto (copias)") {
            analisis.forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
        }

        Seccion("Verificaciones") {
            verificaciones.forEach { v ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(
                        when (v.ok) { true -> "✓"; false -> "✗"; null -> "·" },
                        color = when (v.ok) { true -> Ok; false -> Aviso; null -> Gris },
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(v.descripcion, fontSize = 13.sp)
                }
            }
        }

        Seccion("Texto crudo del OCR") {
            Crudo("Frente", textoFrente)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Crudo("Reverso", textoReverso)
        }

        OutlinedButton(
            onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Diagnóstico INE", diagnostico(textoFrente, textoReverso, f, r)))
                copiado = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (copiado) "Copiado al portapapeles" else "Copiar diagnóstico") }
        Text(
            "El diagnóstico incluye los datos de la credencial. Pégalo solo donde quieras compartirlo.",
            fontSize = 12.sp,
            color = Gris,
        )

        Button(onClick = onVolver, modifier = Modifier.fillMaxWidth()) { Text("Volver al formulario") }
    }
}

@Composable
private fun Seccion(titulo: String, contenido: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Text(titulo, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(bottom = 6.dp))
            contenido()
        }
    }
}

/** `ok`: true = verificado, false = no coincide, null = sin comprobar. */
@Composable
private fun Fila(etiqueta: String, valor: String?, ok: Boolean? = null, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = androidx.compose.ui.Alignment.Top) {
        Text(etiqueta, fontSize = 12.sp, color = Gris, modifier = Modifier.weight(0.38f))
        Text(
            valor ?: "— no se leyó —",
            fontSize = if (mono) 11.sp else 14.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = if (valor == null) Gris else Color.Unspecified,
            modifier = Modifier.weight(0.52f),
        )
        Text(
            when (ok) { true -> "✓"; false -> "⚠"; null -> "" },
            color = if (ok == true) Ok else Aviso,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(0.1f),
        )
    }
}

@Composable
private fun Crudo(titulo: String, texto: String) {
    var abierto by remember { mutableStateOf(false) }
    TextButton(onClick = { abierto = !abierto }) { Text(if (abierto) "Ocultar $titulo" else "Ver $titulo") }
    if (abierto) {
        SelectionContainer {
            Text(texto.ifBlank { "(vacío)" }, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}

private fun diagnostico(textoFrente: String, textoReverso: String, f: Frente, r: Reverso): String = buildString {
    appendLine("== FRENTE (OCR) ==")
    appendLine(textoFrente)
    appendLine()
    appendLine("== REVERSO (OCR) ==")
    appendLine(textoReverso)
    appendLine()
    appendLine("== EXTRAÍDO ==")
    appendLine("paterno=${f.apellidoPaterno} materno=${f.apellidoMaterno} nombres=${f.nombres}")
    appendLine("curp=${f.curp} valida=${f.curpValida} clave=${f.claveElector}")
    appendLine("nacimiento=${f.fechaNacimiento} sexo=${f.sexo} seccion=${f.seccion} vigencia=${f.vigencia} emision=${f.emision}")
    appendLine("domicilio=${f.domicilio} cp=${f.codigoPostal}")
    appendLine("mrz=${r.mrz} nac=${r.nacimiento}/${r.nacimientoOk} sexo=${r.sexo} vence=${r.vencimiento}/${r.vencimientoOk}")
    appendLine("mrz apellidos=${r.apellidos} nombres=${r.nombres}")
}
