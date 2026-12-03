import { useState } from 'react';
import { api, qs } from '../../api';
import { ErrorApi, Exito, Seccion, Tabla, fecha, useCarga } from '../../ui';

/** ESC-ATC-10: motivos configurables sin desplegar. */
export default function ConfigAtencion() {
  const motivos = useCarga(() => api<any[]>(`/api/atencion/catalogos/motivos${qs({ inactivos: true })}`), []);
  const [n, setN] = useState({ tipoCaso: 'RECLAMO', codigo: '', descripcion: '' });
  const [error, setError] = useState<any>(null);
  const [ok, setOk] = useState<string | null>(null);
  const t0 = useState(() => Date.now())[0];
  const guardar = async (e: any) => {
    e.preventDefault();
    setError(null);
    try {
      const r = await api('/api/atencion/catalogos/motivos', { metodo: 'POST', cuerpo: n });
      setOk(`Motivo ${r.codigo} disponible de inmediato en el registro de casos y en el Libro de Reclamaciones de la tienda (sin despliegue). ${Math.round((Date.now() - t0) / 1000)} s desde que abrió esta pantalla.`);
      setN({ ...n, codigo: '', descripcion: '' });
      motivos.recargar();
    } catch (ex) { setError(ex); }
  };
  const alternar = async (m: any) => {
    try { await api(`/api/atencion/catalogos/motivos/${m.id}`, { metodo: 'PATCH', cuerpo: { activo: !m.activo } }); motivos.recargar(); } catch (ex) { setError(ex); }
  };
  return (
    <>
      <h1>Configuración de motivos de atención</h1>
      {ok && <Exito>{ok}</Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      <Seccion titulo="Nuevo motivo">
        <form className="filtros" onSubmit={guardar}>
          <select value={n.tipoCaso} onChange={(e) => setN({ ...n, tipoCaso: e.target.value })}>{['CONSULTA', 'RECLAMO', 'INCIDENCIA', 'DEVOLUCION'].map((t) => <option key={t}>{t}</option>)}</select>
          <input placeholder="CODIGO_MOTIVO" value={n.codigo} onChange={(e) => setN({ ...n, codigo: e.target.value.toUpperCase() })} required data-testid="motivo-codigo" />
          <input placeholder="Descripción visible" value={n.descripcion} onChange={(e) => setN({ ...n, descripcion: e.target.value })} required style={{ minWidth: 280 }} data-testid="motivo-descripcion" />
          <button className="btn" type="submit" data-testid="guardar-motivo">Agregar</button>
        </form>
      </Seccion>
      <Seccion titulo="Motivos configurados">
        <Tabla filas={motivos.datos ?? []} clave={(m) => m.id} columnas={[['Tipo', (m) => m.tipo_caso], ['Código', (m) => <span className="mono">{m.codigo}</span>], ['Descripción', (m) => m.descripcion],
          ['Creado', (m) => <span className="tenue">{fecha(m.creado_en)} · {m.creado_por}</span>], ['Activo', (m) => <button className="btn btn-sec btn-mini" onClick={() => alternar(m)}>{m.activo ? 'Sí — desactivar' : 'No — activar'}</button>]]} />
      </Seccion>
    </>
  );
}
