package mx.govtrack.captura

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as TamanoCompose
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

private val Detectada = Color(0xFF3DDC97)

/**
 * Cámara en vertical con un marco del tamaño de una credencial (85.6 x 54 mm) en el centro. La foto que entrega ya
 * está recortada a ese marco (más un pequeño margen). Es un Bitmap en memoria; no se escribe nada en disco.
 *
 * Captura automática: si se pasa [reconoce], la cámara analiza cuadros en vivo con el OCR y, cuando [reconoce] da
 * true [Deteccion.CUADROS_SEGUIDOS] veces seguidas (credencial enfocada, completa y quieta), toma la foto sola.
 * El botón de la cámara sigue sirviendo para tomarla a mano, y "Auto" apaga la automática.
 */
@Composable
fun CamaraScreen(
    titulo: String,
    esFrente: Boolean,
    ayuda: String,
    ocupado: Boolean,
    reconoce: ((String) -> Boolean)?,
    onFoto: (Bitmap) -> Unit,
    alFallar: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val actividad = ctx as ComponentActivity
    val principal = remember { Handler(Looper.getMainLooper()) }
    val trabajo = remember { Executors.newSingleThreadExecutor() }
    val trabajoAnalisis = remember { Executors.newSingleThreadExecutor() }
    val vista = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val captura = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    val analisis = remember {
        ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }
    var camara by remember { mutableStateOf<Camera?>(null) }
    var linterna by remember { mutableStateOf(false) }
    // Si no se pudo alinear la vista con la foto (ViewPort), no se puede recortar al marco.
    var alineada by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(reconoce != null) }
    // 0 = buscando la credencial, 1 = detectada (se está confirmando que está quieta).
    var deteccion by remember { mutableIntStateOf(0) }

    val ocupadoAhora by rememberUpdatedState(ocupado)
    val reconoceAhora by rememberUpdatedState(reconoce)
    val autoAhora by rememberUpdatedState(auto)
    val disparada = remember { AtomicBoolean(false) }
    val analizando = remember { AtomicBoolean(false) }

    fun tomarFoto() {
        captura.targetRotation = vista.display?.rotation ?: Surface.ROTATION_0
        // Zona de la imagen que corresponde al marco dibujado.
        val marco = if (alineada) Marco.conMargen(Marco.fracciones(vista.width.toFloat(), vista.height.toFloat())) else null
        captura.takePicture(
            trabajo,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val resultado = try {
                        Result.success(Imagen.aBitmap(image, marco))
                    } catch (e: Throwable) {
                        Result.failure(e)
                    } finally {
                        image.close()
                    }
                    principal.post {
                        resultado.fold({ onFoto(it) }, { alFallar("No se pudo procesar la foto: ${it.message}") })
                        disparada.set(false)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    principal.post {
                        alFallar("No se pudo tomar la foto: ${exception.message}")
                        disparada.set(false)
                    }
                }
            },
        )
    }

    DisposableEffect(Unit) {
        val futuro = ProcessCameraProvider.getInstance(ctx)
        var proveedor: ProcessCameraProvider? = null

        // Cuadros en vivo: se pasan por el OCR unas 2-3 veces por segundo, sin encimar análisis.
        var ultimoMs = 0L
        var seguidos = 0
        analisis.setAnalyzer(trabajoAnalisis) { imagen ->
            val ahora = SystemClock.elapsedRealtime()
            val valida = reconoceAhora
            if (valida == null || !autoAhora || ocupadoAhora || disparada.get() || analizando.get() || ahora - ultimoMs < 350) {
                imagen.close()
                return@setAnalyzer
            }
            ultimoMs = ahora
            val bmp = try {
                Imagen.aBitmap(imagen, Marco.fracciones(vista.width.toFloat(), vista.height.toFloat()))
            } catch (e: Throwable) {
                null
            } finally {
                imagen.close()
            }
            if (bmp == null) return@setAnalyzer
            analizando.set(true)
            Ocr.leer(bmp) { resultado ->
                bmp.recycle()
                analizando.set(false)
                val bueno = resultado.getOrNull()?.let(valida) == true
                seguidos = if (bueno) seguidos + 1 else 0
                deteccion = if (bueno) 1 else 0
                if (seguidos >= Deteccion.CUADROS_SEGUIDOS && disparada.compareAndSet(false, true)) {
                    seguidos = 0
                    vista.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    tomarFoto()
                }
            }
        }

        futuro.addListener({
            try {
                val p = futuro.get()
                proveedor = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(vista.surfaceProvider) }
                p.unbindAll()
                // El ViewPort hace que la foto abarque exactamente lo que se ve en pantalla; así el marco dibujado
                // corresponde a una zona conocida de la imagen y se puede recortar a ella.
                vista.doOnLayout {
                    try {
                        val puerto = vista.viewPort
                        val grupo = UseCaseGroup.Builder().addUseCase(preview).addUseCase(captura).addUseCase(analisis)
                            .apply { puerto?.let { setViewPort(it) } }.build()
                        alineada = puerto != null
                        camara = p.bindToLifecycle(actividad, CameraSelector.DEFAULT_BACK_CAMERA, grupo)
                    } catch (e: Exception) {
                        alFallar("No se pudo abrir la cámara: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                alFallar("No se pudo abrir la cámara: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            analisis.clearAnalyzer()
            proveedor?.unbindAll()
            trabajo.shutdown()
            trabajoAnalisis.shutdown()
        }
    }

    // Enfoque automático sobre el marco, sin que el usuario haga nada: al abrir la cámara y cada pocos segundos mientras
    // no se haya reconocido la credencial, se pide enfocar y medir la luz en el centro del marco (donde va la credencial).
    // Tocar la pantalla también enfoca ahí, pero no hace falta.
    LaunchedEffect(camara) {
        val c = camara ?: return@LaunchedEffect
        fun enfocar(x: Float, y: Float) {
            if (vista.width == 0 || vista.height == 0) return
            val punto = vista.meteringPointFactory.createPoint(x, y)
            val accion = FocusMeteringAction.Builder(punto, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration(3, TimeUnit.SECONDS) // pasado ese tiempo vuelve al enfoque continuo
                .build()
            c.cameraControl.startFocusAndMetering(accion)
        }
        vista.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                enfocar(ev.x, ev.y)
                v.performClick()
            }
            true
        }
        while (true) {
            val m = Marco.fracciones(vista.width.toFloat().coerceAtLeast(1f), vista.height.toFloat().coerceAtLeast(1f))
            if (!ocupadoAhora && !disparada.get() && deteccion == 0) {
                enfocar((m.izq + m.der) / 2f * vista.width, (m.arriba + m.abajo) / 2f * vista.height)
            }
            delay(2500)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { vista }, modifier = Modifier.fillMaxSize())

        // Marco de credencial: lo de afuera se oscurece porque la foto se recorta a este marco.
        // Se pone verde cuando la credencial se reconoce.
        val colorMarco = if (auto && deteccion == 1) Detectada else Color.White
        Canvas(Modifier.fillMaxSize()) {
            val f = Marco.fracciones(size.width, size.height)
            val origen = Offset(f.izq * size.width, f.arriba * size.height)
            val tamano = TamanoCompose((f.der - f.izq) * size.width, (f.abajo - f.arriba) * size.height)
            val radio = CornerRadius(18f, 18f)
            val hueco = Path().apply { addRoundRect(RoundRect(origen.x, origen.y, origen.x + tamano.width, origen.y + tamano.height, radio)) }
            clipPath(hueco, clipOp = ClipOp.Difference) { drawRect(Color(0x99000000)) }
            drawRoundRect(color = colorMarco, topLeft = origen, size = tamano, cornerRadius = radio, style = Stroke(width = if (deteccion == 1 && auto) 9f else 5f))
        }

        Column(
            Modifier.fillMaxWidth().systemBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth().background(if (esFrente) Color(0xFF1E5AA8) else Color(0xFF8A1538), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(titulo, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (esFrente) "FRENTE" else "REVERSO", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                }
                // Dibujo de la credencial por el lado que toca: foto y nombre (frente) o código de barras y líneas < < < (reverso).
                Canvas(Modifier.size(width = 72.dp, height = 46.dp)) {
                    drawRoundRect(Color.White, cornerRadius = CornerRadius(8f, 8f))
                    val w = size.width
                    val h = size.height
                    val tinta = Color(0xFF444444)
                    if (esFrente) {
                        drawCircle(tinta, radius = h * 0.22f, center = Offset(w * 0.25f, h * 0.42f))
                        for (i in 0..2) drawRect(tinta, Offset(w * 0.5f, h * (0.2f + i * 0.2f)), TamanoCompose(w * 0.38f, h * 0.08f))
                    } else {
                        for (i in 0 until 14) drawRect(tinta, Offset(w * (0.08f + i * 0.04f), h * 0.12f), TamanoCompose(if (i % 3 == 0) 5f else 2.5f, h * 0.3f))
                        for (i in 0..2) drawRect(tinta, Offset(w * 0.08f, h * (0.55f + i * 0.13f)), TamanoCompose(w * 0.84f, h * 0.06f))
                    }
                }
            }
            Text(
                ayuda,
                color = Color.White,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 4.dp),
            )
            if (reconoce != null) {
                Text(
                    when {
                        !auto -> "Foto automática apagada: toca el botón blanco"
                        deteccion == 1 -> "Credencial detectada. No te muevas…"
                        else -> "Buscando la credencial…"
                    },
                    color = if (auto && deteccion == 1) Detectada else Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        // Abajo: un renglón con los interruptores (linterna y foto automática) y, debajo, el obturador solo y centrado.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().systemBarsPadding().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color(0x66000000), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Interruptor("Linterna", linterna) {
                    linterna = it
                    camara?.cameraControl?.enableTorch(it)
                }
                if (reconoce != null) Interruptor("Foto automática", auto) { auto = it; deteccion = 0 }
            }

            // Obturador: aro blanco con disco al centro (el de cualquier cámara); se atenúa mientras no puede disparar.
            val puedeDisparar = !ocupado && camara != null
            Box(
                Modifier.padding(top = 16.dp).size(84.dp).alpha(if (puedeDisparar) 1f else 0.4f).border(5.dp, Color.White, CircleShape).padding(8.dp)
                    .clip(CircleShape).background(Color.White)
                    .clickable(enabled = puedeDisparar, onClickLabel = "Tomar foto") { if (disparada.compareAndSet(false, true)) tomarFoto() },
            )
        }

        if (ocupado) {
            Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Text("Leyendo la credencial…", color = Color.White, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}

/** Interruptor con su nombre al lado, para la barra de la cámara (texto blanco sobre fondo oscuro). */
@Composable
private fun Interruptor(nombre: String, activo: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(nombre, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(end = 8.dp))
        Switch(checked = activo, onCheckedChange = alCambiar)
    }
}
