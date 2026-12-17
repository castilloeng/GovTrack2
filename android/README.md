# GovTrack Captura (Android)

App de captura en campo: el líder fotografía el frente y el reverso de la INE, el celular lee los datos con OCR (ML Kit, sin conexión) y se registra al ciudadano en el padrón de GovTrack. Kotlin + Jetpack Compose, CameraX, SQLite local y WorkManager. `applicationId`: `mx.govtrack.captura`.

Proyecto Gradle independiente, fuera de `web/` para que sus cambios no disparen deploys de Cloudflare. El contexto general y las decisiones están en el [`CLAUDE.md`](../CLAUDE.md) de la raíz (sección "App móvil y padrón de ciudadanos").

## Requisitos

- JDK 21 y Android SDK (compileSdk 36, minSdk 26). La ruta del SDK va en `local.properties` (`sdk.dir=...`).
- Celular físico con depuración USB (no se usa emulador).

## `local.properties` (no se versiona)

```properties
sdk.dir=D\:\\Usuarios\\rosain\\AppData\\Local\\Android\\Sdk
govtrack.url=http://localhost:5173
govtrack.token=<JWT>
```

- `govtrack.url`: servidor al que sincroniza (en producción, `https://govtrack.rosain.workers.dev`).
- `govtrack.token`: JWT de un usuario con rol LIDER. El login de la app está pendiente a propósito; por ahora el token se genera en `web/` con `node scripts/token_movil.mjs <usuario_id> [dias]`.

## Compilar, probar e instalar

```bash
cd android
./gradlew testDebugUnitTest      # pruebas unitarias (parser de INE, marco, detección, formulario)
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Probar contra el servidor local

`adb reverse` entra por `127.0.0.1`, así que Vite debe escuchar en IPv4:

```bash
cd web && npx vite --host 127.0.0.1
adb reverse tcp:5173 tcp:5173
```

Solo el build debug permite http a localhost (`app/src/debug/`).

## Flujo

1. **Inicio**: contadores (hoy y semana), estado de conexión, registros por subir y lista de a quién registró. "Nuevo registro" se habilita cuando la app ya conoce el municipio (primera sincronización).
2. **Cámara frente → cámara reverso**: en vertical, con marco del tamaño de una credencial. Enfoca sola y toma la foto automáticamente al reconocer la credencial (CURP válida en el frente, líneas MRZ en el reverso); también hay botón manual. Al terminar abre el formulario.
3. **Formulario "Revisar y guardar"**: los datos leídos de la INE son de solo lectura; solo la sección es editable (por pruebas). Colonia y casilla salen del catálogo. Obligatorios: nombre, apellido paterno, sexo, teléfono (10 dígitos), ocupación, sección y aviso de privacidad.
4. **Guardar**: queda PENDIENTE en la base local y se sincroniza cuando hay internet (ENVIADO, DUPLICADO por CURP/clave, o ERROR). Las fotos se suben después y se borran del teléfono.

## Estructura (`app/src/main/java/mx/govtrack/captura/`)

| Archivo | Función |
|---|---|
| `IneParser.kt`, `Deteccion.kt`, `Ocr.kt`, `Marco.kt` | Lectura de la INE, detección para la foto automática, recorte al marco |
| `Formulario.kt`, `Catalogo.kt`, `Aviso.kt` | Reglas del formulario, catálogos y sugerencia de colonia, aviso de privacidad |
| `data/` | `Api.kt` (HTTP), `Bd.kt` (SQLite), `Repositorio.kt`, `Sync.kt` (WorkManager) |
| `*Screen.kt`, `Tema.kt`, `MainActivity.kt` | Pantallas y tema (guinda `#7A1F3D`, objeto `Paleta`) |

## Pendiente

- Login de la app (a propósito, por ahora se usa un token).
- GPS, fotos opcionales (ciudadano, domicilio, fachada) y firma.
- Sustituir el texto **provisional** del aviso de privacidad (`Aviso.kt`) por el oficial.
- Bloquear también la sección cuando terminen las pruebas.
