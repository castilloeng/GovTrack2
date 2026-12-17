import { useState } from 'react'
import Hoja from './Hoja'
import { api, useApi } from '../api'
import { cuando } from '../formato'

type Dispositivo = {
  id: number
  nombre: string | null
  estado: 'pendiente' | 'activo' | 'revocado' | 'vencido'
  creado_at: string
  expira_at: string | null
  activado_at: string | null
  ultimo_uso_at: string | null
  revocado_at: string | null
}

const ESTADO_DISPOSITIVO: Record<Dispositivo['estado'], { texto: string; clase: string }> = {
  activo: { texto: 'Activo', clase: 'tag' },
  pendiente: { texto: 'Código sin usar', clase: 'tag warn' },
  vencido: { texto: 'Código vencido', clase: 'tag gray' },
  revocado: { texto: 'Revocado', clase: 'tag gray' },
}

/** Teléfonos de un líder: genera el código de invitación (se muestra una sola vez) y revoca teléfonos. */
export default function DispositivosHoja({ usuario, onCerrar }: { usuario: { id: number; nombre: string }; onCerrar: () => void }) {
  const { datos, error, recargar } = useApi<Dispositivo[]>(`/usuarios/${usuario.id}/dispositivos`)
  const [nuevo, setNuevo] = useState<{ codigo: string; expira_at: string } | null>(null)
  const [fallo, setFallo] = useState<string | null>(null)
  const [trabajando, setTrabajando] = useState(false)

  async function accion(f: () => Promise<void>) {
    setTrabajando(true)
    setFallo(null)
    try {
      await f()
      recargar()
    } catch (e) {
      setFallo(e instanceof Error ? e.message : 'No se pudo completar')
    } finally {
      setTrabajando(false)
    }
  }

  const generar = () =>
    accion(async () => setNuevo(await api<{ codigo: string; expira_at: string }>(`/usuarios/${usuario.id}/dispositivos`, { metodo: 'POST' })))
  const revocar = (d: Dispositivo) => {
    const que = d.estado === 'activo' ? `El teléfono ${d.nombre ?? ''} dejará de funcionar.` : 'El código dejará de servir.'
    if (!confirm(`${que} ¿Continuar?`)) return
    return accion(async () => {
      await api(`/dispositivos/${d.id}`, { metodo: 'DELETE' })
    })
  }

  return (
    <Hoja titulo={`Teléfonos de ${usuario.nombre}`} onCerrar={onCerrar}>
      <p className="nota">
        Para autorizar un teléfono, genera un código y dáselo al líder: lo escribe una vez en la app (sirve 3 días y una sola vez). Después la app pide huella o
        PIN del teléfono al abrirse.
      </p>
      <div style={{ margin: '12px 0' }}>
        <button className="btn pri" type="button" disabled={trabajando} onClick={generar}>
          Generar código
        </button>
      </div>
      {nuevo && (
        <div className="card" style={{ padding: 16, marginBottom: 12, textAlign: 'center' }} role="status">
          <div className="nota">Código de invitación (no se vuelve a mostrar)</div>
          <div style={{ fontSize: 28, fontWeight: 700, letterSpacing: 4, margin: '8px 0' }}>{nuevo.codigo}</div>
          <div className="nota">Vence {cuando(nuevo.expira_at)}</div>
        </div>
      )}
      {(fallo || error) && (
        <p className="nota" role="alert">
          {fallo ?? error?.message}
        </p>
      )}
      {!datos ? (
        <p className="nota">Cargando…</p>
      ) : datos.length === 0 ? (
        <p className="nota">Todavía no hay teléfonos ni códigos para este líder.</p>
      ) : (
        <ul style={{ listStyle: 'none', padding: 0, margin: 0, display: 'grid', gap: 8 }}>
          {datos.map((d) => (
            <li key={d.id} className="card" style={{ padding: 12, display: 'flex', justifyContent: 'space-between', gap: 12, alignItems: 'center' }}>
              <div>
                <div style={{ fontWeight: 600 }}>
                  {d.nombre ?? 'Sin usar'} <span className={ESTADO_DISPOSITIVO[d.estado].clase}>{ESTADO_DISPOSITIVO[d.estado].texto}</span>
                </div>
                <div className="nota">
                  {d.estado === 'activo' && `Último uso ${d.ultimo_uso_at ? cuando(d.ultimo_uso_at) : '—'}`}
                  {d.estado === 'pendiente' && d.expira_at && `Vence ${cuando(d.expira_at)}`}
                  {d.estado === 'revocado' && d.revocado_at && `Revocado ${cuando(d.revocado_at)}`}
                  {d.estado === 'vencido' && 'Genera uno nuevo'}
                </div>
              </div>
              {(d.estado === 'activo' || d.estado === 'pendiente') && (
                <button type="button" className="link-btn" disabled={trabajando} onClick={() => revocar(d)}>
                  {d.estado === 'activo' ? 'Revocar' : 'Anular'}
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
    </Hoja>
  )
}
