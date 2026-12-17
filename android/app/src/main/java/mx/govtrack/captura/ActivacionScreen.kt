package mx.govtrack.captura

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import mx.govtrack.captura.data.Repositorio
import mx.govtrack.captura.data.Sesion

/** Pide el código de invitación que el administrador generó para este líder (una sola vez por teléfono). */
@Composable
fun ActivacionScreen(onActivada: () -> Unit) {
    val scope = rememberCoroutineScope()
    val aviso by Sesion.aviso.collectAsState()
    var codigo by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("GovTrack Captura", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Paleta.Guinda)
        Text(
            "Escribe el código que te dio el administrador para activar este teléfono.",
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
        )
        aviso?.let { Text(it, color = Paleta.Aviso, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 12.dp)) }
        OutlinedTextField(
            value = codigo,
            onValueChange = { codigo = darFormato(it); error = null },
            label = { Text("Código") },
            placeholder = { Text("XXXX-XXXX") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            isError = error != null,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        Button(
            onClick = {
                ocupado = true
                scope.launch {
                    val fallo = Repositorio.activar(codigo)
                    ocupado = false
                    if (fallo == null) onActivada() else error = fallo
                }
            },
            enabled = codigo.length == 9 && !ocupado,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        ) { Text(if (ocupado) "Activando…" else "Activar") }
        Text(
            "Necesitas internet solo esta vez. Después la app pedirá tu huella o PIN al abrirse.",
            fontSize = 13.sp,
            color = Paleta.Gris,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

/** Letras y números en mayúsculas, máximo 8, con un guion después del cuarto: XXXX-XXXX. */
internal fun darFormato(texto: String): String {
    val limpio = texto.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(8)
    return if (limpio.length > 4) limpio.take(4) + "-" + limpio.drop(4) else limpio
}

/** Pantalla que cubre la app hasta que el dueño del teléfono se identifica. */
@Composable
fun BloqueoScreen(mensaje: String?, onDesbloquear: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Paleta.Oscuro).safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("GovTrack Captura", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(
            mensaje ?: "Desbloquea para continuar.",
            color = Paleta.GuindaClaro,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
        )
        Button(onClick = onDesbloquear) { Text("Desbloquear") }
    }
}
