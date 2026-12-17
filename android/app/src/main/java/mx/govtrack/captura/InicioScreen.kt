package mx.govtrack.captura

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import mx.govtrack.captura.data.EstadoUi
import mx.govtrack.captura.data.Estado
import mx.govtrack.captura.data.Fila

private val Acento = Paleta.Guinda
private val Ambar = Paleta.Aviso
private val Rojo = Paleta.Error
private val Gris = Paleta.Gris
private val Negro = Paleta.Oscuro
private val FORMATO = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault())

/**
 * Pantalla principal: solo muestra cuántos registros lleva el usuario y a quién ha registrado.
 * La captura empieza con "Nuevo registro".
 */
@Composable
fun InicioScreen(estado: EstadoUi, onNuevo: () -> Unit, onSincronizar: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Text("Hola, ${estado.usuario ?: "…"}", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
            Text(estado.municipio?.let(::municipioConAcento) ?: "Sin municipio todavía", fontSize = 13.sp, color = Acento)

            Card(
                colors = CardDefaults.cardColors(containerColor = Negro),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        if (estado.total == 1) "Llevas 1 registro" else "Llevas ${estado.total} registros",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Contador("HOY", estado.hoy, Modifier.weight(1f))
                        Contador("ESTA SEMANA", estado.semana, Modifier.weight(1f))
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            ) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (estado.enLinea) Acento else Ambar))
                    val texto = (if (estado.enLinea) "En línea" else "Sin conexión") + " · ${estado.pendientes} por subir"
                    Text(texto, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = onSincronizar, enabled = !estado.sincronizando) {
                        Text(if (estado.sincronizando) "Sincronizando…" else "Sincronizar", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            estado.mensaje?.let { Text(it, color = Ambar, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }

            if (estado.filas.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Aún no hay registros.", fontWeight = FontWeight.SemiBold)
                    Text("Toca “Nuevo registro” para capturar una INE.", color = Gris, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(estado.filas, key = { it.uuid }) { FilaRegistro(it) }
                }
            }

            // Sin municipio y catálogos no se puede capturar: se descargan en la primera sincronización.
            if (estado.municipio == null) {
                Text(
                    "Primera vez: conéctate a internet y toca Sincronizar para descargar tu municipio y los catálogos.",
                    color = Ambar,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            Button(onClick = onNuevo, enabled = estado.municipio != null, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("+  Nuevo registro")
            }
        }
    }
}

@Composable
private fun Contador(etiqueta: String, valor: Int, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(valor.toString(), color = if (valor > 0) Paleta.GuindaClaro else Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(etiqueta, color = Paleta.Borde, fontSize = 11.sp)
    }
}

@Composable
private fun FilaRegistro(f: Fila) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Paleta.GuindaSuave), contentAlignment = Alignment.Center) {
                Text(f.nombre.take(1), fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(f.nombre, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                val seccion = f.seccion?.let { "Sección $it · " } ?: ""
                Text(seccion + FORMATO.format(Instant.ofEpochMilli(f.creadoMs)), color = Gris, fontSize = 12.sp)
                f.detalle?.let { Text(it, color = if (f.estado == Estado.ERROR) Rojo else Ambar, fontSize = 11.sp) }
            }
            val (texto, color) = when (f.estado) {
                Estado.ENVIADO -> "Guardado" to Acento
                Estado.PENDIENTE -> "Por subir" to Ambar
                Estado.DUPLICADO -> "Ya existía" to Ambar
                else -> "Rechazado" to Rojo
            }
            Text(texto, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
