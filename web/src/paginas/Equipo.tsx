import { useState, type ReactNode } from 'react'
import Shell from '../componentes/Shell'
import Hoja from '../componentes/Hoja'
import DispositivosHoja from '../componentes/DispositivosHoja'
import { Encabezado } from '../componentes/ui'
import { useContexto } from '../componentes/Contexto'
import { Formulario, useEnvio } from '../componentes/FormulariosGeografia'
import { api, useApi, type Integrante, type NivelIntegrante, type Pagina, type SeccionFila } from '../api'
import { NIVEL_NOMBRE, SUPERIORES } from '../datos'
import { cuando, n, numSeccion } from '../formato'
import { IcoMas } from '../iconos'

// Equipo de promoción (Administración → Estructura). Solo el ADMIN (coordinador general) da de alta coordinadores de
// sección, líderes territoriales y promotores. Ver diseno/ESTRUCTURA_PROMOVIDOS.md.

type Nodo = Integrante & { hijos: Nodo[]; rama: number; profundidad: number }

function armarArbol(lista: Integrante[]): Nodo[] {
  const nodos = new Map(lista.map((i) => [i.id, { ...i, hijos: [], rama: i.capturados, profundidad: 0 } as Nodo]))
  const raices: Nodo[] = []
  for (const nodo of nodos.values()) {
    const padre = nodo.superior_id ? nodos.get(nodo.superior_id) : undefined
    ;(padre ? padre.hijos : raices).push(nodo)
  }
  const sumar = (x: Nodo, p: number): number => {
    x.profundidad = p
    x.rama = x.capturados + x.hijos.reduce((t, h) => t + sumar(h, p + 1), 0)
    return x.rama
  }
  raices.forEach((r) => sumar(r, 0))
  return raices
}

function aplanar(nodos: Nodo[]): Nodo[] {
  return nodos.flatMap((x) => [x, ...aplanar(x.hijos)])
}

type Formulario = { modo: 'nuevo'; nivel: NivelIntegrante; superior: number | null } | { modo: 'editar'; integrante: Integrante }

export default function Equipo() {
  const { usuario, municipioId, municipio } = useContexto()
  const esAdmin = usuario.rol === 'ADMIN'
  const { datos, error, cargando, recargar } = useApi<Integrante[]>(esAdmin && municipioId ? `/municipios/${municipioId}/integrantes` : null)
  const [formulario, setFormulario] = useState<Formulario | null>(null)
  const [telefonos, setTelefonos] = useState<{ id: number; nombre: string } | null>(null)
  const [fallo, setFallo] = useState<string | null>(null)

  if (!esAdmin) {
    return (
      <Shell>
        <main className="contenido">
          <Encabezado titulo="Coordinadores y promotores" />
          <section className="card vacio" role="alert">
            Solo el administrador puede dar de alta al equipo de promoción.
          </section>
        </main>
      </Shell>
    )
  }

  const arbol = datos ? armarArbol(datos) : []
  const filas = aplanar(arbol)
  const total = arbol.reduce((t, r) => t + r.rama, 0)

  async function accion(f: () => Promise<void>) {
    setFallo(null)
    try {
      await f()
      recargar()
    } catch (e) {
      setFallo(e instanceof Error ? e.message : 'No se pudo completar')
    }
  }

  const darAcceso = (i: Integrante) =>
    accion(async () => {
      const r = await api<Integrante>(`/integrantes/${i.id}`, { metodo: 'PATCH', datos: { acceso: true } })
      if (r.usuario_id) setTelefonos({ id: r.usuario_id, nombre: i.nombre })
    })

  const baja = (i: Integrante) => {
    if (!confirm(`¿Dar de baja a ${i.nombre}? Pierde el acceso a la app; sus registros se conservan.`)) return
    return accion(async () => {
      await api(`/integrantes/${i.id}`, { metodo: 'DELETE' })
    })
  }

  return (
    <Shell>
      <main className="contenido">
        <Encabezado titulo="Coordinadores y promotores" desc={`Equipo de promoción de ${municipio}. Cada persona depende de una sola de arriba.`}>
          <div className="barra-movil">
            <button className="btn pri" type="button" onClick={() => setFormulario({ modo: 'nuevo', nivel: 'COORDINADOR_SECCION', superior: null })}>
              <IcoMas />
              Agregar persona
            </button>
          </div>
        </Encabezado>

        {fallo && (
          <p className="tag warn" role="alert" style={{ whiteSpace: 'normal', marginBottom: 12 }}>
            {fallo}
          </p>
        )}

        <section className="card" style={{ overflow: 'hidden' }} aria-busy={cargando}>
          {error ? (
            <div className="vacio" role="alert">
              {error.message}{' '}
              <button type="button" className="link-btn" onClick={recargar}>
                Reintentar
              </button>
            </div>
          ) : !datos ? (
            <div className="vacio">Cargando…</div>
          ) : (
            <div className="tbl-wrap">
              <table className="tbl apilable">
                <thead>
                  <tr>
                    <th>Persona</th>
                    <th>Teléfono</th>
                    <th className="r">Promovidos</th>
                    <th>App</th>
                    <th aria-label="Acciones" />
                  </tr>
                </thead>
                <tbody>
                  <tr>
                    <td>
                      <div style={{ fontWeight: 600 }}>Coordinador general</div>
                      <div className="nota" style={{ fontWeight: 400 }}>
                        Administra el sitio
                      </div>
                    </td>
                    <td />
                    <td className="r num">{n(total)}</td>
                    <td />
                    <td />
                  </tr>
                  {filas.length === 0 && (
                    <tr>
                      <td colSpan={5} className="vacio">
                        Todavía no hay nadie. Agrega al primer coordinador de sección.
                      </td>
                    </tr>
                  )}
                  {filas.map((i) => (
                    <tr key={i.id}>
                      <td style={{ paddingLeft: 16 + (i.profundidad + 1) * 20 }}>
                        <div style={{ fontWeight: 600 }}>{i.nombre}</div>
                        <div className="nota" style={{ fontWeight: 400 }}>
                          {NIVEL_NOMBRE[i.nivel]}
                          {i.nivel === 'COORDINADOR_SECCION' && i.secciones.length > 0 && (
                            <>
                              {' · '}
                              {i.secciones.length === 1 ? 'Sección ' : 'Secciones '}
                              <span className="num">{i.secciones.map(numSeccion).join(', ')}</span>
                            </>
                          )}
                        </div>
                      </td>
                      <td data-label="Teléfono" className="ancho num">{i.telefono}</td>
                      <td data-label="Promovidos" className="r num" title={i.hijos.length ? `Propios: ${n(i.capturados)}. Con su rama: ${n(i.rama)}` : undefined}>
                        {n(i.rama)}
                        {i.hijos.length > 0 && i.capturados > 0 && <span className="muted"> ({n(i.capturados)} propios)</span>}
                      </td>
                      <td data-label="App">{estadoApp(i)}</td>
                      <td data-label="" style={{ whiteSpace: 'nowrap' }}>
                        {SUPERIORES.PROMOTOR.some((s) => s === i.nivel) && (
                          <button
                            type="button"
                            className="link-btn"
                            onClick={() => setFormulario({ modo: 'nuevo', nivel: i.nivel === 'COORDINADOR_SECCION' ? 'LIDER_TERRITORIAL' : 'PROMOTOR', superior: i.id })}
                            aria-label={`Agregar debajo de ${i.nombre}`}
                          >
                            Agregar debajo
                          </button>
                        )}
                        <Accion onClick={() => setFormulario({ modo: 'editar', integrante: i })} etiqueta={`Editar ${i.nombre}`}>
                          Editar
                        </Accion>
                        {i.usuario_id ? (
                          <Accion onClick={() => setTelefonos({ id: i.usuario_id!, nombre: i.nombre })} etiqueta={`Teléfonos de ${i.nombre}`}>
                            Teléfonos
                          </Accion>
                        ) : (
                          <Accion onClick={() => darAcceso(i)} etiqueta={`Dar acceso a la app a ${i.nombre}`}>
                            Dar acceso
                          </Accion>
                        )}
                        <Accion onClick={() => baja(i)} etiqueta={`Dar de baja a ${i.nombre}`}>
                          Baja
                        </Accion>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      </main>

      {formulario && municipioId && (
        <IntegranteForm
          municipioId={municipioId}
          formulario={formulario}
          equipo={datos ?? []}
          onCerrar={() => setFormulario(null)}
          onGuardado={recargar}
        />
      )}
      {telefonos && <DispositivosHoja usuario={telefonos} onCerrar={() => { setTelefonos(null); recargar() }} />}
    </Shell>
  )
}

function Accion({ onClick, etiqueta, children }: { onClick: () => void; etiqueta: string; children: ReactNode }) {
  return (
    <button type="button" className="link-btn" style={{ marginLeft: 12 }} onClick={onClick} aria-label={etiqueta}>
      {children}
    </button>
  )
}

function estadoApp(i: Integrante) {
  if (!i.usuario_id) return <span className="tag gray">Sin acceso</span>
  if (i.telefonos > 0) return <span className="tag">Teléfono activo</span>
  if (i.codigos > 0) return <span className="tag warn">Código sin usar</span>
  return <span className="tag gray">Sin teléfono</span>
}

/** Alta o edición. Al dar acceso a la app en un alta, muestra el código de invitación al terminar. */
function IntegranteForm({
  municipioId,
  formulario,
  equipo,
  onCerrar,
  onGuardado,
}: {
  municipioId: number
  formulario: Formulario
  equipo: Integrante[]
  onCerrar: () => void
  onGuardado: () => void
}) {
  const edicion = formulario.modo === 'editar' ? formulario.integrante : null
  const [nivel, setNivel] = useState<NivelIntegrante>(edicion?.nivel ?? (formulario.modo === 'nuevo' ? formulario.nivel : 'COORDINADOR_SECCION'))
  const [nombre, setNombre] = useState(edicion?.nombre ?? '')
  const [telefono, setTelefono] = useState(edicion?.telefono ?? '')
  const [superior, setSuperior] = useState<number | ''>(edicion?.superior_id ?? (formulario.modo === 'nuevo' ? formulario.superior : null) ?? '')
  const [acceso, setAcceso] = useState(true)
  const [secciones, setSecciones] = useState<number[]>(edicion?.secciones ?? [])
  const [codigo, setCodigo] = useState<{ codigo: string; expira_at: string; nombre: string } | null>(null)

  const posibles = equipo.filter((i) => (SUPERIORES[nivel] as readonly string[]).includes(i.nivel) && i.id !== edicion?.id)
  const cambiarNivel = (v: NivelIntegrante) => {
    setNivel(v)
    setSuperior('')
  }

  const { guardando, error, enviar } = useEnvio(async () => {
    if (!/^\d{10}$/.test(telefono.replace(/[\s()-]/g, ''))) throw new Error('El teléfono debe tener 10 dígitos')
    if (nivel !== 'COORDINADOR_SECCION' && superior === '') throw new Error('Elige de quién depende')
    if (nivel === 'COORDINADOR_SECCION' && secciones.length === 0) throw new Error('Elige al menos una sección')
    const datos: Record<string, unknown> = { nombre, telefono }
    if (nivel !== 'COORDINADOR_SECCION') datos.superior_id = superior
    else datos.secciones = secciones
    if (edicion) {
      await api(`/integrantes/${edicion.id}`, { metodo: 'PATCH', datos })
      onGuardado()
      onCerrar()
      return
    }
    const r = await api<Integrante>(`/municipios/${municipioId}/integrantes`, { metodo: 'POST', datos: { ...datos, nivel, acceso } })
    onGuardado()
    if (r.usuario_id) {
      const c = await api<{ codigo: string; expira_at: string }>(`/usuarios/${r.usuario_id}/dispositivos`, { metodo: 'POST' })
      setCodigo({ ...c, nombre })
    } else {
      onCerrar()
    }
  })

  if (codigo) {
    return (
      <Hoja titulo="Código de invitación" onCerrar={onCerrar}>
        <p className="nota">
          {codigo.nombre} ya está en el equipo. Dale este código: lo escribe una vez en la app. Sirve una sola vez y vence {cuando(codigo.expira_at)}.
        </p>
        <div className="card" style={{ padding: 16, margin: '12px 0', textAlign: 'center' }} role="status">
          <div style={{ fontSize: 28, fontWeight: 700, letterSpacing: 4 }}>{codigo.codigo}</div>
          <div className="nota">No se vuelve a mostrar; si se pierde, genera otro en Teléfonos.</div>
        </div>
        <button className="btn pri" type="button" onClick={onCerrar}>
          Listo
        </button>
      </Hoja>
    )
  }

  return (
    <Hoja titulo={edicion ? 'Editar persona' : 'Agregar persona'} onCerrar={onCerrar}>
      <Formulario onSubmit={enviar} error={error} guardando={guardando} boton={edicion ? 'Guardar' : 'Agregar'}>
        <fieldset className="opciones">
          <legend>Nivel</legend>
          {edicion ? (
            <p className="nota">{NIVEL_NOMBRE[edicion.nivel]}. El nivel no se cambia; da de baja y agrega de nuevo.</p>
          ) : (
            (Object.keys(NIVEL_NOMBRE) as NivelIntegrante[]).map((v) => (
              <label key={v} className="opcion">
                <input type="radio" name="nivel" checked={nivel === v} onChange={() => cambiarNivel(v)} />
                <span className="opcion-nombre">{NIVEL_NOMBRE[v]}</span>
              </label>
            ))
          )}
        </fieldset>
        <label className="campo">
          Nombre completo
          <input required autoFocus value={nombre} onChange={(e) => setNombre(e.target.value)} />
        </label>
        <label className="campo">
          Teléfono (10 dígitos)
          <input required type="tel" inputMode="numeric" autoComplete="off" value={telefono} onChange={(e) => setTelefono(e.target.value)} />
        </label>
        {nivel === 'COORDINADOR_SECCION' ? (
          <>
            <p className="nota">Depende directo del coordinador general.</p>
            <SeccionesCampo municipioId={municipioId} elegidas={secciones} onCambio={setSecciones} />
          </>
        ) : (
          <label className="campo">
            Depende de
            <select required value={superior} onChange={(e) => setSuperior(e.target.value ? Number(e.target.value) : '')}>
              <option value="">Elige…</option>
              {posibles.map((i) => (
                <option key={i.id} value={i.id}>
                  {i.nombre} · {NIVEL_NOMBRE[i.nivel]}
                </option>
              ))}
            </select>
            {posibles.length === 0 && (
              <span className="nota" style={{ fontWeight: 400 }}>
                Primero agrega a {nivel === 'LIDER_TERRITORIAL' ? 'un coordinador de sección' : 'un líder territorial o un coordinador de sección'}.
              </span>
            )}
          </label>
        )}
        {!edicion && (
          <fieldset className="opciones">
            <legend>App móvil</legend>
            <label className="opcion">
              <input type="checkbox" checked={acceso} onChange={(e) => setAcceso(e.target.checked)} />
              <span>
                <span className="opcion-nombre">Dar acceso a la app</span>
                <span className="nota">Al guardar se genera su código de invitación para capturar promovidos.</span>
              </span>
            </label>
          </fieldset>
        )}
      </Formulario>
    </Hoja>
  )
}

/**
 * Secciones del coordinador: una o varias. Se elige entre las que aún no tienen coordinador (más las que ya son
 * suyas) o se escribe el número. Una sección tiene un solo coordinador; la API lo vuelve a validar.
 */
function SeccionesCampo({ municipioId, elegidas, onCambio }: { municipioId: number; elegidas: number[]; onCambio: (v: number[]) => void }) {
  const [texto, setTexto] = useState('')
  const [aviso, setAviso] = useState('')
  const libres = useApi<Pagina<SeccionFila>>(`/municipios/${municipioId}/secciones?filtro=sin-coordinador&limite=100`)
  const alternar = (num: number) => onCambio(elegidas.includes(num) ? elegidas.filter((x) => x !== num) : [...elegidas, num].sort((a, b) => a - b))

  function agregarEscritas() {
    const nums = [...texto.matchAll(/\d{1,4}/g)].map((m) => Number(m[0])).filter((x) => x > 0)
    if (nums.length === 0) return setAviso('Escribe el número de la sección')
    setAviso('')
    onCambio([...new Set([...elegidas, ...nums])].sort((a, b) => a - b))
    setTexto('')
  }

  const disponibles = (libres.datos?.filas ?? []).filter((f) => !elegidas.includes(f.numero))
  return (
    <fieldset className="opciones">
      <legend>Secciones</legend>
      <p className="nota">Puede tener una o varias. Una sección tiene un solo coordinador.</p>
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, margin: '6px 0' }}>
        {elegidas.length === 0 && <span className="muted">Ninguna todavía</span>}
        {elegidas.map((num) => (
          <button key={num} type="button" className="btn sm" aria-pressed="true" onClick={() => alternar(num)} aria-label={`Quitar sección ${numSeccion(num)}`}>
            <span className="num">{numSeccion(num)}</span> ✕
          </button>
        ))}
      </div>
      <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
        <input
          inputMode="numeric"
          aria-label="Agregar sección por número"
          placeholder="Número de sección (o varios: 163, 164)"
          value={texto}
          onChange={(e) => setTexto(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault()
              agregarEscritas()
            }
          }}
          style={{ flex: 1 }}
        />
        <button type="button" className="btn sm" onClick={agregarEscritas}>
          Agregar
        </button>
      </div>
      {aviso && (
        <p role="alert" className="tag warn" style={{ whiteSpace: 'normal', marginTop: 6 }}>
          {aviso}
        </p>
      )}
      {disponibles.length > 0 && (
        <>
          <p className="nota" style={{ marginTop: 10 }}>
            Sin coordinador{libres.datos && libres.datos.total > disponibles.length + elegidas.length ? ` (primeras ${n(disponibles.length)} de ${n(libres.datos.total)})` : ''}:
          </p>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, marginTop: 4 }}>
            {disponibles.map((f) => (
              <button key={f.id} type="button" className="btn sm" aria-pressed="false" onClick={() => alternar(f.numero)}>
                <span className="num">{numSeccion(f.numero)}</span>
              </button>
            ))}
          </div>
        </>
      )}
    </fieldset>
  )
}
