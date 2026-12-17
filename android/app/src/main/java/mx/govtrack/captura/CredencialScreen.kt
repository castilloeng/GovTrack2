package mx.govtrack.captura

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Acento = Paleta.Guinda
private val Gris = Paleta.Gris

/** Miniatura de una foto guardada como JPEG (se decodifica reducida: no se carga la imagen completa). */
@Composable
fun Miniatura(jpeg: ByteArray, modifier: Modifier = Modifier) {
    val imagen = remember(jpeg) {
        val o = BitmapFactory.Options().apply { inSampleSize = 4 }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)?.asImageBitmap()
    }
    if (imagen != null) Image(imagen, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

/** Paso previo al formulario: foto del frente y del reverso de la INE, o captura manual sin OCR. */
@Composable
fun CredencialScreen(
    frente: ByteArray?,
    reverso: ByteArray?,
    avisoFrente: String? = null,
    avisoReverso: String? = null,
    onFrente: () -> Unit,
    onReverso: () -> Unit,
    onContinuar: () -> Unit,
    permitirManual: Boolean = false,
    onManual: () -> Unit,
    onCancelar: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    ) {
        TextButton(onClick = onCancelar) { Text("‹ Cancelar") }
        Text("Credencial (INE)", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Text(
            when {
                frente == null -> "PASO 1 DE 2 — TOMA EL FRENTE"
                reverso == null -> "PASO 2 DE 2 — TOMA EL REVERSO"
                else -> "LISTO — REVISA LAS FOTOS Y CONTINÚA"
            },
            color = Acento,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
        )
        Lado(1, "Frente de la INE", frente, activo = frente == null, aviso = avisoFrente, onClick = onFrente)
        Lado(2, "Reverso de la INE", reverso, activo = frente != null && reverso == null, habilitado = frente != null, aviso = avisoReverso, onClick = onReverso)

        Button(onClick = onContinuar, enabled = frente != null && reverso != null, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Text("Continuar")
        }
        if (permitirManual) TextButton(onClick = onManual, modifier = Modifier.fillMaxWidth()) { Text("Ingresar manualmente (sin OCR)", color = Gris) }
    }
}

@Composable
private fun Lado(numero: Int, titulo: String, foto: ByteArray?, activo: Boolean, habilitado: Boolean = true, aviso: String? = null, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(if (activo) 2.dp else 1.dp, if (activo) Acento else Paleta.Borde, RoundedCornerShape(14.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(if (habilitado) Acento else Paleta.Borde), contentAlignment = Alignment.Center) {
                Text(numero.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text(titulo, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
        }
        Box(
            Modifier.fillMaxWidth(0.78f).align(Alignment.CenterHorizontally).padding(top = 10.dp).aspectRatio(Marco.RELACION).clip(RoundedCornerShape(10.dp)).background(Paleta.Oscuro)
                .clickable(enabled = habilitado, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (foto != null) {
                Miniatura(foto, Modifier.fillMaxSize())
                Text("Toca para repetir", color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomCenter).background(Color(0x99000000)).fillMaxWidth().padding(4.dp), textAlign = TextAlign.Center)
            } else {
                Text(if (habilitado) "📷\nToca para tomar la foto" else "📷\nPendiente", color = Color.White, textAlign = TextAlign.Center, fontSize = 14.sp)
            }
        }
        if (aviso != null && foto != null) Text("$aviso Si es la credencial real, repite la foto con buena luz.", color = Paleta.Aviso, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (foto != null) (if (aviso != null) "⚠ Posible copia" else "✓ Leída") else "Cámara", color = if (aviso != null) Paleta.Aviso else Acento, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("Cámara del teléfono", color = Gris, fontSize = 12.sp)
        }
    }
}
