import { Hono } from 'hono'
import { sign } from 'hono/jwt'
import { cuerpo, ErrorApi, idParam, type Env } from './comun'
import { soloAdmin } from './usuarios'

// Login de la app móvil: el ADMIN genera un código de un solo uso para un LIDER y la app lo canjea por un token
// ligado al teléfono (JWT con `did`). Ver migración 0004. El código solo se muestra al crearlo (se guarda su hash).

// Vigencia del código en días; 0 = sin vigencia (por omisión). Sin migración: `codigo_expira_at` es NOT NULL, así que
// "sin vigencia" se guarda como esta fecha lejana y la API la devuelve como null.
const SIN_VIGENCIA = '9999-12-31T23:59:59Z'
const MAX_DIAS = 365
const DURACION_TOKEN = 90 * 24 * 3600 // segundos
// Sin letras ni números que se confundan (0/O, 1/I/L).
const ALFABETO = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'

const dispositivos = new Hono<Env>()

/** Código de 8 caracteres, con muestreo sin sesgo (rechaza los bytes que sobran al repartir entre 31 letras). */
function generarCodigo(): string {
  const limite = 256 - (256 % ALFABETO.length)
  let s = ''
  while (s.length < 8) {
    for (const b of crypto.getRandomValues(new Uint8Array(16))) {
      if (b < limite && s.length < 8) s += ALFABETO[b % ALFABETO.length]
    }
  }
  return s
}

/** Mayúsculas y sin guiones ni espacios, para comparar lo que teclea la persona. */
const normalizar = (v: string) => v.toUpperCase().replace(/[^A-Z0-9]/g, '')

async function hash(codigo: string): Promise<string> {
  const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(codigo))
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, '0')).join('')
}

const AHORA = "strftime('%Y-%m-%dT%H:%M:%SZ', 'now')"

type Fila = {
  id: number
  nombre: string | null
  activado_at: string | null
  ultimo_uso_at: string | null
  revocado_at: string | null
  codigo_expira_at: string
  created_at: string
  vencido: number
}

// Dispositivos de un usuario (solo ADMIN): estado = pendiente (código sin canjear), activo, revocado o vencido.
dispositivos.get('/usuarios/:id/dispositivos', async (c) => {
  await soloAdmin(c)
  const id = idParam(c.req.param('id'))
  const { results } = await c.env.DB.prepare(
    `SELECT id, nombre, activado_at, ultimo_uso_at, revocado_at, codigo_expira_at, created_at,
            codigo_expira_at <= ${AHORA} AS vencido
     FROM dispositivo WHERE usuario_id = ? ORDER BY id DESC`,
  )
    .bind(id)
    .all<Fila>()
  return c.json(
    results.map((d) => ({
      id: d.id,
      nombre: d.nombre,
      estado: d.revocado_at ? 'revocado' : d.activado_at ? 'activo' : d.vencido ? 'vencido' : 'pendiente',
      creado_at: d.created_at,
      expira_at: d.activado_at || d.codigo_expira_at === SIN_VIGENCIA ? null : d.codigo_expira_at,
      activado_at: d.activado_at,
      ultimo_uso_at: d.ultimo_uso_at,
      revocado_at: d.revocado_at,
    })),
  )
})

// Genera un código para un LIDER activo. Se devuelve una sola vez.
dispositivos.post('/usuarios/:id/dispositivos', async (c) => {
  const admin = await soloAdmin(c)
  const id = idParam(c.req.param('id'))
  const u = await c.env.DB.prepare('SELECT activo, solo_movil FROM usuario WHERE id = ?').bind(id).first<{ activo: number; solo_movil: number }>()
  if (!u) throw new ErrorApi(404, 'Usuario no encontrado')
  if (!u.solo_movil) throw new ErrorApi(400, 'Solo los usuarios con rol Líder usan la app móvil')
  if (!u.activo) throw new ErrorApi(400, 'El usuario está inactivo')
  // Cuerpo opcional: { dias } (0 o ausente = sin vigencia).
  const b = ((await c.req.json().catch(() => null)) ?? {}) as { dias?: unknown }
  const dias = b.dias === undefined || b.dias === null ? 0 : b.dias
  if (typeof dias !== 'number' || !Number.isInteger(dias) || dias < 0 || dias > MAX_DIAS) {
    throw new ErrorApi(400, `dias debe ser un entero de 0 (sin vigencia) a ${MAX_DIAS}`)
  }
  const codigo = generarCodigo()
  const expira = dias === 0 ? `?4` : `strftime('%Y-%m-%dT%H:%M:%SZ', 'now', '+' || ?4 || ' days')`
  const fila = await c.env.DB.prepare(
    `INSERT INTO dispositivo (usuario_id, codigo_hash, codigo_expira_at, created_by)
     VALUES (?1, ?2, ${expira}, ?3)
     RETURNING id, codigo_expira_at`,
  )
    .bind(id, await hash(codigo), admin.id, dias === 0 ? SIN_VIGENCIA : dias)
    .first<{ id: number; codigo_expira_at: string }>()
  return c.json(
    {
      id: fila!.id,
      codigo: `${codigo.slice(0, 4)}-${codigo.slice(4)}`,
      expira_at: fila!.codigo_expira_at === SIN_VIGENCIA ? null : fila!.codigo_expira_at,
    },
    201,
  )
})

// Revoca un dispositivo (o anula un código sin canjear): el teléfono pierde el acceso en su siguiente petición.
dispositivos.delete('/dispositivos/:id', async (c) => {
  await soloAdmin(c)
  const id = idParam(c.req.param('id'))
  const r = await c.env.DB.prepare(`UPDATE dispositivo SET revocado_at = ${AHORA} WHERE id = ? AND revocado_at IS NULL`).bind(id).run()
  if (!r.meta.changes) throw new ErrorApi(404, 'Dispositivo no encontrado o ya revocado')
  return c.json({ ok: true })
})

// Pública (la app aún no tiene token): canjea el código por un token de 90 días ligado a este teléfono.
dispositivos.post('/movil/activar', async (c) => {
  const b = await cuerpo<{ codigo: unknown; nombre: unknown }>(c)
  const codigo = typeof b.codigo === 'string' ? normalizar(b.codigo) : ''
  const nombre = typeof b.nombre === 'string' ? b.nombre.trim().slice(0, 80) || null : null
  if (codigo.length !== 8 || !c.env.SESSION_SECRET) throw new ErrorApi(400, 'Código no válido o vencido')
  const d = await c.env.DB.prepare(
    `SELECT d.id, d.usuario_id, u.nombre, u.email
     FROM dispositivo d JOIN usuario u ON u.id = d.usuario_id
     WHERE d.codigo_hash = ? AND d.activado_at IS NULL AND d.revocado_at IS NULL
       AND d.codigo_expira_at > ${AHORA} AND u.activo = 1 AND u.solo_movil = 1`,
  )
    .bind(await hash(codigo))
    .first<{ id: number; usuario_id: number; nombre: string; email: string }>()
  if (!d) throw new ErrorApi(400, 'Código no válido o vencido')
  // El UPDATE condicionado evita que dos teléfonos canjeen el mismo código a la vez.
  const r = await c.env.DB.prepare(
    `UPDATE dispositivo SET activado_at = ${AHORA}, ultimo_uso_at = ${AHORA}, nombre = ? WHERE id = ? AND activado_at IS NULL AND revocado_at IS NULL`,
  )
    .bind(nombre, d.id)
    .run()
  if (!r.meta.changes) throw new ErrorApi(400, 'Código no válido o vencido')
  const exp = Math.floor(Date.now() / 1000) + DURACION_TOKEN
  const token = await sign({ uid: d.usuario_id, did: d.id, exp }, c.env.SESSION_SECRET)
  return c.json({ token, expira_at: new Date(exp * 1000).toISOString(), usuario: { id: d.usuario_id, nombre: d.nombre, email: d.email } })
})

export default dispositivos
