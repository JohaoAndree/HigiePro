import { useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { api, fecha, moneda } from '../api';
import { autenticado, ingresar } from '../auth';

function RequiereSesion({ children, texto }: { children: any; texto: string }) {
  if (!autenticado()) return <div className="tarjeta"><p>{texto}</p><button className="btn" onClick={ingresar}>Ingresar</button></div>;
  return children;
}

export function MisPedidos() {
  const [pedidos, setPedidos] = useState<any[] | null>(null);
  useEffect(() => { if (autenticado()) api('/api/tienda/mis-pedidos').then(setPedidos).catch(() => setPedidos([])); }, []);
  return (
    <RequiereSesion texto="Ingresa para ver tus pedidos.">
      <div className="tarjeta">
        <h1>Mis pedidos</h1>
        {!pedidos ? <p className="tenue">Cargando…</p> : pedidos.length === 0 ? <p>Aún no tienes pedidos.</p> : (
          <table className="tabla"><thead><tr><th>Pedido</th><th>Fecha</th><th>Estado</th><th>Total</th></tr></thead>
            <tbody>{pedidos.map((p) => <tr key={p.id}><td><Link to={`/pedidos/${p.id}`} data-testid={`mi-pedido-${p.codigo}`}>{p.codigo}</Link></td><td>{fecha(p.creadoEn)}</td><td>{p.estado.replaceAll('_', ' ')}</td><td>{moneda(p.total)}</td></tr>)}</tbody></table>
        )}
      </div>
    </RequiereSesion>
  );
}

export function DetallePedidoWeb() {
  const { id } = useParams();
  const [sp] = useSearchParams();
  const [d, setD] = useState<any>(null);
  const [error, setError] = useState<string | null>(null);
  const pago = sp.get('pago');
  useEffect(() => {
    if (!autenticado()) return;
    let n = 0;
    const cargar = () => api(`/api/tienda/mis-pedidos/${id}`).then((x) => { setD(x); n++; if (pago === 'APROBADO' && x.pedido.estado === 'PENDIENTE_PAGO' && n < 20) setTimeout(cargar, 1000); }).catch((e) => setError(e.message));
    cargar();
  }, [id, pago]);
  return (
    <RequiereSesion texto="Ingresa para ver el detalle de tu pedido.">
      {pago === 'APROBADO' && <div className="alerta alerta-verde" data-testid="pago-aprobado">Pago ficticio aprobado. Tu pedido se confirma en cuanto la pasarela notifica a HigiePro.</div>}
      {pago === 'RECHAZADO' && <div className="alerta alerta-roja" data-testid="pago-rechazado">Pago rechazado: el pedido se canceló y las unidades se liberaron.</div>}
      {error && <div className="alerta alerta-roja">{error}</div>}
      {d && (
        <div className="tarjeta">
          <h1 data-testid="detalle-pedido-web">{d.pedido.codigo}</h1>
          <p>Estado: <b data-testid="estado-pedido-web">{d.pedido.estado.replaceAll('_', ' ')}</b> · {fecha(d.pedido.creadoEn)} · Sede {d.pedido.sede}</p>
          {d.pedido.estado === 'PENDIENTE_PAGO' && <p className="tenue">Reserva válida hasta {fecha(d.pedido.vencePagoEn)}. {d.pago && <a href={d.pago.url}>Completar pago</a>}</p>}
          <table className="tabla"><tbody>{d.pedido.lineas.map((l: any) => <tr key={l.sku}><td>{l.descripcion}</td><td>{l.cantidad}</td><td>{moneda(l.subtotal)}</td></tr>)}</tbody></table>
          <p style={{ textAlign: 'right' }}><b>Total {moneda(d.pedido.total)}</b></p>
          {d.pago && <p className="tenue">Pago {d.pago.referencia}: {d.pago.estado} (callbacks recibidos: {d.pago.callbacksRecibidos})</p>}
          <p><Link to="/libro-reclamaciones">¿Algún problema? Libro de Reclamaciones</Link></p>
        </div>
      )}
    </RequiereSesion>
  );
}

export function MisNotificaciones() {
  const [n, setN] = useState<any>(null);
  useEffect(() => { if (autenticado()) api('/api/notificaciones').then(setN).catch(() => setN({ items: [] })); }, []);
  return (
    <RequiereSesion texto="Ingresa para ver tus notificaciones.">
      <div className="tarjeta">
        <h1>Mis notificaciones</h1>
        {(n?.items ?? []).map((x: any) => <div key={x.id} style={{ borderBottom: '1px solid #e1e6e3', padding: '8px 0' }}><b>{x.asunto}</b><div>{x.cuerpo}</div><div className="tenue">{fecha(x.encolada_en)} · {x.estado}</div></div>)}
        {n && n.items.length === 0 && <p>Sin notificaciones.</p>}
      </div>
    </RequiereSesion>
  );
}

/** Libro de Reclamaciones virtual (RES-02): llega al registro central de Atención con correlativo LR-AAAA-NNNNNN. */
export function LibroReclamaciones() {
  const [motivos, setMotivos] = useState<any[]>([]);
  const [pedidos, setPedidos] = useState<any[]>([]);
  const [misReclamos, setMisReclamos] = useState<any[] | null>(null);
  const [v, setV] = useState({ tipoRegistro: 'RECLAMO', pedidoId: '', motivoCodigo: '', detalle: '', pedidoConsumidor: '', montoReclamado: '', nombreConsumidor: '', correoConsumidor: '' });
  const [resultado, setResultado] = useState<any>(null);
  const [error, setError] = useState<string | null>(null);
  const haySesion = autenticado();

  const cargarMisReclamos = () =>
    api('/api/tienda/libro-reclamaciones/mis-reclamos')
      .then((r) => setMisReclamos(r.items ?? []))
      .catch(() => setMisReclamos([]));

  useEffect(() => {
    api('/api/tienda/libro-reclamaciones/motivos').then((m) => { setMotivos(m); setV((x) => ({ ...x, motivoCodigo: m[0]?.codigo ?? '' })); }).catch(() => {});
    if (haySesion) {
      api('/api/tienda/mis-pedidos').then(setPedidos).catch(() => {});
      cargarMisReclamos();
    }
  }, [haySesion]);

  const enviar = async (e: any) => {
    e.preventDefault();
    setError(null);
    try {
      const cuerpo: any = {
        tipoRegistro: v.tipoRegistro,
        pedidoId: v.pedidoId ? Number(v.pedidoId) : undefined,
        motivoCodigo: v.motivoCodigo,
        detalle: v.detalle,
        pedidoConsumidor: v.pedidoConsumidor,
        montoReclamado: v.montoReclamado ? Number(v.montoReclamado) : undefined,
      };
      if (!haySesion) {
        cuerpo.nombreConsumidor = v.nombreConsumidor.trim();
        cuerpo.correoConsumidor = v.correoConsumidor.trim();
      }
      const res = await api('/api/tienda/libro-reclamaciones', { metodo: 'POST', cuerpo });
      setResultado(res);
      if (haySesion) cargarMisReclamos();
    } catch (ex: any) { setError(ex.message); }
  };

  return (
    <>
      <div className="tarjeta">
        <h1>📖 Libro de Reclamaciones virtual</h1>
        <p className="tenue">Conforme al Código de Protección y Defensa del Consumidor (Ley N.° 29571). Tu hoja se registra en la Atención al Cliente de HigiePro con un código correlativo.</p>
        {resultado ? (
          <div className="alerta alerta-verde" data-testid="libro-registrado">Registramos tu {v.tipoRegistro.toLowerCase()} con el código <b data-testid="codigo-lr">{resultado.libro?.codigo}</b> (caso {resultado.codigoCaso}). Te notificaremos la respuesta.</div>
        ) : (
          <form onSubmit={enviar}>
            {error && <div className="alerta alerta-roja">{error}</div>}
            {!haySesion && (
              <>
                <div className="campo"><label>Nombre completo</label><input required value={v.nombreConsumidor} onChange={(e) => setV({ ...v, nombreConsumidor: e.target.value })} data-testid="libro-nombre" /></div>
                <div className="campo"><label>Correo electrónico</label><input type="email" required value={v.correoConsumidor} onChange={(e) => setV({ ...v, correoConsumidor: e.target.value })} data-testid="libro-correo" /></div>
              </>
            )}
            <div className="campo"><label>Tipo</label><select value={v.tipoRegistro} onChange={(e) => setV({ ...v, tipoRegistro: e.target.value })}><option value="RECLAMO">Reclamo (disconformidad con el producto o servicio)</option><option value="QUEJA">Queja (malestar con la atención)</option></select></div>
            {haySesion && (
              <div className="campo"><label>Pedido relacionado (opcional)</label><select value={v.pedidoId} onChange={(e) => setV({ ...v, pedidoId: e.target.value })} data-testid="libro-pedido"><option value="">Sin pedido</option>{pedidos.map((p) => <option key={p.id} value={p.id}>{p.codigo} · {moneda(p.total)}</option>)}</select></div>
            )}
            <div className="campo"><label>Motivo</label><select value={v.motivoCodigo} onChange={(e) => setV({ ...v, motivoCodigo: e.target.value })} data-testid="libro-motivo">{motivos.map((m) => <option key={m.codigo} value={m.codigo}>{m.descripcion}</option>)}</select></div>
            <div className="campo"><label>Detalle</label><textarea rows={4} required value={v.detalle} onChange={(e) => setV({ ...v, detalle: e.target.value })} data-testid="libro-detalle" /></div>
            <div className="campo"><label>¿Qué solicitas?</label><input value={v.pedidoConsumidor} onChange={(e) => setV({ ...v, pedidoConsumidor: e.target.value })} /></div>
            <div className="campo"><label>Monto reclamado (S/, opcional)</label><input type="number" min={0} value={v.montoReclamado} onChange={(e) => setV({ ...v, montoReclamado: e.target.value })} /></div>
            <button className="btn btn-ancho" type="submit" data-testid="libro-enviar">Registrar en el Libro de Reclamaciones</button>
          </form>
        )}
      </div>
      <RequiereSesion texto="Ingresa para consultar el historial de tus reclamos registrados.">
        <div className="tarjeta" data-testid="mis-reclamos">
          <h2>Mis reclamos registrados</h2>
          {!misReclamos ? <p className="tenue">Cargando…</p> : misReclamos.length === 0 ? <p>Aún no tienes reclamos registrados.</p> : (
            <table className="tabla">
              <thead><tr><th>Código</th><th>Tipo</th><th>Estado</th><th>Fecha</th></tr></thead>
              <tbody>{misReclamos.map((r) => <tr key={r.id}><td>{r.codigo_libro ?? r.codigo_caso}</td><td>{r.tipo_caso}</td><td>{r.estado.replaceAll('_', ' ')}</td><td>{fecha(r.fecha_registro)}</td></tr>)}</tbody>
            </table>
          )}
        </div>
      </RequiereSesion>
    </>
  );
}
