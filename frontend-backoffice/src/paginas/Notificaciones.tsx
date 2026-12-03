import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, qs } from '../api';
import { ErrorApi, Etiqueta, Kpi, Paginador, Seccion, Tabla, fecha, useCarga } from '../ui';

export default function Notificaciones() {
  const [f, setF] = useState({ estado: '', tipo: '', clienteId: '' });
  const [pagina, setPagina] = useState(0);
  const [auto, setAuto] = useState(true);
  const lista = useCarga(() => api(`/api/notificaciones${qs({ ...f, pagina, tamano: 20 })}`), [f, pagina]);
  const resumen = useCarga(() => api('/api/notificaciones/resumen'), []);
  const [sel, setSel] = useState<any>(null);
  useEffect(() => {
    if (!auto) return;
    const t = setInterval(() => { lista.recargar(); resumen.recargar(); }, 4000);
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [auto]);
  const ver = async (id: number) => setSel(await api(`/api/notificaciones/${id}`));
  const porEstado = Object.fromEntries((resumen.datos?.porEstado ?? []).map((x: any) => [x.estado, x.cantidad]));
  const lat = resumen.datos?.latenciaEventoACola;
  return (
    <>
      <h1>Centro de notificaciones (P-07)</h1>
      <div className="kpis">
        {['ENCOLADA', 'PENDIENTE_REINTENTO', 'ENTREGADA', 'FALLIDA'].map((e) => <Kpi key={e} titulo={e.replace('_', ' ')} valor={porEstado[e] ?? 0} testid={`kpi-${e}`} />)}
        <Kpi titulo="Evento → cola (p95, 7 días)" valor={lat?.p95_ms != null ? `${lat.p95_ms} ms` : '—'} nota={`p50 ${lat?.p50_ms ?? '—'} ms · n=${lat?.muestras ?? 0} · meta ≤ 5 000 ms`} />
      </div>
      <ErrorApi error={lista.error} />
      <Seccion titulo="Historial de notificaciones (RF5.5, ESC-ND-08)" acciones={
        <form className="filtros" onSubmit={(e) => e.preventDefault()}>
          <select value={f.estado} onChange={(e) => { setPagina(0); setF({ ...f, estado: e.target.value }); }} data-testid="filtro-estado-notif"><option value="">Estado: todos</option>
            {['ENCOLADA', 'ENVIANDO', 'PENDIENTE_REINTENTO', 'ENTREGADA', 'FALLIDA'].map((s) => <option key={s}>{s}</option>)}</select>
          <select value={f.tipo} onChange={(e) => { setPagina(0); setF({ ...f, tipo: e.target.value }); }}><option value="">Tipo: todos</option>
            {['PedidoConfirmado', 'PedidoEstadoCambiado', 'CasoRegistrado', 'CasoEstadoCambiado', 'RespuestaRegistrada', 'ClienteRegistrado', 'PROMOCION'].map((s) => <option key={s}>{s}</option>)}</select>
          <input placeholder="Id cliente" value={f.clienteId} onChange={(e) => setF({ ...f, clienteId: e.target.value })} style={{ width: 90 }} />
          <label className="tenue"><input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} /> actualizar cada 4 s</label>
        </form>}>
        <Tabla filas={lista.datos?.items ?? []} clave={(n) => n.id} columnas={[
          ['Encolada', (n) => fecha(n.encolada_en, true)], ['Tipo', (n) => n.tipo], ['Referencia', (n) => n.referencia ?? '—'],
          ['Cliente', (n) => <Link to={`/clientes/${n.cliente_id}`}>{n.cliente_id}</Link>], ['Destinatario', (n) => n.destinatario],
          ['Estado', (n) => <Etiqueta valor={n.estado} />], ['Intentos', (n) => n.intentos], ['Proveedor', (n) => n.proveedor ?? '—'],
          ['Próximo intento', (n) => (n.estado === 'PENDIENTE_REINTENTO' ? fecha(n.proximo_intento_en, true) : '—')],
          ['Evento → cola', (n) => (n.ms_evento_a_cola != null ? `${n.ms_evento_a_cola} ms` : '—')],
          ['', (n) => <button className="btn btn-sec btn-mini" onClick={() => ver(n.id)} data-testid={`ver-notif-${n.id}`}>Bitácora</button>]]} />
        {lista.datos && <Paginador pagina={lista.datos.pagina} tamano={lista.datos.tamano} total={lista.datos.total} cambiar={setPagina} />}
      </Seccion>
      {sel && (
        <Seccion titulo={`Notificación #${sel.id} · ${sel.asunto}`} acciones={<button className="btn btn-sec btn-mini" onClick={() => setSel(null)}>Cerrar</button>}>
          <p>{sel.cuerpo}</p>
          <p className="tenue">Evento origen <span className="mono">{sel.evento_id}</span> · creado {fecha(sel.evento_creado_en, true)} · reloj ×{Number(sel.reloj_factor)}</p>
          <Tabla filas={sel.bitacora} columnas={[['Intento', (b) => b.intento], ['Fecha y hora', (b) => fecha(b.fecha_hora, true)], ['Proveedor', (b) => b.proveedor],
            ['Resultado', (b) => <Etiqueta valor={b.resultado === 'ENTREGADA' ? 'ENTREGADA' : b.resultado === 'FALLIDA' ? 'FALLIDA' : 'PENDIENTE_REINTENTO'} titulo={b.resultado} />],
            ['Detalle', (b) => b.detalle], ['Duración', (b) => `${b.duracion_ms} ms`]]} />
        </Seccion>
      )}
    </>
  );
}
