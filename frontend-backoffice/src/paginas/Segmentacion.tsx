import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { tiene } from '../auth';
import { ErrorApi, Exito, Seccion, Tabla, fecha, useCarga } from '../ui';

const CAMPOS: [string, string, boolean][] = [['tipo_cliente', 'Tipo de cliente (B2B/B2C)', false], ['ciudad', 'Sede (LIMA/AREQUIPA)', false], ['estado', 'Estado (ACTIVO/INACTIVO)', false],
  ['monto_90d', 'Compras en 90 días (S/)', true], ['pedidos_90d', 'N.º de pedidos en 90 días', true], ['pedidos_web_90d', 'N.º de pedidos web en 90 días', true], ['dias_sin_compra', 'Días sin comprar', true]];

export default function Segmentacion() {
  const segs = useCarga(() => api<any[]>('/api/crm/segmentos'), []);
  const [sel, setSel] = useState<any>(null);
  const miembros = useCarga(() => (sel ? api<any[]>(`/api/crm/segmentos/${sel.id}/clientes`) : Promise.resolve([])), [sel?.id]);
  const [nuevo, setNuevo] = useState({ codigo: '', nombre: '', descripcion: '', condiciones: [{ campo: 'tipo_cliente', op: '=', valor: 'B2B' }] as any[] });
  const [campana, setCampana] = useState({ nombre: '', segmentoId: '', asunto: '', mensaje: '', vigenteHasta: new Date(Date.now() + 15 * 864e5).toISOString().slice(0, 10) });
  const [error, setError] = useState<any>(null);
  const [ok, setOk] = useState<string | null>(null);
  const puedeConfigurar = tiene('GERENCIA_COMERCIAL', 'SUPERVISOR_VENTAS');
  const puedeCampana = tiene('GERENCIA_COMERCIAL', 'COMERCIAL', 'SUPERVISOR_VENTAS');
  const t0 = useState(() => Date.now())[0];

  const guardarCriterio = async (e: any) => {
    e.preventDefault();
    setError(null);
    try {
      const r = await api('/api/crm/segmentos', { metodo: 'POST', cuerpo: nuevo });
      setOk(`Criterio ${r.codigo} aplicado sin redesplegar: ${r.clientesAsignados} cliente(s) asignado(s). Tiempo desde que abrió esta pantalla: ${Math.round((Date.now() - t0) / 1000)} s.`);
      segs.recargar();
    } catch (ex) { setError(ex); }
  };
  const enviarCampana = async (e: any) => {
    e.preventDefault();
    setError(null);
    try {
      const r = await api('/api/notificaciones/campanas', { metodo: 'POST', cuerpo: { ...campana, segmentoId: Number(campana.segmentoId) } });
      setOk(`Campaña #${r.campanaId} para "${r.segmento}": ${r.encoladas} notificación(es) encolada(s); ${r.omitidasSinConsentimientoOInactivas} omitida(s) por falta de consentimiento o cliente inactivo (RES-01).`);
    } catch (ex) { setError(ex); }
  };
  const recalcular = async () => {
    setError(null);
    try { await api('/api/crm/segmentos/recalcular', { metodo: 'POST' }); setOk('Segmentos recalculados.'); segs.recargar(); } catch (ex) { setError(ex); }
  };
  const cond = (i: number, k: string, v: any) => setNuevo({ ...nuevo, condiciones: nuevo.condiciones.map((c, j) => (j === i ? { ...c, [k]: v } : c)) });

  return (
    <>
      <h1>Segmentación y gestión comercial (P-02)</h1>
      {ok && <Exito>{ok}</Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      <div className="cuadricula-2">
        <Seccion titulo="Segmentos configurados (RF1.8)" acciones={<button className="btn btn-sec btn-mini" onClick={recalcular}>↻ Recalcular</button>}>
          <Tabla filas={segs.datos ?? []} clave={(s) => s.id} columnas={[
            ['Segmento', (s) => <><b>{s.nombre}</b><div className="tenue">{s.descripcion}</div></>],
            ['Regla', (s) => <span className="mono">{JSON.parse(s.regla).condiciones.map((c: any) => `${c.campo} ${c.op} ${c.valor}`).join(' Y ')}</span>],
            ['Clientes', (s) => <button className="btn btn-sec btn-mini" onClick={() => setSel(s)} data-testid={`ver-segmento-${s.codigo}`}>{s.clientes}</button>],
            ['Actualizado', (s) => <span className="tenue">{fecha(s.ultimo_calculo_en, true)}</span>]]} />
        </Seccion>
        <Seccion titulo={sel ? `Clientes en "${sel.nombre}"` : 'Clientes del segmento'}>
          {!sel ? <p className="tenue">Seleccione un segmento.</p> : (
            <Tabla filas={miembros.datos ?? []} columnas={[['Cliente', (c) => <Link to={`/clientes/${c.id}`}>{c.razon_social}</Link>], ['Tipo', (c) => c.tipo_cliente], ['Sede', (c) => c.ciudad], ['Estado', (c) => c.estado]]} />
          )}
        </Seccion>
      </div>
      <div className="cuadricula-2">
        {puedeConfigurar && (
          <Seccion titulo="Nuevo criterio por configuración (ESC-CRM-09)">
            <form onSubmit={guardarCriterio}>
              <div className="formulario">
                <div className="campo"><label className="requerido">Código</label><input value={nuevo.codigo} onChange={(e) => setNuevo({ ...nuevo, codigo: e.target.value.toUpperCase() })} placeholder="COMPRAS_WEB_LIMA" required data-testid="criterio-codigo" /></div>
                <div className="campo"><label className="requerido">Nombre</label><input value={nuevo.nombre} onChange={(e) => setNuevo({ ...nuevo, nombre: e.target.value })} required data-testid="criterio-nombre" /></div>
                <div className="campo campo-ancho"><label>Descripción</label><input value={nuevo.descripcion} onChange={(e) => setNuevo({ ...nuevo, descripcion: e.target.value })} /></div>
              </div>
              <h3 style={{ margin: '12px 0 6px' }}>Condiciones (todas deben cumplirse)</h3>
              {nuevo.condiciones.map((c, i) => (
                <div className="filtros" key={i} style={{ marginBottom: 6 }}>
                  <select value={c.campo} onChange={(e) => cond(i, 'campo', e.target.value)}>{CAMPOS.map(([k, t]) => <option key={k} value={k}>{t}</option>)}</select>
                  <select value={c.op} onChange={(e) => cond(i, 'op', e.target.value)}>{['=', '<>', '>=', '<=', '>', '<'].map((o) => <option key={o}>{o}</option>)}</select>
                  <input value={c.valor} onChange={(e) => cond(i, 'valor', CAMPOS.find(([k]) => k === c.campo)?.[2] ? Number(e.target.value) : e.target.value.toUpperCase())} style={{ width: 140 }} />
                  <button type="button" className="btn btn-sec btn-mini" onClick={() => setNuevo({ ...nuevo, condiciones: nuevo.condiciones.filter((_, j) => j !== i) })}>Quitar</button>
                </div>
              ))}
              <div className="acciones">
                <button type="button" className="btn btn-sec btn-mini" onClick={() => setNuevo({ ...nuevo, condiciones: [...nuevo.condiciones, { campo: 'monto_90d', op: '>=', valor: 500 }] })}>+ Condición</button>
                <button className="btn" type="submit" data-testid="guardar-criterio">Guardar y aplicar</button>
              </div>
            </form>
          </Seccion>
        )}
        {puedeCampana && (
          <Seccion titulo="Campaña promocional (RF5.4)">
            <form onSubmit={enviarCampana} className="formulario">
              <div className="campo"><label className="requerido">Nombre</label><input value={campana.nombre} onChange={(e) => setCampana({ ...campana, nombre: e.target.value })} required /></div>
              <div className="campo"><label className="requerido">Segmento destinatario</label><select value={campana.segmentoId} required onChange={(e) => setCampana({ ...campana, segmentoId: e.target.value })}>
                <option value="">Seleccione…</option>{(segs.datos ?? []).map((s) => <option key={s.id} value={s.id}>{s.nombre} ({s.clientes})</option>)}</select></div>
              <div className="campo campo-ancho"><label className="requerido">Asunto</label><input value={campana.asunto} onChange={(e) => setCampana({ ...campana, asunto: e.target.value })} required /></div>
              <div className="campo campo-ancho"><label className="requerido">Mensaje</label><textarea rows={3} value={campana.mensaje} onChange={(e) => setCampana({ ...campana, mensaje: e.target.value })} required /></div>
              <div className="campo"><label className="requerido">Vigente hasta</label><input type="date" value={campana.vigenteHasta} onChange={(e) => setCampana({ ...campana, vigenteHasta: e.target.value })} /></div>
              <div className="campo"><label>&nbsp;</label><button className="btn" type="submit">Encolar campaña</button></div>
            </form>
            <p className="tenue">Solo se envía a clientes con consentimiento registrado; los mensajes llegan al receptor local simulado.</p>
          </Seccion>
        )}
      </div>
    </>
  );
}
