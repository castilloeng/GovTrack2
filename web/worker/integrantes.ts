import { Hono } from 'hono'
import { cuerpo, ErrorApi, esUnico, idParam, type Ctx, type Env } from './comun'
import { soloAdmin } from './usuarios'

// Equipo de promoción (migración 0005): coordinadores de sección, líderes territoriales y promotores.
// Solo el ADMIN (el coordinador general) los da de alta. Un integrante con acceso a la app tiene un usuario
// LIDER (CAPTURISTA con solo_movil = 1); su teléfono se autoriza con los códigos de `dispositivos.ts`.
// Un coordinador de sección tiene una o varias secciones (migración 0007, `integrante_seccion`); una sección, un solo coordinador.

const integrantes = new Hono<Env>()

type Nivel = 'COORDINADOR_SECCION' | 'LIDER_TERRITORIAL' | 'PROMOTOR'
const NIVELES: Nivel[] = ['COORDINADOR_SECCION', 'LIDER_TERRITORIAL', 'PROMOTOR']
/** De qué niveles puede colgar cada uno. Un coordinador de sección depende directo del coordinador general (sin superior). */
const SUPERIORES: Record<Nivel, Nivel[]> = {
  COORDINADOR_SECCION: [],
  LIDER_TERRITORIAL: ['COORDINADOR_SECCION'],
  PROMOTOR: ['LIDER_TERRITORIAL', 'COORDINADOR_SECCION'],
}

type Fila = {
  id: number
  municipio_id: number
  nivel: Nivel
  nombre: string
  telefono: string
  superior_id: number | null
  usuario_id: number | null
}

function texto(v: unknown, campo: string): string {
  if (typeof v !== 'string' || !v.trim()) throw new ErrorApi(400, `Falta ${campo}`)
  return v.trim()
}

function telefono(v: unknown): string {
  const t = typeof v === 'string' ? v.replace(/[\s()-]/g, '') : ''
  if (!/^\d{10}$/.test(t)) throw new ErrorApi(400, 'El teléfono debe tener 10 dígitos')
  return t
}

async function existe(c: Ctx, id: number): Promise<Fila> {
  const f = await c.env.DB.prepare('SELECT id, municipio_id, nivel, nombre, telefono, superior_id, usuario_id FROM integrante WHERE id = ? AND deleted_at IS NULL')
    .bind(id)
    .first<Fila>()
  if (!f) throw new ErrorApi(404, 'La persona no existe')
  return f
}

/** Valida que `superior` sea de un nivel permitido para `nivel` y del mismo municipio; devuelve su id o null. */
async function validarSuperior(c: Ctx, nivel: Nivel, municipioId: number, superior: unknown): Promise<number | null> {
  if (superior === null || superior === undefined || superior === '') {
    if (SUPERIORES[nivel].length > 0) throw new ErrorApi(400, 'Elige de quién depende')
    return null
  }
  if (SUPERIORES[nivel].length === 0) throw new ErrorApi(400, 'Un coordinador de sección depende directo del coordinador general')
  const id = typeof superior === 'number' ? superior : NaN
  if (!Number.isInteger(id)) throw new ErrorApi(400, 'superior_id inválido')
  const s = await c.env.DB.prepare('SELECT nivel, municipio_id FROM integrante WHERE id = ? AND deleted_at IS NULL').bind(id).first<{ nivel: Nivel; municipio_id: number }>()
  if (!s || s.municipio_id !== municipioId) throw new ErrorApi(400, 'La persona de la que depende no existe en este municipio')
  if (!SUPERIORES[nivel].includes(s.nivel)) throw new ErrorApi(400, 'Ese nivel no puede depender de la persona elegida')
  return id
}

/**
 * Secciones (por número) del coordinador: obligatorias y al menos una para COORDINADOR_SECCION, no se admiten en los
 * demás niveles. Deben existir en el municipio y no tener ya otro coordinador. Devuelve los ids de sección.
 */
async function validarSecciones(c: Ctx, nivel: Nivel, municipioId: number, v: unknown, integranteId: number | null): Promise<number[] | null> {
  if (nivel !== 'COORDINADOR_SECCION') {
    if (v !== undefined && !(Array.isArray(v) && v.length === 0)) throw new ErrorApi(400, 'Solo un coordinador de sección tiene secciones')
    return null
  }
  if (!Array.isArray(v) || v.length === 0) throw new ErrorApi(400, 'Elige al menos una sección')
  const numeros = [...new Set(v.map(Number))]
  if (numeros.some((n) => !Number.isInteger(n) || n < 1 || n > 9999)) throw new ErrorApi(400, 'Números de sección inválidos')
  const db = c.env.DB
  const { results } = await db
    .prepare('SELECT id, numero FROM seccion WHERE municipio_id = ? AND numero IN (SELECT value FROM json_each(?))')
    .bind(municipioId, JSON.stringify(numeros))
    .all<{ id: number; numero: number }>()
  const faltan = numeros.filter((n) => !results.some((r) => r.numero === n))
  if (faltan.length) throw new ErrorApi(400, `No existe(n) la(s) sección(es) ${faltan.join(', ')} en este municipio`)
  const { results: ocupadas } = await db
    .prepare(
      `SELECT s.numero, i.nombre FROM integrante_seccion x
       JOIN integrante i ON i.id = x.integrante_id JOIN seccion s ON s.id = x.seccion_id
       WHERE x.seccion_id IN (SELECT value FROM json_each(?)) AND x.integrante_id <> ?`,
    )
    .bind(JSON.stringify(results.map((r) => r.id)), integranteId ?? 0)
    .all<{ numero: number; nombre: string }>()
  if (ocupadas.length) {
    throw new ErrorApi(409, ocupadas.map((o) => `La sección ${o.numero} ya tiene coordinador (${o.nombre})`).join('; '))
  }
  return results.map((r) => r.id)
}

/** Crea el usuario LIDER del integrante (sin Google: el email es un marcador y no se usa para entrar). */
async function crearAcceso(c: Ctx, f: Fila): Promise<number> {
  const db = c.env.DB
  const u = await db
    .prepare(`INSERT INTO usuario (email, nombre, rol, solo_movil) VALUES (?, ?, 'CAPTURISTA', 1) RETURNING id`)
    .bind(`integrante-${f.id}@app.govtrack.local`, f.nombre)
    .first<{ id: number }>()
  await db.batch([
    db.prepare('INSERT INTO usuario_municipio (usuario_id, municipio_id) VALUES (?, ?)').bind(u!.id, f.municipio_id),
    db.prepare('UPDATE integrante SET usuario_id = ? WHERE id = ?').bind(u!.id, f.id),
  ])
  return u!.id
}

const SELECT = `
  SELECT i.id, i.nivel, i.nombre, i.telefono, i.superior_id, i.usuario_id,
         (SELECT json_group_array(numero) FROM (
            SELECT s.numero FROM integrante_seccion x JOIN seccion s ON s.id = x.seccion_id
            WHERE x.integrante_id = i.id ORDER BY s.numero)) AS secciones,
         (SELECT count(*) FROM ciudadano c WHERE c.created_by = i.usuario_id AND c.deleted_at IS NULL) AS capturados,
         (SELECT count(*) FROM dispositivo d WHERE d.usuario_id = i.usuario_id AND d.activado_at IS NOT NULL AND d.revocado_at IS NULL) AS telefonos,
         (SELECT count(*) FROM dispositivo d WHERE d.usuario_id = i.usuario_id AND d.activado_at IS NULL AND d.revocado_at IS NULL
            AND d.codigo_expira_at > strftime('%Y-%m-%dT%H:%M:%SZ', 'now')) AS codigos
  FROM integrante i`

// Todo el equipo del municipio (sin paginar: son pocas decenas). El sitio arma el árbol con `superior_id`.
integrantes.get('/municipios/:mid/integrantes', async (c) => {
  await soloAdmin(c)
  const mid = idParam(c.req.param('mid'), 'municipio')
  const { results } = await c.env.DB.prepare(`${SELECT} WHERE i.municipio_id = ? AND i.deleted_at IS NULL ORDER BY i.nombre COLLATE NOCASE`)
    .bind(mid)
    .all<{ secciones: string }>()
  return c.json(results.map((r) => ({ ...r, secciones: JSON.parse(r.secciones) as number[] })))
})

// Secciones del municipio con su coordinador actual (null = libre): alimenta el selector de secciones del formulario.
integrantes.get('/municipios/:mid/integrantes/secciones', async (c) => {
  await soloAdmin(c)
  const mid = idParam(c.req.param('mid'), 'municipio')
  const { results } = await c.env.DB.prepare(
    `SELECT s.id, s.numero, i.id AS coordinador_id, i.nombre AS coordinador
     FROM seccion s
     LEFT JOIN integrante_seccion x ON x.seccion_id = s.id
     LEFT JOIN integrante i ON i.id = x.integrante_id AND i.deleted_at IS NULL
     WHERE s.municipio_id = ? ORDER BY s.numero`,
  )
    .bind(mid)
    .all()
  return c.json(results)
})

// Alta. `acceso: true` crea también el usuario de la app (después se genera su código en Teléfonos).
integrantes.post('/municipios/:mid/integrantes', async (c) => {
  const admin = await soloAdmin(c)
  const mid = idParam(c.req.param('mid'), 'municipio')
  if (!(await c.env.DB.prepare('SELECT 1 FROM municipio WHERE id = ?').bind(mid).first())) throw new ErrorApi(404, 'El municipio no existe')
  const b = await cuerpo<{ nivel: unknown; nombre: unknown; telefono: unknown; superior_id: unknown; acceso: unknown; secciones: unknown }>(c)
  if (typeof b.nivel !== 'string' || !NIVELES.includes(b.nivel as Nivel)) throw new ErrorApi(400, `nivel inválido; usa ${NIVELES.join(', ')}`)
  const nivel = b.nivel as Nivel
  const nombre = texto(b.nombre, 'el nombre')
  const tel = telefono(b.telefono)
  const superior = await validarSuperior(c, nivel, mid, b.superior_id)
  const secciones = await validarSecciones(c, nivel, mid, b.secciones, null)
  let id: number
  try {
    const r = await c.env.DB.prepare(
      `INSERT INTO integrante (municipio_id, nivel, nombre, telefono, superior_id, created_by) VALUES (?, ?, ?, ?, ?, ?) RETURNING id`,
    )
      .bind(mid, nivel, nombre, tel, superior, admin.id)
      .first<{ id: number }>()
    id = r!.id
  } catch (e) {
    if (esUnico(e)) throw new ErrorApi(409, 'Ya hay alguien con ese teléfono en el equipo')
    throw e
  }
  if (secciones) {
    await c.env.DB.batch(secciones.map((s) => c.env.DB.prepare('INSERT INTO integrante_seccion (integrante_id, seccion_id) VALUES (?, ?)').bind(id, s)))
  }
  const fila = await existe(c, id)
  const usuario_id = b.acceso === true ? await crearAcceso(c, fila) : null
  return c.json({ ...fila, usuario_id, secciones: await numerosDe(c, id) }, 201)
})

async function numerosDe(c: Ctx, id: number): Promise<number[]> {
  const { results } = await c.env.DB.prepare(
    'SELECT s.numero FROM integrante_seccion x JOIN seccion s ON s.id = x.seccion_id WHERE x.integrante_id = ? ORDER BY s.numero',
  )
    .bind(id)
    .all<{ numero: number }>()
  return results.map((r) => r.numero)
}

// Editar nombre, teléfono, de quién depende o (coordinador de sección) sus secciones; `acceso: true` da acceso a la app si aún no lo tiene.
integrantes.patch('/integrantes/:id', async (c) => {
  await soloAdmin(c)
  const fila = await existe(c, idParam(c.req.param('id')))
  const b = await cuerpo<{ nombre: unknown; telefono: unknown; superior_id: unknown; acceso: unknown; secciones: unknown }>(c)
  const nombre = 'nombre' in b ? texto(b.nombre, 'el nombre') : fila.nombre
  const tel = 'telefono' in b ? telefono(b.telefono) : fila.telefono
  const superior = 'superior_id' in b ? await validarSuperior(c, fila.nivel, fila.municipio_id, b.superior_id) : fila.superior_id
  if (superior === fila.id) throw new ErrorApi(400, 'No puede depender de sí mismo')
  const secciones = 'secciones' in b ? await validarSecciones(c, fila.nivel, fila.municipio_id, b.secciones, fila.id) : null
  try {
    await c.env.DB.prepare(`UPDATE integrante SET nombre = ?, telefono = ?, superior_id = ?, updated_at = strftime('%Y-%m-%dT%H:%M:%SZ', 'now') WHERE id = ?`)
      .bind(nombre, tel, superior, fila.id)
      .run()
  } catch (e) {
    if (esUnico(e)) throw new ErrorApi(409, 'Ya hay alguien con ese teléfono en el equipo')
    throw e
  }
  if (secciones) {
    const db = c.env.DB
    await db.batch([
      db.prepare('DELETE FROM integrante_seccion WHERE integrante_id = ?').bind(fila.id),
      ...secciones.map((s) => db.prepare('INSERT INTO integrante_seccion (integrante_id, seccion_id) VALUES (?, ?)').bind(fila.id, s)),
    ])
  }
  let usuario_id = fila.usuario_id
  if (usuario_id && nombre !== fila.nombre) await c.env.DB.prepare('UPDATE usuario SET nombre = ? WHERE id = ?').bind(nombre, usuario_id).run()
  if (!usuario_id && b.acceso === true) usuario_id = await crearAcceso(c, { ...fila, nombre })
  return c.json({ ...fila, nombre, telefono: tel, superior_id: superior, usuario_id, secciones: await numerosDe(c, fila.id) })
})

// Baja lógica. No se da de baja a quien tiene gente debajo; se corta el acceso a la app y sus registros se conservan.
integrantes.delete('/integrantes/:id', async (c) => {
  await soloAdmin(c)
  const fila = await existe(c, idParam(c.req.param('id')))
  const hijos = await c.env.DB.prepare('SELECT count(*) AS n FROM integrante WHERE superior_id = ? AND deleted_at IS NULL').bind(fila.id).first<{ n: number }>()
  if (hijos!.n > 0) throw new ErrorApi(409, 'Tiene personas debajo; muévelas o dalas de baja primero')
  const db = c.env.DB
  const ahora = "strftime('%Y-%m-%dT%H:%M:%SZ', 'now')"
  const pasos = [db.prepare('DELETE FROM integrante_seccion WHERE integrante_id = ?').bind(fila.id)]
  pasos.push(db.prepare(`UPDATE integrante SET deleted_at = ${ahora}, updated_at = ${ahora} WHERE id = ?`).bind(fila.id))
  if (fila.usuario_id) {
    pasos.push(db.prepare('UPDATE usuario SET activo = 0 WHERE id = ?').bind(fila.usuario_id))
    pasos.push(db.prepare(`UPDATE dispositivo SET revocado_at = ${ahora} WHERE usuario_id = ? AND revocado_at IS NULL`).bind(fila.usuario_id))
  }
  await db.batch(pasos)
  return c.json({ ok: true })
})

export default integrantes
