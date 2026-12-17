import { Hono } from 'hono'
import auth from './auth'
import ciudadanos from './ciudadanos'
import dispositivos from './dispositivos'
import { cuerpo, ErrorApi, usuarioActual, type Env } from './comun'
import geografia from './geografia'
import integrantes from './integrantes'
import { openapi, sinDocumentar } from './openapi'
import panel from './panel'
import usuarios from './usuarios'

const TEMAS = ['verde', 'azul', 'naranja', 'guinda']

const app = new Hono<Env>().basePath('/api')

// Si una petición con cuerpo se rechaza antes de leerlo (401/403), el dev server local (miniflare)
// deja la conexión en mal estado y la siguiente petición falla con 500. Se consume siempre.
app.use(async (c, next) => {
  await next()
  if (c.req.raw.body && !c.req.raw.bodyUsed) await c.req.raw.arrayBuffer().catch(() => undefined)
})

app.onError((e, c) => {
  if (e instanceof ErrorApi) return c.json({ error: e.message }, e.status)
  console.error(e)
  return c.json({ error: 'Error interno' }, 500)
})

app.get('/health', (c) => c.json({ ok: true }))

// Login con Google: /auth/login, /auth/callback y /auth/logout.
app.route('/', auth)

// El resto de la API exige sesión, salvo la configuración (el tema se pinta también en el login).
// /api/movil/activar es pública: la app todavía no tiene token (canjea el código de invitación).
const PUBLICAS = ['/api/health', '/api/configuracion', '/api/movil/activar']
// Rutas exactas y prefijos permitidos a un LIDER.
const LIDER_RUTAS = ['/api/me', '/api/municipios']
const LIDER_PREFIJOS = ['/api/movil/']
app.use(async (c, next) => {
  if (PUBLICAS.includes(c.req.path) || c.req.path.startsWith('/api/auth/')) return next()
  const u = await usuarioActual(c)
  if (!u) throw new ErrorApi(401, 'No autenticado')
  // Un LIDER solo usa la app móvil: puede ver quién es, sus municipios y /movil/*; nada más.
  if (u.rol === 'LIDER' && !(LIDER_RUTAS.includes(c.req.path) || LIDER_PREFIJOS.some((p) => c.req.path.startsWith(p)))) {
    throw new ErrorApi(403, 'Tu usuario solo puede usar la app móvil')
  }
  return next()
})

// Documentación OpenAPI (worker/openapi.ts). `x-sin-documentar` avisa de rutas que faltan en la especificación.
app.get('/openapi.json', (c) => c.json({ ...openapi, 'x-sin-documentar': sinDocumentar(app.routes) }))

// Municipios que puede ver el usuario: ADMIN todos; el resto, los de usuario_municipio.
app.get('/municipios', async (c) => {
  const u = (await usuarioActual(c))!
  const { results } = await (u.rol === 'ADMIN'
    ? c.env.DB.prepare('SELECT id, clave_ine, nombre FROM municipio ORDER BY nombre')
    : c.env.DB.prepare(
        `SELECT m.id, m.clave_ine, m.nombre FROM municipio m
         JOIN usuario_municipio um ON um.municipio_id = m.id AND um.usuario_id = ?
         ORDER BY m.nombre`,
      ).bind(u.id)
  ).all()
  return c.json(results)
})

app.get('/me', async (c) => {
  const u = await usuarioActual(c)
  if (!u) return c.json({ error: 'No autenticado' }, 401)
  return c.json({ ...u, captura_manual: !!u.captura_manual })
})

// Ajustes globales del sitio (DISENO.md §6): lo leen todos, solo el ADMIN los cambia.
// Sin sesión solo se entrega el tema (se pinta también en el login); el resto exige sesión.
app.get('/configuracion', async (c) => {
  const { results } = await c.env.DB.prepare('SELECT clave, valor FROM configuracion').all<{ clave: string; valor: string }>()
  const conSesion = !!(await usuarioActual(c))
  return c.json(Object.fromEntries(results.filter((r) => conSesion || r.clave === 'tema').map((r) => [r.clave, r.valor])))
})

app.put('/configuracion/tema', async (c) => {
  const u = await usuarioActual(c)
  if (!u) return c.json({ error: 'No autenticado' }, 401)
  if (u.rol !== 'ADMIN') return c.json({ error: 'Solo el administrador puede cambiar el tema' }, 403)
  const body = await c.req.json<{ tema?: unknown }>().catch(() => ({}) as { tema?: unknown })
  if (typeof body.tema !== 'string' || !TEMAS.includes(body.tema)) {
    return c.json({ error: `Tema inválido; usa ${TEMAS.join(', ')}` }, 400)
  }
  await c.env.DB.prepare(
    `INSERT INTO configuracion (clave, valor, updated_by) VALUES ('tema', ?1, ?2)
     ON CONFLICT (clave) DO UPDATE SET valor = ?1, updated_by = ?2,
       updated_at = strftime('%Y-%m-%dT%H:%M:%SZ', 'now')`,
  )
    .bind(body.tema, u.id)
    .run()
  return c.json({ tema: body.tema })
})

// Procesos, secciones y colonias.
app.route('/', geografia)

// Panel del municipio: indicadores, resultados y actividad reciente.
app.route('/', panel)

// Usuarios del sitio (solo ADMIN).
app.route('/', usuarios)

// Equipo de promoción (coordinadores de sección, líderes, promotores): solo ADMIN.
app.route('/', integrantes)

// Dispositivos de la app móvil: códigos de invitación y activación.
app.route('/', dispositivos)

// Padrón de ciudadanos: captura desde la app móvil (/movil/*) y revisión en el sitio.
app.route('/', ciudadanos)

app.notFound((c) => c.json({ error: 'Ruta no encontrada' }, 404))

export default app
