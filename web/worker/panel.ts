import { Hono } from 'hono'
import { accesoMunicipio, idParam, type Ctx, type Env } from './comun'

// Panel del municipio (DISENO.md §5 "Panel del municipio"): indicadores, resultado por elección y actividad reciente.
// La tabla "Coordinadores por sección" usa GET /municipios/:mid/secciones (geografia.ts).

const panel = new Hono<Env>()

/** Proceso pedido en ?proceso= o, si no viene, el más reciente. */
async function procesoId(c: Ctx): Promise<number | null> {
  const q = c.req.query('proceso')
  if (q) return idParam(q, 'proceso')
  const r = await c.env.DB.prepare('SELECT id FROM proceso_electoral ORDER BY anio DESC, id DESC LIMIT 1').first<{ id: number }>()
  return r?.id ?? null
}

/**
 * Indicadores del municipio y votación total de cada elección del proceso. El equipo cuenta solo a las personas
 * dadas de alta y activas (coordinadores de sección, líderes territoriales y promotores); `ciudadanos` son los
 * promovidos registrados desde la app.
 */
panel.get('/municipios/:mid/panel', async (c) => {
  const mid = idParam(c.req.param('mid'), 'municipio')
  await accesoMunicipio(c, mid)
  const proceso = await procesoId(c)
  const db = c.env.DB

  const [kpis, elecciones, votos] = await db.batch([
    db.prepare(
      `SELECT (SELECT count(*) FROM seccion WHERE municipio_id = ?1) AS secciones,
              (SELECT count(DISTINCT x.seccion_id) FROM integrante_seccion x
                 JOIN integrante i ON i.id = x.integrante_id AND i.deleted_at IS NULL AND i.municipio_id = ?1) AS secciones_cubiertas,
              (SELECT count(*) FROM integrante WHERE municipio_id = ?1 AND deleted_at IS NULL AND nivel = 'COORDINADOR_SECCION') AS coordinadores,
              (SELECT count(*) FROM integrante WHERE municipio_id = ?1 AND deleted_at IS NULL AND nivel = 'LIDER_TERRITORIAL') AS lideres,
              (SELECT count(*) FROM integrante WHERE municipio_id = ?1 AND deleted_at IS NULL AND nivel = 'PROMOTOR') AS promotores,
              (SELECT count(*) FROM ciudadano WHERE municipio_id = ?1 AND deleted_at IS NULL) AS ciudadanos,
              (SELECT coalesce(sum(k.lista_nominal), 0) FROM casilla k JOIN seccion s ON s.id = k.seccion_id
                 WHERE s.municipio_id = ?1 AND k.proceso_id = ?2) AS ln`,
    ).bind(mid, proceso),
    // Lista nominal de las casillas con resultados en cada elección (base de la participación).
    db.prepare(
      `SELECT e.id, e.cargo,
              (SELECT coalesce(sum(k.lista_nominal), 0) FROM casilla k JOIN seccion s ON s.id = k.seccion_id
                 WHERE s.municipio_id = ?1 AND k.proceso_id = e.proceso_id
                   AND EXISTS (SELECT 1 FROM resultado r WHERE r.casilla_id = k.id AND r.eleccion_id = e.id)) AS ln
       FROM eleccion e WHERE e.proceso_id = ?2 ORDER BY e.id`,
    ).bind(mid, proceso),
    db.prepare(
      `SELECT r.eleccion_id, p.siglas, sum(r.votos) AS votos
       FROM resultado r
       JOIN eleccion e ON e.id = r.eleccion_id
       JOIN casilla k ON k.id = r.casilla_id
       JOIN seccion s ON s.id = k.seccion_id
       JOIN partido p ON p.id = r.partido_id
       WHERE e.proceso_id = ?2 AND s.municipio_id = ?1
       GROUP BY r.eleccion_id, p.id
       ORDER BY votos DESC`,
    ).bind(mid, proceso),
  ])

  const vs = votos.results as { eleccion_id: number; siglas: string; votos: number }[]
  return c.json({
    ...(kpis.results[0] as Record<string, number>),
    proceso_id: proceso,
    elecciones: (elecciones.results as { id: number; cargo: string; ln: number }[]).map((e) => {
      const partidos = vs.filter((v) => v.eleccion_id === e.id).map(({ siglas, votos }) => ({ siglas, votos }))
      return { ...e, votos: partidos.reduce((t, p) => t + p.votos, 0), partidos }
    }),
  })
})

/**
 * Actividad reciente del municipio: altas y bajas del equipo e importaciones, la más reciente primero.
 * ?limite= (máx. 50, por omisión 10)
 */
panel.get('/municipios/:mid/actividad', async (c) => {
  const mid = idParam(c.req.param('mid'), 'municipio')
  await accesoMunicipio(c, mid)
  const limite = Math.min(50, Math.max(1, Number(c.req.query('limite')) || 10))

  const { results } = await c.env.DB.prepare(
    `SELECT * FROM (
       SELECT 'alta' AS tipo, i.created_at AS fecha, i.nombre AS persona, i.nivel AS nivel,
              u.nombre AS usuario, NULL AS archivo, NULL AS destino, NULL AS filas_ok, NULL AS filas_error
       FROM integrante i LEFT JOIN usuario u ON u.id = i.created_by
       WHERE i.municipio_id = ?1
       UNION ALL
       SELECT 'baja', i.deleted_at, i.nombre, i.nivel, NULL, NULL, NULL, NULL, NULL
       FROM integrante i WHERE i.municipio_id = ?1 AND i.deleted_at IS NOT NULL
       UNION ALL
       SELECT 'importacion', i.created_at, NULL, NULL, u.nombre, i.archivo, i.destino, i.filas_ok, i.filas_error
       FROM importacion i JOIN usuario u ON u.id = i.usuario_id
       WHERE i.municipio_id = ?1 OR i.municipio_id IS NULL)
     ORDER BY fecha DESC LIMIT ?2`,
  )
    .bind(mid, limite)
    .all<Record<string, unknown> & { tipo: string }>()

  // Cada tipo devuelve solo sus campos.
  return c.json(
    results.map(({ tipo, fecha, persona, nivel, usuario, archivo, destino, filas_ok, filas_error }) =>
      tipo === 'importacion' ? { tipo, fecha, usuario, archivo, destino, filas_ok, filas_error } : { tipo, fecha, persona, nivel, usuario },
    ),
  )
})

export default panel
