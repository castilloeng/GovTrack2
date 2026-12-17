import { Hono } from 'hono'
import { accesoMunicipio, cuerpo, ErrorApi, esUnico, idParam, usuarioActual, type Ctx, type Env, type Usuario } from './comun'

// Padrón de ciudadanos que captura la app móvil (migración 0003).
//  · /movil/*: lo usa la app. Un LIDER solo puede entrar aquí (ver index.ts): captura ciudadanos en sus
//    municipios y consulta cuántos lleva y a quién registró. No ve el padrón de los demás.
//  · /municipios/:mid/ciudadanos y /ciudadanos/:id/archivos/:tipo: revisión desde el sitio (ADMIN y CAPTURISTA).
// Los datos de la credencial, la opinión política, las fotos y la firma son datos personales sensibles.

const ciudadanos = new Hono<Env>()

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const CURP = /^[A-Z]{4}\d{6}[HM][A-Z]{2}[B-DF-HJ-NP-TV-Z]{3}[A-Z0-9]\d$/
const CLAVE = /^[A-Z]{6}\d{8}[HM]\d{3}$/
const FECHA = /^\d{4}-\d{2}-\d{2}$/
const ISO = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

const ESTATUS = ['SIMPATIZANTE', 'MILITANTE', 'LIDERAZGO', 'INDECISO', 'BENEFICIARIO', 'REP_CASILLA', 'PROMOTOR', 'VOLUNTARIO']
const TIPOS = ['INE_FRENTE', 'INE_REVERSO', 'FOTO_CIUDADANO', 'FOTO_DOMICILIO', 'FOTO_FACHADA', 'FIRMA']
const MAX_ARCHIVO = 6 * 1024 * 1024

/** Tipos de imagen aceptados y cómo comprobar los primeros bytes. */
const FIRMAS_IMAGEN: Record<string, (b: Uint8Array) => boolean> = {
  'image/jpeg': (b) => b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff,
  'image/png': (b) => b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47,
  'image/webp': (b) => b[0] === 0x52 && b[1] === 0x49 && b[2] === 0x46 && b[3] === 0x46 && b[8] === 0x57 && b[9] === 0x45 && b[10] === 0x42 && b[11] === 0x50,
}

type Entrada = Record<string, unknown>

// ------------------------------------------------------------------ validación

/** Texto opcional: vacío o ausente es null. */
function texto(v: unknown, campo: string, max = 200): string | null {
  if (v === undefined || v === null) return null
  if (typeof v !== 'string') throw new ErrorApi(400, `${campo} debe ser texto`)
  const t = v.trim()
  if (!t) return null
  if (t.length > max) throw new ErrorApi(400, `${campo} es demasiado largo (máximo ${max})`)
  return t
}

function requerido(v: unknown, campo: string, max = 200): string {
  const t = texto(v, campo, max)
  if (!t) throw new ErrorApi(400, `Falta ${campo}`)
  return t
}

function entero(v: unknown, campo: string, min: number, max: number): number | null {
  if (v === undefined || v === null || v === '') return null
  if (typeof v !== 'number' || !Number.isInteger(v) || v < min || v > max) throw new ErrorApi(400, `${campo} debe ser un entero entre ${min} y ${max}`)
  return v
}

function decimal(v: unknown, campo: string, min: number, max: number): number | null {
  if (v === undefined || v === null) return null
  if (typeof v !== 'number' || !Number.isFinite(v) || v < min || v > max) throw new ErrorApi(400, `${campo} debe ser un número entre ${min} y ${max}`)
  return v
}

function instante(v: unknown, campo: string): string {
  if (typeof v !== 'string' || !ISO.test(v) || Number.isNaN(Date.parse(v))) throw new ErrorApi(400, `${campo} debe ser una fecha ISO-8601 UTC (aaaa-mm-ddThh:mm:ssZ)`)
  return v
}

function fechaNacimiento(v: unknown): string | null {
  const t = texto(v, 'fecha_nacimiento', 10)
  if (!t) return null
  if (!FECHA.test(t) || new Date(`${t}T00:00:00Z`).toISOString().slice(0, 10) !== t) throw new ErrorApi(400, 'fecha_nacimiento debe ser una fecha real aaaa-mm-dd')
  return t
}

function curpOClave(v: unknown, campo: string, formato: RegExp): string | null {
  const t = texto(v, campo, 18)?.toUpperCase() ?? null
  if (t && !formato.test(t)) throw new ErrorApi(400, `${campo} no tiene el formato correcto`)
  return t
}

function telefono(v: unknown): string | null {
  const t = texto(v, 'telefono', 20)
  if (!t) return null
  const d = t.replace(/[\s()-]/g, '')
  if (!/^\d{10}$/.test(d)) throw new ErrorApi(400, 'telefono debe tener 10 dígitos')
  return d
}

function tipoArchivo(v: string | undefined): string {
  const t = (v ?? '').toUpperCase()
  if (!TIPOS.includes(t)) throw new ErrorApi(400, `tipo inválido; usa ${TIPOS.join(', ')}`)
  return t
}

const uuidParam = (v: string | undefined) => {
  if (!v || !UUID.test(v)) throw new ErrorApi(400, 'uuid inválido')
  return v.toLowerCase()
}

/** Quien captura: ADMIN, CAPTURISTA o LIDER (no CONSULTA). */
async function capturador(c: Ctx): Promise<Usuario> {
  const u = await usuarioActual(c)
  if (!u) throw new ErrorApi(401, 'No autenticado')
  if (u.rol === 'CONSULTA') throw new ErrorApi(403, 'Tu rol solo permite consultar')
  return u
}

/** Revisión desde el sitio: solo ADMIN y CAPTURISTA (el padrón trae datos sensibles). */
async function revisor(c: Ctx, municipioId: number): Promise<Usuario> {
  const u = (await accesoMunicipio(c, municipioId))!
  if (u.rol === 'CONSULTA' || u.rol === 'LIDER') throw new ErrorApi(403, 'Tu rol no puede consultar el padrón de ciudadanos')
  return u
}

const NOMBRE_COMPLETO = "c.nombres || ' ' || c.apellido_paterno || COALESCE(' ' || c.apellido_materno, '')"

// ------------------------------------------------------------- app móvil

/**
 * Catálogos que la app guarda para capturar sin conexión: secciones, colonias (con los números de
 * sección en que están) y casillas del proceso más reciente.
 */
ciudadanos.get('/movil/municipios/:mid/catalogo', async (c) => {
  const mid = idParam(c.req.param('mid'), 'municipio')
  await accesoMunicipio(c, mid)
  const db = c.env.DB
  const [mun, secciones, colonias, casillas] = await db.batch([
    db.prepare('SELECT id, nombre FROM municipio WHERE id = ?').bind(mid),
    db.prepare('SELECT id, numero FROM seccion WHERE municipio_id = ? ORDER BY numero').bind(mid),
    db
      .prepare(
        `SELECT co.id, co.nombre, co.cp,
                json_group_array(s.numero) FILTER (WHERE s.numero IS NOT NULL) AS secciones
         FROM colonia co
         LEFT JOIN seccion_colonia sc ON sc.colonia_id = co.id
         LEFT JOIN seccion s ON s.id = sc.seccion_id
         WHERE co.municipio_id = ? GROUP BY co.id ORDER BY co.nombre`,
      )
      .bind(mid),
    db
      .prepare(
        `SELECT ca.id, s.numero AS seccion, ca.tipo
         FROM casilla ca JOIN seccion s ON s.id = ca.seccion_id
         WHERE s.municipio_id = ?
           AND ca.proceso_id = (SELECT id FROM proceso_electoral ORDER BY anio DESC, id DESC LIMIT 1)
         ORDER BY s.numero, ca.tipo`,
      )
      .bind(mid),
  ])
  if (!mun.results.length) throw new ErrorApi(404, 'El municipio no existe')
  return c.json({
    municipio: mun.results[0],
    secciones: secciones.results,
    colonias: (colonias.results as { id: number; nombre: string; cp: string | null; secciones: string | null }[]).map((r) => ({
      ...r,
      secciones: r.secciones ? JSON.parse(r.secciones) : [],
    })),
    casillas: casillas.results,
  })
})

/**
 * Alta de un ciudadano. `uuid` lo genera el celular: repetir la petición (reintento de la
 * sincronización) responde 200 con el mismo registro en lugar de duplicarlo. Si la CURP o la clave
 * de elector ya están registradas responde 409 con `duplicado`.
 */
ciudadanos.post('/movil/ciudadanos', async (c) => {
  const b = await cuerpo<Entrada>(c)
  const municipioId = idParam(String(b.municipio_id ?? ''), 'municipio_id')
  const u = (await accesoMunicipio(c, municipioId, true))!
  const db = c.env.DB

  const uuid = uuidParam(typeof b.uuid === 'string' ? b.uuid : undefined)
  const previo = await db.prepare('SELECT id, created_by FROM ciudadano WHERE uuid = ?').bind(uuid).first<{ id: number; created_by: number }>()
  if (previo) {
    if (previo.created_by !== u.id) throw new ErrorApi(409, 'Ese uuid ya lo usó otro usuario')
    return c.json({ id: previo.id, uuid, ya_existia: true })
  }

  const curp = curpOClave(b.curp, 'curp', CURP)
  const clave = curpOClave(b.clave_elector, 'clave_elector', CLAVE)
  const sexo = texto(b.sexo, 'sexo', 1)?.toUpperCase() ?? null
  if (sexo && sexo !== 'H' && sexo !== 'M') throw new ErrorApi(400, 'sexo debe ser H o M')
  const correo = texto(b.correo, 'correo', 120)
  if (correo && !EMAIL.test(correo)) throw new ErrorApi(400, 'correo no es válido')
  const estatus = texto(b.estatus, 'estatus', 20)
  if (estatus && !ESTATUS.includes(estatus)) throw new ErrorApi(400, `estatus inválido; usa ${ESTATUS.join(', ')}`)
  const latitud = decimal(b.latitud, 'latitud', -90, 90)
  const longitud = decimal(b.longitud, 'longitud', -180, 180)
  if ((latitud === null) !== (longitud === null)) throw new ErrorApi(400, 'latitud y longitud van juntas')
  const seccionNumero = entero(b.seccion, 'seccion', 1, 9999)
  const coloniaId = entero(b.colonia_id, 'colonia_id', 1, Number.MAX_SAFE_INTEGER)
  const casillaId = entero(b.casilla_id, 'casilla_id', 1, Number.MAX_SAFE_INTEGER)

  const datos = {
    nombres: requerido(b.nombres, 'nombres', 100),
    apellido_paterno: requerido(b.apellido_paterno, 'apellido_paterno', 100),
    apellido_materno: texto(b.apellido_materno, 'apellido_materno', 100),
    fecha_nacimiento: fechaNacimiento(b.fecha_nacimiento),
    domicilio: texto(b.domicilio, 'domicilio', 300),
    anio_registro: entero(b.anio_registro, 'anio_registro', 1900, 2100),
    vigencia: entero(b.vigencia, 'vigencia', 1900, 2100),
    telefono: telefono(b.telefono),
    ocupacion: texto(b.ocupacion, 'ocupacion', 100),
    zona: texto(b.zona, 'zona', 60),
    ruta: texto(b.ruta, 'ruta', 60),
    distrito_local: texto(b.distrito_local, 'distrito_local', 60),
    distrito_federal: texto(b.distrito_federal, 'distrito_federal', 60),
    precision_m: decimal(b.precision_m, 'precision_m', 0, 1_000_000),
    notas: texto(b.notas, 'notas', 1000),
    consentimiento_at: instante(b.consentimiento_at, 'consentimiento_at'),
    capturado_at: instante(b.capturado_at, 'capturado_at'),
  }

  // Referencias: deben pertenecer al municipio donde se captura.
  const seccion = seccionNumero
    ? await db.prepare('SELECT id FROM seccion WHERE municipio_id = ? AND numero = ?').bind(municipioId, seccionNumero).first<{ id: number }>()
    : null
  if (coloniaId && !(await db.prepare('SELECT 1 FROM colonia WHERE id = ? AND municipio_id = ?').bind(coloniaId, municipioId).first())) {
    throw new ErrorApi(400, 'La colonia no existe en este municipio')
  }
  if (
    casillaId &&
    !(await db
      .prepare('SELECT 1 FROM casilla ca JOIN seccion s ON s.id = ca.seccion_id WHERE ca.id = ? AND s.municipio_id = ?')
      .bind(casillaId, municipioId)
      .first())
  ) {
    throw new ErrorApi(400, 'La casilla no existe en este municipio')
  }

  try {
    const r = await db
      .prepare(
        `INSERT INTO ciudadano
           (uuid, municipio_id, nombres, apellido_paterno, apellido_materno, curp, clave_elector, fecha_nacimiento, sexo,
            domicilio, seccion_numero, seccion_id, anio_registro, vigencia, telefono, correo, ocupacion,
            colonia_id, casilla_id, zona, ruta, distrito_local, distrito_federal, estatus,
            latitud, longitud, precision_m, notas, consentimiento_at, capturado_at, created_by)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
         RETURNING id`,
      )
      .bind(
        uuid, municipioId, datos.nombres, datos.apellido_paterno, datos.apellido_materno, curp, clave, datos.fecha_nacimiento, sexo,
        datos.domicilio, seccionNumero, seccion?.id ?? null, datos.anio_registro, datos.vigencia, datos.telefono, correo, datos.ocupacion,
        coloniaId, casillaId, datos.zona, datos.ruta, datos.distrito_local, datos.distrito_federal, estatus,
        latitud, longitud, datos.precision_m, datos.notas, datos.consentimiento_at, datos.capturado_at, u.id,
      )
      .first<{ id: number }>()
    return c.json({ id: r!.id, uuid }, 201)
  } catch (e) {
    if (!esUnico(e)) throw e
    // Carrera con un reintento (mismo uuid) o persona ya registrada.
    const dup = await db
      .prepare(
        `SELECT c.id, c.uuid FROM ciudadano c
         WHERE c.deleted_at IS NULL AND (c.uuid = ?1 OR (?2 IS NOT NULL AND c.curp = ?2) OR (?3 IS NOT NULL AND c.clave_elector = ?3))
         ORDER BY (c.uuid = ?1) DESC LIMIT 1`,
      )
      .bind(uuid, curp, clave)
      .first<{ id: number; uuid: string }>()
    if (dup?.uuid === uuid) return c.json({ id: dup.id, uuid, ya_existia: true })
    // Se guarda el intento para el coordinador general. Al líder no se le dice quién lo había registrado.
    if (dup) {
      await db
        .prepare(
          `INSERT OR IGNORE INTO intento_duplicado
             (uuid, municipio_id, ciudadano_id, intentado_por, nombre, curp, clave_elector, telefono, seccion_numero, capturado_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        )
        .bind(
          uuid, municipioId, dup.id, u.id,
          [datos.nombres, datos.apellido_paterno, datos.apellido_materno].filter(Boolean).join(' '),
          curp, clave, datos.telefono, seccionNumero, datos.capturado_at,
        )
        .run()
    }
    return c.json({ error: 'Esta persona ya está registrada' }, 409)
  }
})

/**
 * Sube (o reemplaza) una foto o la firma de un registro. El cuerpo es la imagen tal cual
 * (`Content-Type: image/jpeg|png|webp`, máximo 6 MB). Solo quien capturó el registro, o un ADMIN.
 */
ciudadanos.put('/movil/ciudadanos/:uuid/archivos/:tipo', async (c) => {
  const u = await capturador(c)
  const uuid = uuidParam(c.req.param('uuid'))
  const tipo = tipoArchivo(c.req.param('tipo'))
  const reg = await c.env.DB.prepare('SELECT id, created_by, curp FROM ciudadano WHERE uuid = ? AND deleted_at IS NULL').bind(uuid).first<{ id: number; created_by: number; curp: string | null }>()
  if (!reg) throw new ErrorApi(404, 'El registro no existe')
  if (reg.created_by !== u.id && u.rol !== 'ADMIN') throw new ErrorApi(403, 'Solo quien capturó el registro puede subir sus archivos')

  const mime = (c.req.header('Content-Type') ?? '').split(';')[0].trim().toLowerCase()
  const firma = FIRMAS_IMAGEN[mime]
  if (!firma) throw new ErrorApi(400, `Content-Type inválido; usa ${Object.keys(FIRMAS_IMAGEN).join(', ')}`)
  const datos = await c.req.arrayBuffer()
  if (datos.byteLength === 0) throw new ErrorApi(400, 'El archivo está vacío')
  if (datos.byteLength > MAX_ARCHIVO) throw new ErrorApi(400, 'El archivo pesa más de 6 MB')
  if (!firma(new Uint8Array(datos, 0, Math.min(12, datos.byteLength)))) throw new ErrorApi(400, 'El contenido no corresponde al Content-Type')

  // Carpeta por CURP para encontrar las fotos de una persona en R2: ciudadanos/<CURP>/ine_frente.jpg. Sin CURP
  // (captura manual) se usa el id. La BD guarda la clave exacta (`clave_r2`), así que el sitio no depende de este nombre.
  const ext = mime === 'image/jpeg' ? 'jpg' : mime === 'image/png' ? 'png' : 'webp'
  const carpeta = reg.curp ? reg.curp : `sin-curp/${reg.id}`
  const clave = `ciudadanos/${carpeta}/${tipo.toLowerCase()}.${ext}`
  const previa = await c.env.DB.prepare('SELECT clave_r2 FROM ciudadano_archivo WHERE ciudadano_id = ? AND tipo = ?').bind(reg.id, tipo).first<{ clave_r2: string }>()
  await c.env.ARCHIVOS.put(clave, datos, { httpMetadata: { contentType: mime } })
  if (previa && previa.clave_r2 !== clave) await c.env.ARCHIVOS.delete(previa.clave_r2)
  await c.env.DB.prepare(
    `INSERT INTO ciudadano_archivo (ciudadano_id, tipo, clave_r2, mime, bytes) VALUES (?1, ?2, ?3, ?4, ?5)
     ON CONFLICT (ciudadano_id, tipo) DO UPDATE SET clave_r2 = ?3, mime = ?4, bytes = ?5,
       created_at = strftime('%Y-%m-%dT%H:%M:%SZ', 'now')`,
  )
    .bind(reg.id, tipo, clave, mime, datos.byteLength)
    .run()
  return c.json({ ok: true, bytes: datos.byteLength })
})

/**
 * Registros del propio usuario: cuántos lleva (total, hoy y esta semana, con hora de México, UTC-6)
 * y la lista de personas que registró, la más reciente primero. ?pagina= · ?limite= (máx. 100)
 */
ciudadanos.get('/movil/ciudadanos', async (c) => {
  const u = await capturador(c)
  const pagina = Math.max(1, Number(c.req.query('pagina')) || 1)
  const limite = Math.min(100, Math.max(1, Number(c.req.query('limite')) || 50))
  const db = c.env.DB
  const [cuenta, filas] = await db.batch([
    db
      .prepare(
        `SELECT count(*) AS total,
                COALESCE(sum(date(created_at, '-6 hours') = date('now', '-6 hours')), 0) AS hoy,
                COALESCE(sum(date(created_at, '-6 hours') >= date('now', '-6 hours', 'weekday 0', '-6 days')), 0) AS semana
         FROM ciudadano WHERE created_by = ? AND deleted_at IS NULL`,
      )
      .bind(u.id),
    db
      .prepare(
        `SELECT c.uuid, ${NOMBRE_COMPLETO} AS nombre, c.seccion_numero AS seccion, c.created_at
         FROM ciudadano c WHERE c.created_by = ? AND c.deleted_at IS NULL
         ORDER BY c.id DESC LIMIT ? OFFSET ?`,
      )
      .bind(u.id, limite, (pagina - 1) * limite),
  ])
  return c.json({ ...(cuenta.results[0] as object), pagina, filas: filas.results })
})

// ------------------------------------------------------ revisión en el sitio

/**
 * Padrón del municipio (ADMIN y CAPTURISTA). ?q= nombre, CURP, clave o teléfono · ?estatus= ·
 * ?capturista= id de usuario · ?seccion= número · ?pagina= · ?limite= (máx. 100)
 */
ciudadanos.get('/municipios/:mid/ciudadanos', async (c) => {
  const mid = idParam(c.req.param('mid'), 'municipio')
  await revisor(c, mid)
  const q = (c.req.query('q') ?? '').trim()
  const estatus = c.req.query('estatus')
  const where = ['c.municipio_id = ?', 'c.deleted_at IS NULL']
  const args: unknown[] = [mid]
  if (q) {
    where.push(`(${NOMBRE_COMPLETO} LIKE ? OR c.curp LIKE ? OR c.clave_elector LIKE ? OR c.telefono LIKE ?)`)
    args.push(`%${q}%`, `${q.toUpperCase()}%`, `${q.toUpperCase()}%`, `%${q}%`)
  }
  if (estatus) {
    if (!ESTATUS.includes(estatus)) throw new ErrorApi(400, `estatus inválido; usa ${ESTATUS.join(', ')}`)
    where.push('c.estatus = ?')
    args.push(estatus)
  }
  if (c.req.query('capturista')) {
    where.push('c.created_by = ?')
    args.push(idParam(c.req.query('capturista'), 'capturista'))
  }
  if (c.req.query('seccion')) {
    where.push('c.seccion_numero = ?')
    args.push(idParam(c.req.query('seccion'), 'seccion'))
  }
  const pagina = Math.max(1, Number(c.req.query('pagina')) || 1)
  const limite = Math.min(100, Math.max(1, Number(c.req.query('limite')) || 50))
  const db = c.env.DB
  const [cuenta, filas] = await db.batch([
    db.prepare(`SELECT count(*) AS total FROM ciudadano c WHERE ${where.join(' AND ')}`).bind(...args),
    db
      .prepare(
        `SELECT c.id, c.uuid, ${NOMBRE_COMPLETO} AS nombre, c.nombres, c.apellido_paterno, c.apellido_materno,
                c.curp, c.clave_elector, c.fecha_nacimiento, c.sexo, c.domicilio, c.seccion_numero AS seccion,
                c.anio_registro, c.vigencia, c.telefono, c.correo, c.ocupacion,
                c.colonia_id, co.nombre AS colonia, c.casilla_id, ca.tipo AS casilla,
                c.zona, c.ruta, c.distrito_local, c.distrito_federal, c.estatus,
                c.latitud, c.longitud, c.precision_m, c.notas, c.consentimiento_at, c.capturado_at, c.created_at,
                c.created_by, u.nombre AS capturista,
                (SELECT json_group_array(a.tipo) FROM ciudadano_archivo a WHERE a.ciudadano_id = c.id) AS archivos
         FROM ciudadano c
         JOIN usuario u ON u.id = c.created_by
         LEFT JOIN colonia co ON co.id = c.colonia_id
         LEFT JOIN casilla ca ON ca.id = c.casilla_id
         WHERE ${where.join(' AND ')}
         ORDER BY c.id DESC LIMIT ? OFFSET ?`,
      )
      .bind(...args, limite, (pagina - 1) * limite),
  ])
  return c.json({
    total: (cuenta.results[0] as { total: number }).total,
    pagina,
    filas: (filas.results as { archivos: string }[]).map((f) => ({ ...f, archivos: JSON.parse(f.archivos) })),
  })
})

/**
 * Intentos de registrar a alguien ya registrado (solo ADMIN). Cada fila trae quién lo intentó y el registro original
 * con quién lo capturó. ?q= nombre, CURP o clave · ?intentado_por= id de usuario · ?pagina= · ?limite= (máx. 100)
 */
ciudadanos.get('/municipios/:mid/duplicados', async (c) => {
  const mid = idParam(c.req.param('mid'), 'municipio')
  const u = (await accesoMunicipio(c, mid))!
  if (u.rol !== 'ADMIN') throw new ErrorApi(403, 'Solo el administrador consulta los duplicados')
  const q = (c.req.query('q') ?? '').trim()
  const where = ['i.municipio_id = ?']
  const args: unknown[] = [mid]
  if (q) {
    where.push('(i.nombre LIKE ? OR i.curp LIKE ? OR i.clave_elector LIKE ?)')
    args.push(`%${q}%`, `${q.toUpperCase()}%`, `${q.toUpperCase()}%`)
  }
  if (c.req.query('intentado_por')) {
    where.push('i.intentado_por = ?')
    args.push(idParam(c.req.query('intentado_por'), 'intentado_por'))
  }
  const pagina = Math.max(1, Number(c.req.query('pagina')) || 1)
  const limite = Math.min(100, Math.max(1, Number(c.req.query('limite')) || 50))
  const db = c.env.DB
  const [cuenta, filas] = await db.batch([
    db.prepare(`SELECT count(*) AS total FROM intento_duplicado i WHERE ${where.join(' AND ')}`).bind(...args),
    db
      .prepare(
        `SELECT i.id, i.nombre, i.curp, i.clave_elector, i.telefono, i.seccion_numero AS seccion, i.created_at,
                i.intentado_por, ui.nombre AS intento_nombre,
                c.id AS original_id, ${NOMBRE_COMPLETO} AS original_nombre, c.created_at AS original_fecha,
                uo.nombre AS original_capturista,
                (SELECT count(*) FROM intento_duplicado x WHERE x.ciudadano_id = i.ciudadano_id) AS veces
         FROM intento_duplicado i
         JOIN usuario ui ON ui.id = i.intentado_por
         JOIN ciudadano c ON c.id = i.ciudadano_id
         JOIN usuario uo ON uo.id = c.created_by
         WHERE ${where.join(' AND ')}
         ORDER BY i.id DESC LIMIT ? OFFSET ?`,
      )
      .bind(...args, limite, (pagina - 1) * limite),
  ])
  return c.json({ total: (cuenta.results[0] as { total: number }).total, pagina, filas: filas.results })
})

/** Descarga una foto o la firma de un registro (ADMIN y CAPTURISTA del municipio). */
ciudadanos.get('/ciudadanos/:id/archivos/:tipo', async (c) => {
  const id = idParam(c.req.param('id'))
  const tipo = tipoArchivo(c.req.param('tipo'))
  const reg = await c.env.DB.prepare('SELECT municipio_id FROM ciudadano WHERE id = ? AND deleted_at IS NULL').bind(id).first<{ municipio_id: number }>()
  if (!reg) throw new ErrorApi(404, 'El registro no existe')
  await revisor(c, reg.municipio_id)
  const meta = await c.env.DB.prepare('SELECT clave_r2, mime FROM ciudadano_archivo WHERE ciudadano_id = ? AND tipo = ?').bind(id, tipo).first<{ clave_r2: string; mime: string }>()
  const obj = meta ? await c.env.ARCHIVOS.get(meta.clave_r2) : null
  if (!meta || !obj) throw new ErrorApi(404, 'El registro no tiene ese archivo')
  return new Response(obj.body, {
    headers: { 'Content-Type': meta.mime, 'Cache-Control': 'private, max-age=300', 'X-Content-Type-Options': 'nosniff' },
  })
})

export default ciudadanos
