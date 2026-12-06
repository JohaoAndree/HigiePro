import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { api } from '../../api';
import { tiene, usuario } from '../../auth';
import { Cargando, ErrorApi, Etiqueta, Exito, Seccion, Tabla, fecha, moneda, useCarga } from '../../ui';

export default function DetalleCaso() {
  const { id } = useParams();
  const [sp] = useSearchParams();
  const d = useCarga(() => api(`/api/atencion/casos/${id}`), [id]);
  const [error, setError] = useState<any>(null);
  const [ok, setOk] = useState<string | null>(sp.get('nuevo') ? 'Caso registrado. El cliente recibirá el acuse con su código.' : null);
  const [responsable, setResponsable] = useState(usuario().usuario);
  const [respuesta, setRespuesta] = useState('');
  const [resultado, setResultado] = useState('Resuelto');
  const c = d.datos;
  const gestiona = tiene('ATENCION', 'SUPERVISOR_POSTVENTA');

  const accion = async (f: () => Promise<any>, msj: string) => {
    setError(null);
    try { await f(); setOk(msj); d.recargar(); } catch (e) { setError(e); d.recargar(); }
  };
  if (d.cargando && !c) return <Cargando />;
  if (d.error) return <ErrorApi error={d.error} />;
  if (!c) return null;
  return (
    <>
      <div className="ficha-cab">
        <div>
          <div className="tenue"><Link to="/atencion">Atención</Link> › Detalle del caso (RF3.5)</div>
          <h1 data-testid="caso-codigo">{c.codigoCaso}</h1>
          <div className="acciones" style={{ marginTop: 6 }}>
            <Etiqueta valor={c.estado} /> <Etiqueta valor={c.prioridad} /> <span className="chip chip-gris">{c.tipoCaso}</span>
            {c.libro && <span className="chip chip-violeta" data-testid="codigo-libro">Libro de Reclamaciones {c.libro.codigo}</span>}
            <span className="tenue">Cliente {c.clienteId > 0 ? <Link to={`/clientes/${c.clienteId}`}>{c.clienteNombre}</Link> : <>{c.clienteNombre} (visitante)</>}{c.pedidoId && <> · Pedido <Link to={`/pedidos/${c.pedidoId}`}>{c.pedidoCodigo}</Link></>} · canal {c.canalOrigen} · versión {c.version}</span>
          </div>
        </div>
        <button className="btn btn-sec" onClick={() => d.recargar()}>↻ Recargar</button>
      </div>
      {ok && <Exito>{ok}</Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      <div className="cuadricula-2">
        <Seccion titulo="Información del caso">
          <div className="ficha-datos">
            <div><span>Motivo</span>{c.motivoDescripcion}</div><div><span>Responsable</span><b data-testid="caso-responsable">{c.responsable ?? 'sin asignar'}</b></div>
            <div><span>Registrado</span>{fecha(c.fechaRegistro, true)} por {c.registradoPor}</div><div><span>Actualizado</span>{fecha(c.actualizadoEn, true)}</div>
            {c.cerradoEn && <div><span>Cerrado</span>{fecha(c.cerradoEn, true)} por {c.cerradoPor}: {c.resultadoCierre}</div>}
            {c.libro && <div><span>Libro</span>{c.libro.tipo_registro} · {c.libro.pedido_consumidor ?? '—'} · {moneda(c.libro.monto_reclamado)}</div>}
          </div>
          <p style={{ marginTop: 10 }}>{c.descripcion}</p>
          {c.items?.length > 0 && <Tabla filas={c.items} columnas={[['SKU', (i) => i.sku], ['Cantidad', (i) => i.cantidad_solicitada], ['Motivo', (i) => i.motivo ?? '—']]} />}
        </Seccion>
        <Seccion titulo="Acciones (RF3.6, RF3.7, RF3.10)">
          {!gestiona && <p className="tenue">Su rol solo permite consultar el caso.</p>}
          {gestiona && c.estado !== 'CERRADO' && (
            <div className="filtros" style={{ marginBottom: 10 }}>
              <input value={responsable} onChange={(e) => setResponsable(e.target.value)} placeholder="usuario responsable" data-testid="caso-input-responsable" />
              <button className="btn btn-sec" onClick={() => accion(() => api(`/api/atencion/casos/${id}/asignar`, { metodo: 'POST', cuerpo: { responsable, version: c.version } }), `Caso asignado a ${responsable}.`)} data-testid="asignar-caso">
                {c.estado === 'REGISTRADO' ? 'Asignar y evaluar' : 'Reasignar'}</button>
            </div>
          )}
          {gestiona && ['EN_EVALUACION', 'CON_RESPUESTA'].includes(c.estado) && (
            <div className="campo" style={{ marginBottom: 10 }}>
              <label>Respuesta o solución</label>
              <textarea rows={3} value={respuesta} onChange={(e) => setRespuesta(e.target.value)} data-testid="caso-respuesta" />
              <div><button className="btn" disabled={!respuesta.trim()} onClick={() => accion(() => api(`/api/atencion/casos/${id}/respuestas`, { metodo: 'POST', cuerpo: { descripcion: respuesta, version: c.version } }), 'Respuesta registrada; se notificará al cliente.').then(() => setRespuesta(''))} data-testid="registrar-respuesta">Registrar respuesta</button></div>
            </div>
          )}
          {gestiona && c.estado === 'CON_RESPUESTA' && (
            <button className="btn btn-sec" onClick={() => accion(() => api(`/api/atencion/casos/${id}/estado`, { metodo: 'POST', cuerpo: { estado: 'EN_EVALUACION', observacion: 'Requiere aclaración adicional', version: c.version } }), 'Caso reabierto para evaluación.')}>Reabrir evaluación</button>
          )}
          {c.estado !== 'CERRADO' && (
            <div className="filtros" style={{ marginTop: 10 }}>
              <input value={resultado} onChange={(e) => setResultado(e.target.value)} placeholder="Resultado final" />
              <button className="btn btn-ambar" onClick={() => accion(() => api(`/api/atencion/casos/${id}/cerrar`, { metodo: 'POST', cuerpo: { resultado, version: c.version } }), 'Caso cerrado formalmente.')} data-testid="cerrar-caso">
                Cerrar caso {tiene('SUPERVISOR_POSTVENTA') ? '' : '(requiere supervisor)'}</button>
            </div>
          )}
        </Seccion>
      </div>
      <div className="cuadricula-2">
        <Seccion titulo="Historial del caso (ESC-ATC-08)">
          <ul className="linea-tiempo" data-testid="historial-caso">
            {c.historial.map((h: any) => (
              <li key={h.id}><b>{h.estado_anterior ? `${h.estado_anterior} → ` : ''}{h.estado_nuevo}</b> · {fecha(h.fecha_hora, true)}<div className="tenue">{h.usuario} · {h.canal}{h.responsable ? ` · responsable ${h.responsable}` : ''}</div>{h.observacion && <div>{h.observacion}</div>}</li>
            ))}
          </ul>
        </Seccion>
        <Seccion titulo="Respuestas registradas (solo adición)">
          <ul className="linea-tiempo">{c.respuestas.map((r: any) => <li key={r.id}>{fecha(r.fecha_hora, true)} · <span className="tenue">{r.usuario}</span><div>{r.descripcion_solucion}</div></li>)}
            {c.respuestas.length === 0 && <li className="tenue">Aún no hay respuestas: el caso no puede cerrarse (ESC-ATC-06).</li>}</ul>
          <h3 style={{ marginTop: 10 }}>Eventos publicados</h3>
          <Tabla filas={c.eventos} columnas={[['Evento', (e) => e.tipo_evento], ['Estado', (e) => e.estado], ['Creado', (e) => fecha(e.creado_en, true)]]} />
        </Seccion>
      </div>
    </>
  );
}
