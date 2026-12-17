# GovTrack

Sistema para gestionar el equipo de promoción por municipio y sección electoral (coordinadores de sección, líderes territoriales y promotores), el padrón de promovidos capturado desde la app y los resultados electorales por casilla. (La app de escritorio, que sigue en el repo, usa el modelo anterior de operadores y enlaces.)

El repositorio contiene:

- **`desktop/`**: la app de escritorio actual (Electron + better-sqlite3). Es la versión en uso.
- **`web/`**: el rediseño para la nueva **versión web**. Está en construcción y todavía no reemplaza a la app de escritorio.
- **`android/`**: la app Android de captura de ciudadanos (INE con OCR). Ver la sección "App móvil y padrón de ciudadanos" y `android/README.md`.
- **`diseno/`**: la guía de diseño de la versión web (`DISENO.md`) y el respaldo de las pantallas aprobadas. Está fuera de `web/` para que modificarla no dispare un deploy en Cloudflare.

## App de escritorio (`desktop/`)

- Es un proyecto independiente con su propio `package.json` y `node_modules`. Se ejecuta con `cd desktop && npm start`. La entrada es `desktop/main.js`, las vistas están en `desktop/view/*.html` y la lógica en `desktop/js/*.js`.
- `desktop/Update.sh` hace `git pull` y `npm install` dentro de `desktop/`.
- Acceso a datos: `desktop/js/ipcHandlers.js` (handlers IPC) y `desktop/js/db.js` (crea las tablas y aplica migraciones simples al arrancar).
- La base es `desktop/db/GovTrackDB.db` (SQLite). No se versiona y **sus datos son de prueba**.
- `better-sqlite3` está compilado para la ABI de Electron, así que no se puede cargar con `node` directamente. Para inspeccionar la BD usa Python (`sqlite3`) o el CLI `sqlite3`.
- Las tablas actuales y su significado real (los nombres son engañosos):

  | Tabla | Qué es realmente |
  |---|---|
  | `Contacto` | Padrón de personas (operadores **y** enlaces). |
  | `ContactoDet` | **Asignación de un operador** a una sección + colonia. `NUM_PERSONAS` son las personas que se compromete a movilizar en esa colonia **en la siguiente elección** (meta, no lo que movilizó). `OPERADOR_ENLACE1/2` son sus **enlaces** (no operadores). Si enlace1 = enlace2, significa que tiene un solo enlace. |
  | `Seccion2` | En realidad son **casillas**: una fila por casilla (B, C1, E1…), con su lista nominal (`LN`) y los votos por partido en JSON (`PARTIDOS`). |
  | `Colonias` | Relación colonia ↔ sección. Una colonia puede repetirse en varias secciones. |

## `web/`: nueva versión web (rediseño)

### En qué consiste

Se va a pasar de la app de escritorio a una **aplicación web multiusuario** sobre **Cloudflare (Workers + D1)**. El primer paso fue rediseñar el modelo de datos, porque el de escritorio tiene estos problemas (**el sitio ya no usa operadores, enlaces ni asignaciones**: ver "Estructura de promovidos"):

- No tiene llaves primarias ni foráneas; las tablas se relacionan por texto libre.
- Los datos están duplicados (nombre y teléfono de los enlaces se copian en cada asignación).
- Los números se guardan como texto, y los votos van en JSON con partidos fijos.
- Solo admite una elección.
- `MUNICIPIO` se guarda como texto en cada tabla, con `TAPACHULA` fijo en el código.

### Estructura del directorio

`web/` es un proyecto independiente (su propio `package.json` y `node_modules`) y es **la raíz del despliegue en Cloudflare**; no depende de nada del resto del repo.

```
web/
├── src/                 # Frontend React (TypeScript)
├── worker/             # Worker: API con Hono bajo /api/* (index.ts, auth.ts, comun.ts, geografia.ts, panel.ts, usuarios.ts, dispositivos.ts, integrantes.ts, ciudadanos.ts, openapi.ts)
├── scripts/            # Utilidades locales (p. ej. seed_desde_desktop.py)
├── migrations/          # Migraciones D1 (0001_esquema_inicial.sql = esquema completo)
├── index.html           # Entrada de Vite
├── vite.config.ts       # Vite + @cloudflare/vite-plugin (dev local con runtime de Workers)
├── wrangler.jsonc       # Config del Worker: assets SPA, binding D1 "DB"
└── tsconfig.json
```

Stack: **React + Vite + TypeScript** en el frontend; **Hono** en el Worker; **D1** como BD. Un solo Worker sirve el build de React (assets estáticos, modo SPA) y la API (`run_worker_first: ["/api/*"]`), así que no hay CORS ni dominios separados.

### Diseño de la interfaz

- **Toda interfaz web nueva debe seguir [`diseno/DISENO.md`](diseno/DISENO.md)**: layout, tokens, componentes, consideraciones por pantalla, tema configurable (azul, verde, naranja o guinda) y soporte para celular y iPad.
- Los diseños aprobados están en `diseno/pantallas/*.dc.html`. Son maquetas HTML de referencia, no código que se importe. El lienzo original es https://claude.ai/artifact/NCEy3bEPtkJDFBemoG8SJs
- Los diseños aprobados no se modifican. Si hace falta un patrón nuevo, se documenta primero en `DISENO.md`.

### Comandos (ejecutar dentro de `web/`)

```bash
npm install
npm run db:migrate:local    # aplica migrations/ a la D1 local (.wrangler/)
npm run dev                 # http://localhost:5173 (React + Worker + D1 local)
npm run build               # tsc + vite build
npm run deploy              # build + wrangler deploy (publica en Cloudflare)
```

- `migrations/` sigue la convención de `wrangler d1 migrations`. Los archivos se numeran (`NNNN_descripcion.sql`) y **no se editan una vez aplicados en D1 remoto**: cualquier cambio va en una migración nueva.
- Los datos de prueba locales se cargan con `npx wrangler d1 execute govtrack --local --command "..."`, no como migraciones.
- Para cargar en la D1 local los datos de la app de escritorio (secciones, colonias, casillas, resultados, personas, enlaces y asignaciones):
  ```bash
  python scripts/seed_desde_desktop.py > .wrangler/seed.sql
  npx wrangler d1 execute govtrack --local --file .wrangler/seed.sql
  ```
  El SQL borra antes esas tablas (no toca `usuario` ni `configuracion`). Crea el proceso 2024 con la elección de Ayuntamiento.
- La BD remota `govtrack` ya existe en Cloudflare (su `database_id` está en `wrangler.jsonc`). El binding se llama `DB` (el Worker usa `c.env.DB`); no cambiarlo aunque `wrangler d1 create` sugiera otro nombre.
- `.claude/launch.json` (en la raíz del repo) define el servidor `govtrack-web` para la vista previa.

### Publicación en Cloudflare

- **URL de producción**: https://govtrack.rosain.workers.dev/ (verificado el 2026-10-09: `/`, `/api/health` y `/api/municipios` responden 200).
- **Tipo de proyecto**: **Worker** con assets estáticos (Workers Builds conectado a GitHub). **No usar Cloudflare Pages**:
  - Pages no ejecuta `worker/index.ts`.
  - `vite build` deja el frontend en `dist/client/` y el Worker en `dist/govtrack/`.
  - Un intento previo en `govtrack.pages.dev` daba 404 por ambas razones.
- **Configuración en el panel** (Workers & Pages → govtrack → Settings → Build):
  | Campo | Valor |
  |---|---|
  | Repositorio / rama | `castilloeng/GovTrack2` / `main` |
  | Worker name | `govtrack` (debe coincidir con `name` en `wrangler.jsonc`) |
  | Root directory (Path) | `web` |
  | Build command | `npm run build` |
  | Deploy command | `npx wrangler deploy` |
  | Non-production deploy command | `npx wrangler versions upload` |
  | Build watch paths | Include: `web/*` · Exclude (recomendado): `web/**/*.md` |
- **Flujo**: cada push a `main` que toque `web/` dispara build y deploy automáticos. Los cambios en `desktop/`, `diseno/` o `CLAUDE.md` no publican nada. Alternativa manual: `npm run deploy` desde `web/`.
- **Base de datos**: el binding de D1 (`DB` → `govtrack`) se toma de `wrangler.jsonc`, no se configura en el panel.
- **Estado remoto (2026-12-17)**: migraciones `0001` a `0007` aplicadas (la `0007` también quedó aplicada el 2026-12-17); bucket R2 `govtrack-archivos` creado y enlazado; sitio desplegado con login por código, fotos por CURP y la pantalla `/equipo`. En producción aún **no hay líderes ni equipo dado de alta**. La app instalada en el teléfono de Rosain apunta a producción (`android/local.properties` → `govtrack.url`).
- **Migraciones**: **no** se aplican en el deploy. Tras agregar una migración nueva, correr `npm run db:migrate:remote` desde `web/`.
  - La BD remota tiene aplicada la `0001` y contiene los municipios de prueba TAPACHULA y CACAHOATAN. También tiene aplicada la `0002_configuracion.sql` (tema `verde`). El 2026-10-09 se cargaron los catálogos de prueba de la app de escritorio con `seed_desde_desktop.py --solo-catalogos` (209 secciones, 1,116 colonias, 290 casillas con resultados, proceso 2024 / Ayuntamiento); no tiene personas ni asignaciones.
- **Secretos del Worker** (`npx wrangler secret put <NOMBRE>`): `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` y `SESSION_SECRET` (cadena aleatoria larga que firma las cookies de sesión; cambiarla cierra todas las sesiones). Si falta alguno, el login redirige a `/login?error=config`.
- **Seguridad**: toda la API exige sesión salvo `/api/health`, `GET /api/configuracion` y `/api/auth/*`.

### Modelo de datos (resumen)

- **Geografía**: `municipio`, `seccion`, `colonia` y `seccion_colonia` (relación N:M).
- **Electoral**: `proceso_electoral` → `eleccion` (cargo). Las casillas y la lista nominal pertenecen al proceso (las elecciones concurrentes comparten casillas). Los votos se guardan en `resultado (casilla, eleccion, partido)` y se admiten varias elecciones.
- **Equipo de promoción** (lo único que usa el sitio como estructura): `integrante` (coordinador de sección, líder territorial, promotor; `superior_id`) e `integrante_seccion` (migración `0007`: las **secciones** de cada coordinador de sección, una o varias; una sección tiene un solo coordinador). Ver "Estructura de promovidos".
- **Fuera de uso**: `persona`, `operador_enlace`, `operador_asignacion` y las vistas `v_asignacion` / `v_votos_seccion` siguen en la BD (migración `0001`) pero el sitio y la API ya no las leen ni escriben. No se borraron para no hacer una migración destructiva; en producción no tienen datos. `seed_desde_desktop.py` solo sirve ya para los catálogos (`--solo-catalogos`).
- **Acceso**: `usuario` con roles `ADMIN`, `CAPTURISTA` y `CONSULTA`. `usuario_municipio` limita qué municipios ve cada usuario (ADMIN ve todos). `importacion` es la bitácora de cargas desde Excel.
- **Configuración**: `configuracion (clave, valor)` guarda ajustes globales del sitio: el tema de color (`tema`, migración `0002`). (`partido_propio` y `efectividad` eran de Prioridad y ya no se usan.)

### Decisiones tomadas

- **Motor**: Cloudflare D1 (dialecto SQLite). No hay ENUM; los catálogos cerrados se validan con `CHECK`. Las fechas se guardan como texto ISO-8601 UTC. D1 aplica las FK por defecto.
- **Autenticación**: con **Google** (OpenID Connect).
  1. El ADMIN da de alta al usuario por email.
  2. En el primer login se guarda `google_sub` y a partir de entonces se identifica por ese valor.
  3. Solo entra quien esté dado de alta y activo, y con el email verificado por Google.
  4. No se guardan contraseñas.
- **Borrado lógico** (`deleted_at`) en `integrante` y `ciudadano`. Las unicidades (teléfono, CURP, clave de elector) solo aplican a los registros activos.
- **Fuera de alcance**: coaliciones, candidaturas comunes, votos nulos y candidatos no registrados.
- **Datos actuales**: son de prueba, así que no hace falta una migración cuidadosa de `ContactoDet` y `Contacto`. Los catálogos (secciones, colonias, casillas) sí pueden cargarse desde el SQLite actual o desde Excel.

### Login con Google (`web/worker/auth.ts`)

- Flujo OpenID Connect "authorization code": `GET /api/auth/login?volver=` → Google → `GET /api/auth/callback` → cookie de sesión `gt_sesion` (JWT HS256 firmado con `SESSION_SECRET`, HttpOnly, 7 días) → redirige a `volver`. `POST /api/auth/logout` la borra.
- El callback valida `state` y `nonce` (cookie `gt_oauth`), `aud`, `iss`, `exp` y `email_verified`. Busca al usuario por `google_sub` o, en el primer login, por email (y guarda `google_sub`). Si falla redirige a `/login?error=` (`sin-acceso`, `inactivo`, `no-verificado`, `cancelado`, `estado`, `google`, `config`) y la pantalla muestra el mensaje.
- `usuarioActual()` (`web/worker/comun.ts`) lee la cookie y vuelve a consultar `usuario` (solo activos) en cada petición. En local, si no hay sesión, usa `USUARIO_PRUEBA_EMAIL` de `web/.dev.vars` (comentarlo para probar el login real). Ya **no** se acepta el header `Cf-Access-Authenticated-User-Email`.
- Frontend: cualquier 401 de `api()` lleva a `/login?volver=…`; el avatar cierra sesión.
- Credenciales OAuth (Google Cloud Console, tipo "Aplicación web"):
  - **Client ID** (público): `724223285890-cvqfva03vnt7ukgel0ak3taja7tj6d15.apps.googleusercontent.com`
  - **Client secret**: **no se versiona**. En local está en `web/.dev.vars` (`GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `SESSION_SECRET`); en producción, como secretos del Worker.
  - **URIs de redireccionamiento autorizados**: `https://govtrack.rosain.workers.dev/api/auth/callback` y `http://localhost:5173/api/auth/callback` (el puerto local debe coincidir).

### Pendiente

- Carga de catálogos desde Excel (desde el SQLite de escritorio ya existe `web/scripts/seed_desde_desktop.py`).
- Conectar el resto del frontend a la API. **Secciones y colonias** (`/secciones`, `/colonias`, `/secciones/:numero`), **Panel** (`/`), **Usuarios** (`/usuarios`), **Coordinadores y promotores** (`/equipo`) y los selectores de municipio y proceso ya usan la API; Importar sigue con los datos de ejemplo de `web/src/datos.ts`. El ruteo es un router mínimo propio (`web/src/router.tsx`) sobre la History API.
- **Quitado (2026-12-17)**: las pantallas Operadores y enlaces, Asignaciones y Prioridad, y sus APIs (`estructura.ts`, `prioridad.ts`, `/api/partidos`, `PATCH /api/configuracion`). Los PDF/maquetas de `diseno/pantallas/` de esas pantallas quedan solo como referencia histórica.

### Documentación de la API (OpenAPI)

- **Toda ruta de la API que se cree o modifique se documenta en `web/worker/openapi.ts` en el mismo cambio**: ruta, método, parámetros, cuerpo, respuestas (incluidos los errores) y esquemas. Si se elimina una ruta, se quita también de la especificación.
- La especificación (OpenAPI 3.1) se sirve en `GET /api/openapi.json` y se consulta en **Administración → API** (`/api-docs`, solo ADMIN), que permite descargarla.
- `/api/openapi.json` compara la especificación con las rutas registradas en el Worker (`app.routes`) y lista las que faltan en `x-sin-documentar`; la pantalla las muestra como alerta. Antes de terminar un cambio a la API, verifica que esa lista esté vacía.
- Para validarla: `npx @redocly/cli lint http://localhost:5173/api/openapi.json` (o sobre un archivo descargado).

### API del panel (`web/worker/panel.ts`)

- `GET /api/municipios/:mid/panel?proceso=`: secciones y secciones con coordinador, coordinadores, líderes, promotores, promovidos registrados (`ciudadanos`), lista nominal y la votación total de cada elección del proceso. El panel muestra Ayuntamiento (o la primera elección con votos), los 3 partidos más votados más "Otros", y la participación sobre la lista nominal de las casillas con resultados.
- `GET /api/municipios/:mid/actividad?limite=`: altas y bajas del equipo e importaciones, la más reciente primero.
- La tabla "Coordinadores por sección" usa `GET /api/municipios/:mid/secciones` con `?filtro=sin-coordinador`; cobertura = promovidos registrados / lista nominal de la sección.

### API de usuarios (`web/worker/usuarios.ts`)

- Solo ADMIN: `GET /api/usuarios` (sin paginar; `?q=` nombre o email, `?estado=activos|inactivos`), `POST /api/usuarios` (`{ email, nombre, rol, municipios }`) y `PATCH /api/usuarios/:id` (campos presentes, más `activo`; `municipios` reemplaza la lista).
- No hay DELETE: los usuarios se desactivan (`importacion` y `created_by` los referencian). `usuarioActual()` solo acepta activos, así que desactivar corta la sesión en la siguiente petición.
- Reglas: CAPTURISTA y CONSULTA necesitan al menos un municipio (ADMIN no guarda lista); el email solo cambia mientras no haya entrado (`google_sub` nulo); el ADMIN no cambia su propio rol ni se desactiva, y siempre queda un ADMIN activo.
- **Captura manual en la app** (migración `0006`, `usuario.captura_manual`, por omisión 0): "Ingresar manualmente (sin OCR)" solo aparece en la app para los LIDER a quienes el ADMIN les marcó **Permitir captura manual** en Usuarios (`captura_manual` en `POST`/`PATCH /api/usuarios`). La app lo lee de `GET /api/me` al sincronizar; es un control de la app, el servidor no lo exige al guardar. Los líderes creados desde `/equipo` nacen sin el permiso (se les da en Usuarios).
- `GET /api/municipios` devuelve solo los municipios permitidos del usuario (ADMIN, todos), así que el selector de la barra superior no ofrece municipios sin acceso.

### App móvil y padrón de ciudadanos (`web/worker/ciudadanos.ts`, `android/`)

- **`android/`** es la app Android de captura (Kotlin + Compose, CameraX, ML Kit; OCR en el celular, sin conexión). Es un proyecto Gradle independiente, fuera de `web/` para no disparar deploys. Flujo: INE frente/reverso → revisar y guardar → sincronizar (detalles y comandos en [`android/README.md`](android/README.md)). Se compila con `cd android && ./gradlew assembleDebug` e instala con `adb install -r app/build/outputs/apk/debug/app-debug.apk`. El SDK está en `D:\Usuarios\rosain\AppData\Local\Android\Sdk` (`android/local.properties`, no se versiona).
- **Estado de la app (Fases 2 y 3 hechas)**: pantalla de inicio (saludo, contadores hoy/semana, estado de conexión y "por subir", lista de a quién registró), base local SQLite (`data/Bd.kt`), cliente HTTP (`data/Api.kt`) y `Repositorio` + `SyncWorker` (WorkManager, solo con internet, reintenta con espera creciente). Guardar un registro nunca necesita internet: queda PENDIENTE y al sincronizar pasa a ENVIADO, DUPLICADO (409) o ERROR (400/403). Al sincronizar también baja usuario, municipios, catálogos y los registros ya existentes del usuario.
- **Flujo de captura**: Nuevo registro → cámara del frente → cámara del reverso → formulario, todo encadenado sin pasos intermedios (el botón atrás de la cámara lleva a la pantalla Credencial, donde están las miniaturas, repetir una foto y "Ingresar manualmente (sin OCR)") → formulario "Revisar y guardar" (`Formulario.kt` + `FormularioScreen.kt`) → resumen de confirmación → guardar. El formulario se prellena con el OCR y con los últimos zona/ruta/distritos usados; la colonia se sugiere comparando el domicilio con el catálogo (`Sugerencias`); colonia y casilla se eligen del catálogo filtrado por sección. Obligatorios: nombre, apellido paterno, sexo, teléfono (10 dígitos), ocupación, sección y aceptar el aviso de privacidad. Las fotos de la INE se guardan en la carpeta privada de la app (JPEG de máx. 1600 px) y se suben después del registro; se borran del teléfono al subirse. "Ver cómo se leyó la credencial" muestra el diagnóstico del OCR.
- **Primera vez**: la app necesita una sincronización para conocer el municipio y bajar los catálogos; hasta entonces "Nuevo registro" está deshabilitado y avisa. Sincroniza sola al abrirse y al volver la conexión (`Repositorio.sincronizarAhora()`); el `SyncWorker` queda de respaldo, pero tras un fallo espera con reintentos cada vez más largos. La sección se toma de la INE (`IneParser.seccion` acepta varios órdenes del OCR; si no encuentra la etiqueta usa la única sección del catálogo que aparezca en el texto).
- **Cámara**: en vertical (la actividad se fija en portrait mientras está la cámara), con un marco horizontal del tamaño de una credencial (`Marco.kt`, 85.6 x 54 mm). CameraX usa un `ViewPort` para que la foto abarque exactamente lo que se ve; `Imagen.aBitmap` la gira y la recorta al marco (con 2 % de margen) antes de reducirla, de modo que el OCR y las miniaturas ven solo la credencial.
- **Datos de la INE bloqueados**: con las fotos, los campos que salen de la credencial (`CAMPOS_INE` en `Formulario.kt`: nombre, apellidos, clave de elector, CURP, fecha de nacimiento, sexo, domicilio, año de registro y vigencia) son de solo lectura; la **sección** sigue editable solo por pruebas (quitar cuando termine esa etapa). Si algo no se leyó bien (o faltan CURP/clave) el formulario avisa y obliga a repetir las fotos. En captura manual todo es editable.
- **Colores**: la app usa el guinda de Morena (`Paleta` en `Tema.kt`), los mismos valores del tema "guinda" del sitio (`diseno/DISENO.md`, sección 6). Cambiar la identidad visual = cambiar esos valores.
- **Frente + reverso** (`Conciliacion.kt`): lo que sale en los dos lados se concilia antes de llenar el formulario. El reverso (MRZ) manda en la fecha de nacimiento y la vigencia (tienen dígito verificador), completa sexo y nombres que faltan, y corrige hasta 2 letras sueltas de apellidos y nombres conservando los acentos del frente; también arregla una CURP cuya fecha no pasa el dígito verificador. Si se contradicen y la CURP es válida, no cambia nada y avisa. Las notas salen en "Ver cómo se leyó la credencial" (sección "Frente + reverso"). **Si algún dato no es confiable hay que repetir las fotos**: CURP sin dígito verificador válido, clave de elector que no cuadra con la CURP, MRZ del reverso ilegible (sin sus dos dígitos verificadores) o frente y reverso que se contradicen (`Conciliado.problemas` → `Formulario.problemas`; el banner "No se leyó bien" bloquea guardar).
- **Aviso de posible copia** (`Autenticidad.kt`): cada foto se analiza en el teléfono (frente a color casi en gris = fotocopia, trama periódica = pantalla o impresión, reflejo fuerte). Solo **avisa** (banner en el formulario, "⚠ Posible copia" en Credencial); no bloquea ni se guarda en el servidor. Los umbrales son iniciales (una INE real dio periodicidad 0.19–0.22, por eso el umbral es 0.40): los valores medidos salen en "Ver cómo se leyó la credencial" para calibrarlos con fotos reales.
- **Enfoque**: automático, sin que el usuario haga nada: cada 2.5 s, mientras no se reconoce la credencial, la cámara enfoca y mide la luz en el centro del marco.
- **Foto automática**: la cámara pasa cuadros en vivo (`ImageAnalysis`, ~2-3 por segundo, recortados al marco) por el OCR y, si `Deteccion.frenteListo` / `reversoListo` dan true 2 veces seguidas (CURP legible con dígito verificador válido en el frente; líneas MRZ con fechas válidas en el reverso), dispara sola con una vibración. El marco se pone verde al detectar. Siguen el obturador blanco (manual), el interruptor "Foto automática" y tocar la pantalla para enfocar.
- **Pendiente en la app**: fotos opcionales del ciudadano/domicilio/fachada. **No** se hará GPS ni firma (decidido). El texto del aviso de privacidad (`Aviso.kt`) es **provisional**: el oficial se definirá después.
- **Probar la app contra el servidor local**: `govtrack.url` va en `android/local.properties` (no se versiona). La app pide un código de invitación: genéralo en Usuarios → Teléfonos del sitio local (o con `POST /api/usuarios/:id/dispositivos`). Vite debe escuchar en IPv4 porque `adb reverse` entra por `127.0.0.1`: `cd web && npx vite --host 127.0.0.1`, luego `adb reverse tcp:5173 tcp:5173`. Con `npm run dev` a secas escucha solo en `[::1]` y la app dice "Sin conexión con el servidor". Solo en debug se permite http a localhost (`app/src/debug/`).
- **Qué se captura**: un **ciudadano en un padrón aparte** (`ciudadano`, migración `0003`), no ligado a operadores/enlaces/asignaciones: datos de la INE, contacto, información política (colonia, casilla, zona, ruta, distritos, estatus), ubicación GPS, notas, consentimiento y fotos/firma (`ciudadano_archivo`; el binario vive en **R2**, binding `ARCHIVOS`, como `ciudadanos/<CURP>/ine_frente.jpg`; sin CURP, `ciudadanos/sin-curp/<id>/...`; la clave exacta está en `clave_r2`). La CURP y la clave de elector son únicas entre registros activos.
- **Rol LIDER**: solo usa la app. Se guarda como `CAPTURISTA` con `usuario.solo_movil = 1` (no se pudo ampliar el `CHECK` de `rol` sin reconstruir `usuario`, que no es seguro en D1) y la API lo expone como `LIDER` (`ROL_SQL` en `comun.ts`). Un LIDER solo puede llamar a `/api/me`, `/api/municipios` y `/api/movil/*`; el resto responde 403 (guardia en `index.ts`). Ve únicamente sus propios registros.
- **Login de la app (código de invitación + huella/PIN)** (`web/worker/dispositivos.ts`, migración `0004`):
  1. El ADMIN abre Usuarios → **Teléfonos** (solo líderes activos) y pulsa "Generar código": `POST /api/usuarios/:id/dispositivos` devuelve `XXXX-XXXX` (8 caracteres sin 0/O/1/I/L, un solo uso, vence a los 3 días). Se muestra **una sola vez**; en la BD solo queda su hash SHA-256.
  2. El líder lo escribe en la app (necesita internet): `POST /api/movil/activar` (pública) lo canjea por un JWT de 90 días con `uid` y `did` (id de la fila `dispositivo`) y guarda el modelo del teléfono. Un código no se puede reusar ni canjear en dos teléfonos a la vez.
  3. Cada petición con Bearer valida que el `did` siga activo (`usuarioDeSesion` en `auth.ts`; `ultimo_uso_at` se actualiza como máximo una vez por hora). El ADMIN revoca desde Teléfonos (`DELETE /api/dispositivos/:id`): el teléfono recibe 401 y la app vuelve a pedir un código (lo pendiente de subir se conserva). Desactivar al usuario también corta el acceso.
  4. Un Bearer **sin** `did` (los de `node scripts/token_movil.mjs <usuario_id> [dias]`) solo se acepta en local, donde existe `USUARIO_PRUEBA_EMAIL`; en producción se rechaza.
  5. En la app, el token se guarda cifrado con AES-GCM y una llave del Android Keystore (`data/Sesion.kt`). Al abrir la app, y tras más de 1 minuto en segundo plano, se pide huella, rostro, PIN o patrón del teléfono (`Bloqueo.kt`, BiometricPrompt); si el teléfono no tiene bloqueo de pantalla, la app no deja pasar. La captura a medias no se pierde al bloquearse.
  6. Sin límite de intentos fallidos por IP: el espacio de códigos es de ~8.5 × 10¹¹ y vencen a los 3 días. Si hiciera falta, agregar un límite en Cloudflare (reglas de rate limiting sobre `/api/movil/activar`).
- **Rutas**: `GET /api/movil/municipios/:mid/catalogo` (catálogos para capturar sin conexión), `POST /api/movil/ciudadanos` (idempotente por `uuid`; 409 con `duplicado` si la CURP o clave ya existen), `PUT /api/movil/ciudadanos/:uuid/archivos/:tipo` (imagen en el cuerpo, máx. 6 MB), `GET /api/movil/ciudadanos` (mis registros: total, hoy, semana y lista de nombres), y para el sitio (ADMIN y CAPTURISTA) `GET /api/municipios/:mid/ciudadanos` y `GET /api/ciudadanos/:id/archivos/:tipo`.
- **R2 antes de desplegar**: `wrangler.jsonc` declara el bucket `govtrack-archivos`. Hay que crearlo (`npx wrangler r2 bucket create govtrack-archivos`) **antes** de hacer push a `main`; si no, el deploy automático falla. Y aplicar la migración con `npm run db:migrate:remote`.
- Son datos personales sensibles (credencial, opinión política, firma, ubicación): la app exige aceptar el aviso de privacidad (`consentimiento_at`) y el acceso se limita por rol y municipio.

### Rediseño en curso: estructura de promovidos (decidido en conversación; solo está implementado el alta del equipo)

El modelo operador/enlace/asignación se va a reemplazar o ajustar por una **pirámide** (candidato → coordinador general → coordinador de sección → líder territorial → promotor → jefe de familia → promovido). Toda la definición, las reglas, lo descartado y las **preguntas pendientes** están en [`diseno/ESTRUCTURA_PROMOVIDOS.md`](diseno/ESTRUCTURA_PROMOVIDOS.md) (copia de la minuta en Claude Docs: https://claude.ai/artifact/PSPK4vGLuG8mcW1ZD3RmEH).

- **Ya implementado (alta del equipo en el sitio)**: pantalla `/equipo` ("Coordinadores y promotores", solo ADMIN, `web/src/paginas/Equipo.tsx`), tabla `integrante` (migración `0005`: nivel `COORDINADOR_SECCION` / `LIDER_TERRITORIAL` / `PROMOTOR`, `superior_id` autorreferencia —null = depende del coordinador general—, `usuario_id` si tiene acceso a la app, borrado lógico, teléfono único entre activos) y API `web/worker/integrantes.ts`: `GET` y `POST /api/municipios/:mid/integrantes`, `PATCH` y `DELETE /api/integrantes/:id`. Jerarquía validada en la API: líder bajo coordinador de sección; promotor bajo líder o coordinador de sección. Con `acceso: true` se crea un usuario LIDER (email de relleno `integrante-<id>@app.govtrack.local`, no se usa para entrar) y el código de invitación se genera con `POST /api/usuarios/:id/dispositivos`. "Promovidos" de cada fila = ciudadanos con `created_by` = su usuario (aún no existe "depende de" ni jefe de familia). **Sin territorio** todavía (pregunta 2 de la minuta).  **Publicado el 2026-12-17** (migración 0005 aplicada en remoto).
- **Decidido (2026-12-17)**: los operadores, enlaces, asignaciones y Prioridad **quedan fuera** del sitio; el foco son los coordinadores y promotores. Un **coordinador de sección tiene una o varias secciones** (`integrante_seccion`; `secciones` en `POST`/`PATCH /api/integrantes`; una sección, un solo coordinador, 409 si ya tiene). El territorio del líder territorial y del promotor sigue sin definir (pregunta 2 de la minuta).
- **Sin tocar todavía** (pendiente de las preguntas abiertas y del visto bueno de Rosain): promovido con "depende de", jefe de familia, duplicados y mapa de calor. Siguió preguntándole lo que falte aunque se repita.
- Reglas de redacción de la minuta: decir "coordinador general" (no su nombre) y no escribir "se acordó".
- Puntos que cambian lo ya construido: el aviso de duplicado de la app (409) hoy muestra quién registró antes y no guarda el intento (debe ocultarse el nombre y guardarse el intento); el rol LIDER de la app se mapeará a los niveles que capturan.

### API de secciones y colonias (`web/worker/geografia.ts`)

| Método y ruta | Qué hace |
|---|---|
| `GET /api/procesos` | Procesos con sus elecciones (el más reciente primero). |
| `GET /api/municipios/:mid/secciones` | Lista paginada con coordinadores, promovidos y lista nominal. `?q=` (número), `?filtro=sin-coordinador`, `?proceso=`, `?pagina=`, `?limite=` (máx. 100). Devuelve `{ total, filas }`. |
| `GET /api/municipios/:mid/secciones/:numero` | Detalle por número, con casillas y resultados por elección del proceso. |
| `GET /api/secciones/:id/colonias` | Colonias de la sección con las otras secciones a las que pertenecen. |
| `GET /api/municipios/:mid/colonias` | Lista paginada. `?q=` (nombre, CP o número de sección). |
| `POST /api/municipios/:mid/secciones` | Alta `{ numero, tipo?, sector? }`. |
| `PATCH /api/secciones/:id` | Cambia `tipo` y `sector`. |
| `POST /api/municipios/:mid/colonias` | Alta `{ nombre, tipo_asentamiento?, cp?, secciones?: number[] }` (números de sección). |
| `PATCH /api/colonias/:id` | Cambia `nombre`, `tipo_asentamiento` y `cp`. |
| `PUT` / `DELETE /api/secciones/:id/colonias/:cid` | Agrega o quita la colonia de la sección. |

- Acceso (`accesoMunicipio()` en `worker/comun.ts`): las escrituras exigen ADMIN o CAPTURISTA; un usuario que no es ADMIN solo accede a sus municipios (`usuario_municipio`).
- Los errores de la API responden `{ error }` con su código HTTP (`ErrorApi`).
