import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { api } from '../../api';
import { tiene } from '../../auth';
import { Cargando, ErrorApi, Etiqueta, Exito, Seccion, Tabla, fecha, moneda, useCarga } from '../../ui';

const ACCIONES_ALMACEN: Record<string, [string, string]> = { CONFIRMADO: ['EN_PREPARACION', 'Iniciar preparación'], EN_PREPARACION: ['DESPACHADO', 'Registrar despacho'], DESPACHADO: ['ENTREGADO', 'Confirmar entrega'] };

export default function DetallePedido() {
  const { id } = useParams();
  const [sp] = useSearchParams();
  const d = useCarga(() => api(`/api/pedidos/${id}`), [id]);
  const [error, setError] = useState<any>(null);
  const [resultado, setResultado] = useState<any>(sp.get('nuevo') ? { mensaje: 'Pedido registrado en estado PENDIENTE (sin reserva). Revise la disponibilidad y confírmelo.' } : null);
  const [editando, setEditando] = useState<any[] | null>(null);
  const [motivo, setMotivo] = useState('');
  const [ocupado, setOcupado] = useState(false);
  const p = d.datos;

  const ejecutar = async (f: () => Promise<any>, exito: (r: any) => string) => {
    setOcupado(true);
    setError(null);
    try {
      const r = await f();
      setResultado({ mensaje: exito(r), r });
      d.recargar();
    } catch (e) { setError(e); d.recargar(); } finally { setOcupado(false); }
  };
  const confirmar = () => ejecutar(() => api(`/api/pedidos/${id}/confirmar`, { metodo: 'POST', cuerpo: { version: p.version } }), (r) =>
    r.resultado === 'CONFIRMADO' ? `Pedido CONFIRMADO: reserva atómica aplicada (inventario verificado con ${r.verificacionInventario?.adaptador} en ${r.verificacionInventario?.duracionMs} ms; atendido por ${r.instancia}).`
      : r.resultado === 'PENDIENTE_VERIFICACION' ? `Inventario no disponible: se reservó sobre la copia local y el pedido quedó PENDIENTE DE VERIFICACIÓN (${r.verificacionInventario?.motivo}).`
        : r.mensaje);
  const cambiar = (estado: string) => ejecutar(() => api(`/api/pedidos/${id}/estado`, { metodo: 'POST', cuerpo: { estado, motivo: motivo || undefined, version: p.version } }), (r) =>
    r.resultado === 'SIN_CAMBIOS' ? r.mensaje : `Estado actualizado: ${r.estadoAnterior} → ${r.pedido.estado}.`);
  const guardarEdicion = () => ejecutar(() => api(`/api/pedidos/${id}`, { metodo: 'PUT', cuerpo: { version: p.version, observacion: p.observacion, lineas: editando!.map((l) => ({ sku: l.sku, cantidad: Number(l.cantidad) })) } }),
    () => { setEditando(null); return 'Detalle modificado; la disponibilidad se revalidará al confirmar (RF2.6).'; });

  if (d.cargando && !p) return <Cargando />;
  if (d.error) return <ErrorApi error={d.error} />;
  if (!p) return null;
  const esComercial = tiene('COMERCIAL', 'SUPERVISOR_VENTAS');
  return (
    <>
      <div className="ficha-cab">
        <div>
          <div className="tenue"><Link to="/pedidos">Pedidos</Link> › Detalle (P-03)</div>
          <h1 data-testid="pedido-codigo">{p.codigo}</h1>
          <div className="acciones" style={{ marginTop: 6 }}>
            <Etiqueta valor={p.estado} /> <Etiqueta valor={p.canal} />
            <span className="tenue">Cliente <Link to={`/clientes/${p.clienteId}`} data-testid="pedido-cliente">{p.clienteNombre}</Link> · Sede {p.sede} · versión {p.version}
              {p.stockVerificado ? ' · stock verificado con el inventario' : ''}</span>
          </div>
        </div>
        <div className="acciones">
          {esComercial && p.estado === 'PENDIENTE' && <button className="btn" disabled={ocupado} onClick={confirmar} data-testid="confirmar-pedido">Confirmar y reservar (RF2.7)</button>}
          {esComercial && p.estado === 'PENDIENTE' && !editando && <button className="btn btn-sec" onClick={() => setEditando(p.lineas.map((l: any) => ({ sku: l.sku, descripcion: l.descripcion, cantidad: l.cantidad })))} data-testid="editar-pedido">Ajustar cantidades (RF2.6)</button>}
          {tiene('ALMACEN') && ACCIONES_ALMACEN[p.estado] && <button className="btn" disabled={ocupado} onClick={() => cambiar(ACCIONES_ALMACEN[p.estado][0])} data-testid="avanzar-estado">{ACCIONES_ALMACEN[p.estado][1]}</button>}
          {((esComercial && p.estado === 'PENDIENTE') || (tiene('SUPERVISOR_VENTAS') && ['CONFIRMADO', 'PENDIENTE_VERIFICACION', 'PENDIENTE_PAGO'].includes(p.estado))) && (
            <><input placeholder="Motivo de cancelación" value={motivo} onChange={(e) => setMotivo(e.target.value)} style={{ padding: 7, border: '1px solid #cfd8d6', borderRadius: 8 }} />
              <button className="btn btn-peligro" disabled={ocupado} onClick={() => cambiar('CANCELADO')} data-testid="cancelar-pedido">Cancelar pedido</button></>
          )}
          <button className="btn btn-sec" onClick={() => d.recargar()}>↻</button>
        </div>
      </div>
      {resultado && <Exito><span data-testid="resultado-pedido">{resultado.mensaje}</span></Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      {p.alertasDisponibilidad?.length > 0 && (
        <div className="alerta alerta-ambar" data-testid="alerta-disponibilidad"><b>Advertencia de disponibilidad (RF2.5):</b><ul>{p.alertasDisponibilidad.map((a: string) => <li key={a}>{a}</li>)}</ul></div>
      )}
      {editando && (
        <Seccion titulo={`Ajustar cantidades (versión leída ${p.version})`}>
          <Tabla filas={editando} clave={(l) => l.sku} columnas={[['Producto', (l) => l.descripcion], ['Cantidad', (l) => <input type="number" min={1} value={l.cantidad} style={{ width: 90 }}
            onChange={(e) => setEditando(editando.map((x) => (x.sku === l.sku ? { ...x, cantidad: e.target.value } : x)))} data-testid={`editar-cantidad-${l.sku}`} />]]} />
          <div className="acciones" style={{ marginTop: 10 }}><button className="btn" onClick={guardarEdicion} data-testid="guardar-pedido">Guardar</button><button className="btn btn-sec" onClick={() => setEditando(null)}>Cancelar</button></div>
        </Seccion>
      )}
      <Seccion titulo="Detalle de productos (RF2.3, RF2.8)">
        <Tabla filas={p.lineas} clave={(l) => l.sku} columnas={[
          ['Código', (l) => l.sku], ['Producto', (l) => l.descripcion], ['Cantidad', (l) => `${l.cantidad} ${l.unidad}`],
          ['Stock (físico / reservado / disponible)', (l) => <>{l.fisico} / {l.reservado} / <b>{l.disponible}</b> <Etiqueta valor={l.indicador} /></>],
          ['P. lista', (l) => moneda(l.precioLista)], ['P. unitario', (l) => moneda(l.precioUnitario)], ['Subtotal', (l) => moneda(l.subtotal)],
          ['¿Alcanza?', (l) => (p.estado === 'PENDIENTE' ? (l.alcanza ? <span className="chip chip-verde">Sí</span> : <span className="chip chip-rojo">No</span>) : <span className="tenue">reservado</span>)]]} />
        <p style={{ textAlign: 'right', fontSize: '1.1rem' }}>Total (IGV incl.): <b data-testid="pedido-total">{moneda(p.total)}</b> {Number(p.descuentoPct) > 0 && <span className="tenue">(descuento {Number(p.descuentoPct)} %)</span>}</p>
      </Seccion>
      <div className="cuadricula-2">
        <Seccion titulo="Trazabilidad de estados (RF2.9, ESCC-14)">
          <ul className="linea-tiempo" data-testid="historial-pedido">
            {p.historial.map((h: any) => (
              <li key={h.id}><b>{h.estado_anterior ? `${h.estado_anterior} → ` : ''}{h.estado_nuevo}</b> · {fecha(h.fecha_hora, true)}
                <div className="tenue">{h.usuario} · canal {h.canal} · {h.instancia}</div>{h.motivo && <div>{h.motivo}</div>}</li>
            ))}
          </ul>
        </Seccion>
        <Seccion titulo="Reservas, rechazos y eventos">
          <h3>Reservas de stock</h3>
          <Tabla filas={p.reservas} columnas={[['SKU', (r) => r.sku], ['Cant.', (r) => r.cantidad], ['Estado', (r) => <Etiqueta valor={r.estado === 'ACTIVA' ? 'CONFIRMADO' : r.estado === 'LIBERADA' ? 'CANCELADO' : 'ENTREGADO'} titulo={r.estado} />],
            ['Vence', (r) => fecha(r.vence_en, true)], ['Cierre', (r) => r.motivo_cierre ?? '—']]} vacio="Sin reservas (un pedido PENDIENTE no reserva stock)" />
          <h3 style={{ marginTop: 12 }}>Operaciones rechazadas</h3>
          <Tabla filas={p.rechazos} columnas={[['Fecha', (r) => fecha(r.creado_en, true)], ['Operación', (r) => r.operacion], ['Motivo', (r) => <span className="chip chip-rojo">{r.motivo}</span>], ['Usuario', (r) => r.usuario], ['Instancia', (r) => r.instancia]]} vacio="Ninguna" />
          <h3 style={{ marginTop: 12 }}>Eventos publicados (bandeja de salida)</h3>
          <Tabla filas={p.eventos} columnas={[['Evento', (e) => e.tipo_evento], ['Estado', (e) => e.estado], ['Creado', (e) => fecha(e.creado_en, true)], ['Publicado', (e) => fecha(e.publicado_en, true)], ['Id', (e) => <span className="mono">{String(e.id).slice(0, 8)}</span>]]} />
        </Seccion>
      </div>
    </>
  );
}
