package mx.govtrack.captura

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.launch
import mx.govtrack.captura.data.Repositorio
import mx.govtrack.captura.data.Sesion
import mx.govtrack.captura.data.Sync

private enum class Paso { INICIO, CREDENCIAL, CAMARA_FRENTE, CAMARA_REVERSO, FORMULARIO, LECTURA }

class MainActivity : FragmentActivity() {
    // La app se abre bloqueada y se vuelve a bloquear si pasa más de un minuto en segundo plano.
    private val bloqueada = mutableStateOf(true)
    private var salioMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GovTrackTema { Raiz(bloqueada) } }
    }

    override fun onStop() {
        super.onStop()
        salioMs = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (salioMs > 0 && SystemClock.elapsedRealtime() - salioMs > 60_000) bloqueada.value = true
    }
}

/** Activación con código (una vez por teléfono) → desbloqueo con huella/PIN → la app. */
@Composable
private fun Raiz(bloqueada: MutableState<Boolean>) {
    val activa by Sesion.activa.collectAsState()
    if (!activa) {
        ActivacionScreen(onActivada = { bloqueada.value = false })
        return
    }
    val actividad = LocalContext.current as FragmentActivity
    var mensaje by remember { mutableStateOf<String?>(null) }
    var intento by remember { mutableIntStateOf(0) }
    // La app queda montada debajo del bloqueo para no perder una captura a medias.
    Box(Modifier.fillMaxSize()) {
        Aplicacion()
        if (bloqueada.value) {
            BloqueoScreen(mensaje = mensaje, onDesbloquear = { intento++ })
            LaunchedEffect(intento) {
                if (!Bloqueo.disponible(actividad)) {
                    mensaje = "Configura un PIN, patrón o huella en los ajustes del teléfono para usar la app."
                } else {
                    mensaje = null
                    Bloqueo.pedir(actividad, alDesbloquear = { bloqueada.value = false }, alFallar = { mensaje = it })
                }
            }
        }
    }
}

@Composable
private fun Aplicacion() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val estado by Repositorio.estado.collectAsState()

    var permiso by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    // Lado de la credencial que se quería fotografiar cuando faltaba el permiso.
    var ladoPendiente by remember { mutableStateOf<Paso?>(null) }
    val pedirPermiso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permiso = it }

    var paso by remember { mutableStateOf(Paso.INICIO) }
    var ocupado by remember { mutableStateOf(false) }
    // Lo que lleva la captura en curso. Las fotos viven solo en memoria hasta guardar el registro.
    var textoFrente by remember { mutableStateOf("") }
    var textoReverso by remember { mutableStateOf("") }
    var jpegFrente by remember { mutableStateOf<ByteArray?>(null) }
    var jpegReverso by remember { mutableStateOf<ByteArray?>(null) }
    var form by remember { mutableStateOf(Formulario()) }
    var analisisFrente by remember { mutableStateOf<Autenticidad.Resultado?>(null) }
    var analisisReverso by remember { mutableStateOf<Autenticidad.Resultado?>(null) }
    var catalogo by remember { mutableStateOf<CatalogoLocal?>(null) }
    var hayLectura by remember { mutableStateOf(false) }
    // true mientras se encadenan las dos fotos de una captura nueva (frente → reverso → formulario).
    var seguirFlujo by remember { mutableStateOf(false) }

    fun avisar(mensaje: String) = Toast.makeText(ctx, mensaje, Toast.LENGTH_LONG).show()

    // Al abrir la app: sincroniza en cuanto haya internet.
    LaunchedEffect(Unit) {
        Sync.programar(ctx)
        Repositorio.sincronizarAhora()
    }

    fun volverAlInicio() {
        textoFrente = ""
        textoReverso = ""
        jpegFrente = null
        jpegReverso = null
        analisisFrente = null
        analisisReverso = null
        form = Formulario()
        hayLectura = false
        ladoPendiente = null
        seguirFlujo = false
        paso = Paso.INICIO
    }

    fun abrirCamara(lado: Paso) {
        if (permiso) paso = lado else { ladoPendiente = lado; pedirPermiso.launch(Manifest.permission.CAMERA) }
    }

    fun procesar(bmp: Bitmap, frente: Boolean, alTerminar: (texto: String, jpeg: ByteArray, analisis: Autenticidad.Resultado?) -> Unit) {
        ocupado = true
        val jpeg = Imagen.aJpeg(bmp)
        // Avisa si parece una copia; si el análisis fallara, la captura sigue sin él.
        val analisis = runCatching { Autenticidad.desdeBitmap(bmp, frente) }.getOrNull()
        Ocr.leer(bmp) { resultado ->
            bmp.recycle()
            ocupado = false
            resultado.fold({ alTerminar(it, jpeg, analisis) }) { avisar("No se pudo leer el texto: ${it.message}") }
        }
    }

    // El frente leído, completado y corregido con el reverso (los datos que salen en los dos lados).
    fun conciliado() = Conciliacion.conciliar(IneParser.parseFrente(textoFrente), IneParser.parseReverso(textoReverso))

    fun abrirFormulario(conLectura: Boolean) {
        val cat = Repositorio.catalogoLocal()
        catalogo = cat
        hayLectura = conLectura
        val lectura = if (conLectura) conciliado() else null
        form = Formulario.desdeIne(lectura?.frente, cat, Repositorio.ultimos(), lectura?.problemas.orEmpty())
        paso = Paso.FORMULARIO
    }

    fun guardar() {
        val municipio = Repositorio.municipioActual()
        if (municipio == null) {
            avisar("Todavía no se conoce tu municipio. Conéctate a internet y toca Sincronizar.")
            return
        }
        try {
            val uuid = UUID.randomUUID().toString()
            val payload = form.payload(uuid, municipio.first, Instant.now())
            Repositorio.guardarRegistro(payload, form.nombreCompleto())
            jpegFrente?.let { Repositorio.guardarArchivo(uuid, "INE_FRENTE", it) }
            jpegReverso?.let { Repositorio.guardarArchivo(uuid, "INE_REVERSO", it) }
            Repositorio.guardarUltimos(form)
            Sync.programar(ctx)
            avisar("Registro guardado")
            volverAlInicio()
        } catch (e: IllegalStateException) {
            avisar("Revisa los datos: ${e.message}")
        }
    }

    // El botón atrás de Android sigue el flujo en vez de cerrar la app a medio capturar.
    BackHandler(enabled = paso != Paso.INICIO) {
        paso = when (paso) {
            Paso.CAMARA_FRENTE, Paso.CAMARA_REVERSO -> { seguirFlujo = false; Paso.CREDENCIAL }
            Paso.LECTURA -> Paso.FORMULARIO
            Paso.FORMULARIO -> if (hayLectura) Paso.CREDENCIAL else Paso.INICIO
            else -> { volverAlInicio(); Paso.INICIO }
        }
    }

    when (paso) {
        Paso.INICIO -> InicioScreen(
            estado = estado,
            // Va directo a la cámara del frente; al terminar sigue solo con el reverso y luego con el formulario.
            onNuevo = { volverAlInicio(); seguirFlujo = true; abrirCamara(Paso.CAMARA_FRENTE) },
            onSincronizar = { scope.launch { Repositorio.sincronizar() } },
        )

        Paso.CREDENCIAL -> CredencialScreen(
            frente = jpegFrente,
            reverso = jpegReverso,
            avisoFrente = analisisFrente?.takeIf { it.sospechosa }?.motivos?.firstOrNull(),
            avisoReverso = analisisReverso?.takeIf { it.sospechosa }?.motivos?.firstOrNull(),
            onFrente = { seguirFlujo = false; abrirCamara(Paso.CAMARA_FRENTE) },
            onReverso = { seguirFlujo = false; abrirCamara(Paso.CAMARA_REVERSO) },
            onContinuar = { abrirFormulario(conLectura = true) },
            permitirManual = estado.capturaManual,
            onManual = { jpegFrente = null; jpegReverso = null; abrirFormulario(conLectura = false) },
            onCancelar = { volverAlInicio() },
        )

        Paso.CAMARA_FRENTE, Paso.CAMARA_REVERSO -> if (!permiso) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("La app necesita la cámara para leer la credencial.", textAlign = TextAlign.Center)
                Button(onClick = { pedirPermiso.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Dar permiso de cámara")
                }
            }
        } else Vertical {
            val frente = paso == Paso.CAMARA_FRENTE
            CamaraScreen(
                titulo = if (frente) "1 de 2 · Frente de la credencial" else "2 de 2 · Reverso de la credencial",
                ayuda = if (frente) "Pon el INE dentro del marco, con buena luz y sin reflejos." else "Voltea el INE y llena el marco; deben verse completas las líneas con < < < de abajo.",
                ocupado = ocupado,
                reconoce = if (frente) Deteccion::frenteListo else Deteccion::reversoListo,
                onFoto = { bmp ->
                    procesar(bmp, frente) { texto, jpeg, analisis ->
                        if (frente) {
                            textoFrente = texto
                            jpegFrente = jpeg
                            analisisFrente = analisis
                            paso = if (seguirFlujo) Paso.CAMARA_REVERSO else Paso.CREDENCIAL
                        } else {
                            textoReverso = texto
                            jpegReverso = jpeg
                            analisisReverso = analisis
                            if (seguirFlujo) { seguirFlujo = false; abrirFormulario(conLectura = true) } else paso = Paso.CREDENCIAL
                        }
                    }
                },
                alFallar = { avisar(it) },
            )
        }

        Paso.FORMULARIO -> FormularioScreen(
            form = form,
            catalogo = catalogo,
            municipio = estado.municipio,
            frente = jpegFrente,
            reverso = jpegReverso,
            hayLectura = hayLectura,
            avisosFotos = listOfNotNull(
                analisisFrente?.takeIf { it.sospechosa }?.let { "Frente: " + it.motivos.filter { m -> m != Autenticidad.MOTIVO_REFLEJO }.joinToString(" ") },
                analisisReverso?.takeIf { it.sospechosa }?.let { "Reverso: " + it.motivos.filter { m -> m != Autenticidad.MOTIVO_REFLEJO }.joinToString(" ") },
            ),
            onCambio = { form = it },
            onGuardar = { guardar() },
            onVerLectura = { paso = Paso.LECTURA },
            onVolver = { paso = if (hayLectura) Paso.CREDENCIAL else Paso.INICIO },
        )

        Paso.LECTURA -> ResultadoScreen(textoFrente = textoFrente, textoReverso = textoReverso, conciliacion = if (textoFrente.isNotBlank()) conciliado().let { c -> c.notas + c.problemas.values.map { "⚠ $it" } } else emptyList(), analisis = listOfNotNull(analisisFrente?.let { "Frente: " + it.resumen() + it.motivos.joinToString("") { m -> "\n  · $m" } }, analisisReverso?.let { "Reverso: " + it.resumen() + it.motivos.joinToString("") { m -> "\n  · $m" } }), onVolver = { paso = Paso.FORMULARIO })
    }

    // Tras conceder el permiso, se abre la cámara que se había pedido.
    LaunchedEffect(permiso) {
        val lado = ladoPendiente
        if (permiso && lado != null) { ladoPendiente = null; paso = lado }
    }
}

/** Fija la pantalla en vertical mientras se muestra la cámara y la libera al salir. */
@Composable
private fun Vertical(contenido: @Composable () -> Unit) {
    val actividad = LocalContext.current as FragmentActivity
    DisposableEffect(Unit) {
        actividad.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { actividad.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    contenido()
}
