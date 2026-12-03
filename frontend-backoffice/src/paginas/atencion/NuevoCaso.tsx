import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { api, qs } from '../../api';
import { ErrorApi, Seccion } from '../../ui';

/** Registro guiado de casos (RF3.1–RF3.4) en ≤ 5 pasos: tipo → cliente → pedido → motivo/detalle → registrar. */
export default function NuevoCaso() {
  const navegar = useNavigate();
  const [sp] = useSearchParams();
  const [tipo, setTipo] = useState(sp.get('tipo') ?? 'CONSULTA');
  const [cliente, setCliente] = useState<any>(null);
  const [busqueda, setBusqueda] = useState('');
  const [clientes, setClientes] = useState<any[]>([]);
  const [pedidos, setPedidos] = useState<any[]>([]);
  const [pedidoId, setPedidoId] = useState('');
  const [pedidoDetalle, setPedidoDetalle] = useState<any>(null);
  const [motivos, setMotivos] = useState<any[]>([]);
  const [v, setV] = useState({ motivoCodigo: '', descripcion: '', prioridad: 'MEDIA', canal: 'TELEFONO', tipoRegistro: 'RECLAMO', pedidoConsumidor: '', montoReclamado: '' });
  const [items, setItems] = useState<Record<string, number>>({});
  const [error, setError] = useState<any>(null);
  const [enviando, setEnviando] = useState(false);

  useEffect(() => { const id = sp.get('clienteId'); if (id) api(`/api/crm/clientes/${id}`).then((c) => setCliente({ id: c.id, nombre: c.razonSocial, codigo: c.codigo })).catch(setError); }, [sp]);
  useEffect(() => { api<any[]>(`/api/atencion/catalogos/motivos${qs({ tipo })}`).then((m) => { setMotivos(m); setV((x) => ({ ...x, motivoCodigo: m[0]?.codigo ?? '' })); }).catch(setError); }, [tipo]);
  useEffect(() => {
    if (!busqueda || cliente) return;
    const t = setTimeout(() => api(`/api/crm/clientes${qs({ q: busqueda, tamano: 8 })}`).then((r) => setClientes(r.items)).catch(setError), 250);
    return () => clearTimeout(t);
  }, [busqueda, cliente]);
  useEffect(() => { if (cliente) api(`/api/pedidos${qs({ clienteId: cliente.id, tamano: 30 })}`).then((r) => setPedidos(r.items)).catch(() => setPedidos([])); }, [cliente]);
  useEffect(() => { if (pedidoId && tipo === 'DEVOLUCION') api(`/api/pedidos/${pedidoId}`).then(setPedidoDetalle).catch(setError); else setPedidoDetalle(null); }, [pedidoId, tipo]);

  const registrar = async (e: any) => {
    e.preventDefault();
    setEnviando(true);
    setError(null);
    try {
      const r = await api('/api/atencion/casos', { metodo: 'POST', cuerpo: {
        tipoCaso: tipo, clienteId: cliente?.id, pedidoId: pedidoId ? Number(pedidoId) : undefined, motivoCodigo: v.motivoCodigo, descripcion: v.descripcion, prioridad: v.prioridad, canal: v.canal,
        items: tipo === 'DEVOLUCION' ? Object.entries(items).filter(([, q]) => q > 0).map(([sku, cantidad]) => ({ sku, cantidad })) : undefined,
        tipoRegistro: tipo === 'RECLAMO' ? v.tipoRegistro : undefined, pedidoConsumidor: tipo === 'RECLAMO' ? v.pedidoConsumidor : undefined,
        montoReclamado: tipo === 'RECLAMO' && v.montoReclamado ? Number(v.montoReclamado) : undefined } });
      navegar(`/atencion/${r.id}?nuevo=1`);
    } catch (ex) { setError(ex); } finally { setEnviando(false); }
  };
  const requierePedido = tipo === 'INCIDENCIA' || tipo === 'DEVOLUCION';
  return (
    <>
      <h1>Registrar caso de atención</h1>
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      <Seccion titulo="Datos del caso">
        <form onSubmit={registrar} data-testid="form-caso">
          <div className="formulario">
            <div className="campo"><label className="requerido">1 · Tipo de caso</label>
              <select value={tipo} onChange={(e) => { setTipo(e.target.value); setPedidoId(''); }} data-testid="caso-tipo">
                <option value="CONSULTA">Consulta (RF3.1)</option><option value="RECLAMO">Reclamo · Libro de Reclamaciones (RF3.2)</option>
                <option value="INCIDENCIA">Incidencia de pedido (RF3.3)</option><option value="DEVOLUCION">Solicitud de devolución (RF3.4)</option>
              </select></div>
            <div className="campo"><label className="requerido">2 · Cliente</label>
              {cliente ? <div className="acciones" data-testid="caso-cliente"><b>{cliente.nombre}</b> <span className="tenue">{cliente.codigo}</span> <button type="button" className="btn btn-sec btn-mini" onClick={() => { setCliente(null); setPedidoId(''); }}>Cambiar</button></div> : (
                <>
                  <input placeholder="Buscar por nombre, RUC o DNI" value={busqueda} onChange={(e) => setBusqueda(e.target.value)} data-testid="caso-buscar-cliente" />
                  {clientes.map((c) => <button type="button" key={c.id} className="btn btn-sec btn-mini" style={{ marginTop: 4 }} onClick={() => setCliente({ id: c.id, nombre: c.razon_social, codigo: c.codigo })} data-testid={`caso-elegir-${c.id}`}>{c.razon_social}</button>)}
                </>
              )}</div>
            <div className="campo"><label className={requierePedido ? 'requerido' : ''}>3 · Pedido relacionado {requierePedido ? '' : '(opcional)'}</label>
              <select value={pedidoId} onChange={(e) => setPedidoId(e.target.value)} disabled={!cliente} data-testid="caso-pedido">
                <option value="">{cliente ? 'Sin pedido' : 'Seleccione primero el cliente'}</option>
                {pedidos.map((p) => <option key={p.id} value={p.id}>{p.codigo} · {p.estado} · S/ {p.total}</option>)}
              </select></div>
            <div className="campo"><label className="requerido">4 · Motivo</label>
              <select value={v.motivoCodigo} onChange={(e) => setV({ ...v, motivoCodigo: e.target.value })} data-testid="caso-motivo">{motivos.map((m) => <option key={m.codigo} value={m.codigo}>{m.descripcion}</option>)}</select></div>
            <div className="campo"><label>Prioridad</label><select value={v.prioridad} onChange={(e) => setV({ ...v, prioridad: e.target.value })}><option>ALTA</option><option>MEDIA</option><option>BAJA</option></select></div>
            <div className="campo"><label>Canal de origen</label><select value={v.canal} onChange={(e) => setV({ ...v, canal: e.target.value })}><option>TELEFONO</option><option>BACKOFFICE</option><option>WEB</option></select></div>
            {tipo === 'RECLAMO' && (<>
              <div className="campo"><label>Tipo de registro</label><select value={v.tipoRegistro} onChange={(e) => setV({ ...v, tipoRegistro: e.target.value })}><option>RECLAMO</option><option>QUEJA</option></select></div>
              <div className="campo"><label>Pedido del consumidor</label><input value={v.pedidoConsumidor} onChange={(e) => setV({ ...v, pedidoConsumidor: e.target.value })} /></div>
              <div className="campo"><label>Monto reclamado (S/)</label><input type="number" min={0} value={v.montoReclamado} onChange={(e) => setV({ ...v, montoReclamado: e.target.value })} /></div>
            </>)}
            <div className="campo campo-ancho"><label className="requerido">Descripción</label><textarea rows={3} value={v.descripcion} onChange={(e) => setV({ ...v, descripcion: e.target.value })} required data-testid="caso-descripcion" /></div>
          </div>
          {tipo === 'DEVOLUCION' && pedidoDetalle && (
            <div style={{ marginTop: 10 }}><b>Productos a devolver</b> <span className="tenue">(no puede superar lo comprado)</span>
              {pedidoDetalle.lineas.map((l: any) => (
                <div key={l.sku} className="filtros" style={{ marginTop: 4 }}>{l.descripcion} (comprado {l.cantidad})
                  <input type="number" min={0} style={{ width: 80 }} value={items[l.sku] ?? 0} onChange={(e) => setItems({ ...items, [l.sku]: Number(e.target.value) })} data-testid={`devolver-${l.sku}`} /></div>
              ))}
            </div>
          )}
          <div className="acciones" style={{ marginTop: 14 }}>
            <button className="btn" type="submit" disabled={!cliente || enviando || (requierePedido && !pedidoId)} data-testid="registrar-caso">5 · Registrar caso</button>
            <Link className="btn btn-sec" to="/atencion">Cancelar</Link>
          </div>
        </form>
      </Seccion>
    </>
  );
}
