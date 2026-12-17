package mx.govtrack.captura

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Colores institucionales de Morena: el guinda. Son los mismos del tema "guinda" del sitio web
 * (diseno/DISENO.md, sección 6), para que la app y el sitio se vean iguales. Para cambiar la identidad visual
 * basta con tocar estos valores.
 */
object Paleta {
    val Guinda = Color(0xFF7A1F3D) // --accent: botones, enlaces, acentos
    val GuindaOscuro = Color(0xFF5A162D) // --accent-hover
    val GuindaSuave = Color(0xFFF5E4EA) // --accent-soft: fondos suaves, chips seleccionados
    val GuindaClaro = Color(0xFFE8A3B9) // sobre fondo oscuro
    val Oscuro = Color(0xFF24121A) // --side-bg: tarjetas y marcos oscuros
    val Fondo = Color(0xFFF8F5F6)
    val Borde = Color(0xFFD9C9CF)
    val Gris = Color(0xFF6B6266)
    val Aviso = Color(0xFF8A3D12) // --warn-fg
    val Error = Color(0xFFB3261E)
    val Bloqueado = Color(0xFFE6EEF7) // campos de solo lectura (datos de la INE): azul tenue, no parece error
    val BordeBloqueado = Color(0xFFC3D2E4)
    val Exito = Color(0xFF1F7A4D)
}

private val Esquema = lightColorScheme(
    primary = Paleta.Guinda,
    onPrimary = Color.White,
    primaryContainer = Paleta.GuindaSuave,
    onPrimaryContainer = Paleta.GuindaOscuro,
    secondary = Paleta.GuindaOscuro,
    onSecondary = Color.White,
    secondaryContainer = Paleta.GuindaSuave,
    onSecondaryContainer = Paleta.GuindaOscuro,
    tertiary = Paleta.Guinda,
    background = Paleta.Fondo,
    onBackground = Paleta.Oscuro,
    surface = Color.White,
    onSurface = Paleta.Oscuro,
    surfaceVariant = Paleta.GuindaSuave,
    onSurfaceVariant = Paleta.Gris,
    surfaceTint = Paleta.Guinda,
    surfaceContainerHighest = Paleta.GuindaSuave,
    surfaceContainerHigh = Color.White, // diálogos
    surfaceContainer = Color.White,
    outline = Paleta.Gris,
    outlineVariant = Paleta.Borde,
    error = Paleta.Error,
)

@Composable
fun GovTrackTema(contenido: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Esquema, content = contenido)
}
