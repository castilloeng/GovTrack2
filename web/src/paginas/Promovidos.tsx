import { useEffect, useState } from 'react'
import Shell from '../componentes/Shell'
import { Encabezado } from '../componentes/ui'
import { useContexto } from '../componentes/Contexto'
import { useApi } from '../api'
import { navegar } from '../router'
import { cuando, n, nombrePropio, telefono } from '../formato'
import { IcoBuscar } from '../iconos'

// Promovidos: las personas que el equipo registra con la app (padrón `ciudadano`). La pestaña Duplicados (solo ADMIN)
// muestra los intentos de registrar a alguien que ya estaba registrado; la app no le dice al líder quién lo había capturado.

type Promovido = {
  id: number
  nombre: string
  curp: string | null
  telefono: string | null
  seccion: number | null
  colonia: string | null
  capturista: string
  created_at: string
}
type Duplicado = {
  id: number
  nombre: string
  curp: string | null
  clave_elector: string | null
  telefono: string | null
  seccion: number | null
  created_at: string
  intento_nombre: string
  original_nombre: string
  original_fecha: string
  original_capturista: string
  veces: number
}
type Pagina<T> = { total: number; pagina: number; filas: T[] }

const LIMITE = 50

export default function Promovidos({ pestana }: { pestana: 'promovidos' | 'duplicados' }) {
  const { usuario, municipioId, municipio } = useContexto()
  const esAdmin = usuario.rol === 'ADMIN'
  const verDuplicados = pestana === 'duplicados' && esAdmin
  const [texto, setTexto] = useState('')
  const [q, setQ] = useState('')
  const [pagina, setPagina] = useState(1)

  useEffect(() => {
    const t = setTimeout(() => {
      setQ(texto.trim())
      setPagina(1)
    }, 300)
    return () => clearTimeout(t)
  }, [texto])

  const ruta = (recurso: string) => {
    const p = new URLSearchParams({ pagina: String(pagina), limite: String(LIMITE) })
    if (q) p.set('q', q)
    return `/municipios/${municipioId}/${recurso}?${p}`
  }
  const lista = useApi<Pagina<Promovido>>(municipioId && !verDuplicados ? ruta('ciudadanos') : null)
  const dups = useApi<Pagina<Duplicado>>(municipioId && verDuplicados ? ruta('duplicados') : null)
  const conteo = useApi<Pagina<Duplicado>>(municipioId && esAdmin ? `/municipios/${municipioId}/duplicados?limite=1` : null)
  const actual = verDuplicados ? dups : lista
  const total = actual.datos?.total ?? 0

  const cambiar = (p: 'promovidos' | 'duplicados') => {
    setPagina(1)
    navegar(p === 'promovidos' ? '/promovidos' : '/promovidos/duplicados')
  }

  if (usuario.rol === 'CONSULTA' || usuario.rol === 'LIDER') {
    return (
      <Shell>
        <main className="contenido">
          <Encabezado titulo="Promovidos" />
          <section className="card vacio" role="alert">
            Tu rol no puede consultar el padrón de promovidos.
          </section>
        </main>
      </Shell>
    )
  }

  return (
    <Shell>
      <main className="contenido">
        <Encabezado titulo="Promovidos" desc={`Personas registradas con la app en ${municipio}.`} />

        <div className="tabs" role="tablist" aria-label="Promovidos" style={{ marginBottom: 16 }}>
          <button className="tab" role="tab" type="button" aria-selected={!verDuplicados} onClick={() => cambiar('promovidos')}>
            Promovidos
          </button>
          {esAdmin && (
            <button className="tab" role="tab" type="button" aria-selected={verDuplicados} onClick={() => cambiar('duplicados')}>
              Duplicados{conteo.datos ? ` (${n(conteo.datos.total)})` : ''}
            </button>
          )}
        </div>

        <div className="filtros">
          <label className="campo-busqueda">
            <IcoBuscar />
            <input
              type="search"
              aria-label="Buscar"
              placeholder={verDuplicados ? 'Nombre, CURP o clave de elector' : 'Nombre, teléfono, CURP o clave de elector'}
              value={texto}
              onChange={(e) => setTexto(e.target.value)}
            />
          </label>
        </div>

        <section className="card" style={{ overflow: 'hidden' }} aria-busy={actual.cargando}>
          {actual.error ? (
            <div className="vacio" role="alert">
              {actual.error.message}{' '}
              <button type="button" className="link-btn" onClick={actual.recargar}>
                Reintentar
              </button>
            </div>
          ) : !actual.datos ? (
            <div className="vacio">Cargando…</div>
          ) : verDuplicados ? (
            <TablaDuplicados filas={dups.datos!.filas} />
          ) : (
            <TablaPromovidos filas={lista.datos!.filas} />
          )}
          {actual.datos && !actual.error && actual.datos.filas.length === 0 && (
            <div className="vacio">{verDuplicados ? 'Nadie ha intentado registrar a un promovido repetido.' : 'Todavía no hay promovidos registrados.'}</div>
          )}
          {actual.datos && total > 0 && (
            <div className="paginacion" style={{ borderTop: '1px solid var(--line-soft)' }}>
              <span>
                <span className="num">
                  {n((pagina - 1) * LIMITE + 1)}–{n(Math.min(pagina * LIMITE, total))}
                </span>{' '}
                de <span className="num">{n(total)}</span> {verDuplicados ? 'intentos' : 'promovidos'}
              </span>
              <div className="acciones" style={{ gap: 6 }}>
                <button type="button" className="btn sm" disabled={pagina === 1} onClick={() => setPagina((p) => p - 1)}>
                  Anterior
                </button>
                <button type="button" className="btn sm" disabled={pagina * LIMITE >= total} onClick={() => setPagina((p) => p + 1)}>
                  Siguiente
                </button>
              </div>
            </div>
          )}
        </section>
      </main>
    </Shell>
  )
}

function TablaPromovidos({ filas }: { filas: Promovido[] }) {
  return (
    <div className="tbl-wrap">
      <table className="tbl apilable">
        <thead>
          <tr>
            <th>Promovido</th>
            <th>Teléfono</th>
            <th>Sección</th>
            <th>Colonia</th>
            <th>Lo registró</th>
            <th>Fecha</th>
          </tr>
        </thead>
        <tbody>
          {filas.map((f) => (
            <tr key={f.id}>
              <td>
                <div style={{ fontWeight: 600 }}>{nombrePropio(f.nombre)}</div>
                {f.curp && <div className="nota num">{f.curp}</div>}
              </td>
              <td data-label="Teléfono" className="num">{telefono(f.telefono) || <span className="muted">—</span>}</td>
              <td data-label="Sección" className="num">{f.seccion ?? <span className="muted">—</span>}</td>
              <td data-label="Colonia">{f.colonia ? nombrePropio(f.colonia) : <span className="muted">—</span>}</td>
              <td data-label="Lo registró">{f.capturista}</td>
              <td data-label="Fecha">{cuando(f.created_at)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function TablaDuplicados({ filas }: { filas: Duplicado[] }) {
  return (
    <div className="tbl-wrap">
      <table className="tbl apilable">
        <thead>
          <tr>
            <th>Lo intentó registrar</th>
            <th>Quién lo intentó</th>
            <th>Ya estaba registrado</th>
            <th className="r">Intentos</th>
            <th>Fecha del intento</th>
          </tr>
        </thead>
        <tbody>
          {filas.map((f) => (
            <tr key={f.id}>
              <td>
                <div style={{ fontWeight: 600 }}>{nombrePropio(f.nombre)}</div>
                <div className="nota num">{f.curp ?? f.clave_elector ?? ''}</div>
              </td>
              <td data-label="Quién lo intentó">{f.intento_nombre}</td>
              <td data-label="Ya estaba registrado">
                {f.original_capturista}
                <div className="nota">{cuando(f.original_fecha)}</div>
              </td>
              <td data-label="Intentos" className="r num">{n(f.veces)}</td>
              <td data-label="Fecha del intento">{cuando(f.created_at)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
