import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { api, qs } from '../../api';
import { tiene } from '../../auth';
import { Cargando, ErrorApi, Etiqueta, Exito, Pestanas, Seccion, Tabla, fecha, moneda, useCarga } from '../../ui';

export default function FichaCliente() {
  const { id } = useParams();
  const [sp] = useSearchParams();
  // ?pestana=pedidos (o casos, interacciones…) abre la ficha directamente en esa pestaña (enlaces del laboratorio y del video).
  const [pestana, setPestana] = useState(sp.get('pestana') ?? 'resumen');
  const ficha = useCarga(() => api(`/api/crm/clientes/${id}`), [id]);
  const [editando, setEditando] = useState<any>(null);
  const [error, setError] = useState<any>(null);
  const [mensaje, setMensaje] = useState<string | null>(sp.get('nuevo') ? 'Cliente registrado correctamente.' : null);
  const [interaccion, setInteraccion] = useState({ tipo: 'LLAMADA', descripcion: '' });
  const f = ficha.datos;
  const puedeEditar = tiene('COMERCIAL', 'SUPERVISOR_VENTAS');

  const guardar = async () => {
    setError(null);
    try {
      const r = await api(`/api/crm/clientes/${id}`, { metodo: 'PUT', cuerpo: editando });
      setMensaje(r.resultado === 'SIN_CAMBIOS' ? 'No había cambios que guardar.' : `Cambios guardados (versión ${r.version}).`);
      setEditando(null);
      ficha.recargar();
    } catch (e) {
      setError(e);
    }
  };
  const cambiarEstado = async () => {
    setError(null);
    try {
      const nuevo = f.estado === 'ACTIVO' ? 'INACTIVO' : 'ACTIVO';
      await api(`/api/crm/clientes/${id}/estado`, { metodo: 'PATCH', cuerpo: { version: f.version, estado: nuevo, motivo: 'Cambio desde la ficha' } });
      setMensaje(`Estado cambiado a ${nuevo}; el historial se conserva (RF1.10).`);
      ficha.recargar();
    } catch (e) { setError(e); }
  };
  const registrarInteraccion = async (e: any) => {
    e.preventDefault();
    setError(null);
    try {
      await api(`/api/crm/clientes/${id}/interacciones`, { metodo: 'POST', cuerpo: interaccion });
      setInteraccion({ tipo: 'LLAMADA', descripcion: '' });
      setMensaje('Interacción registrada con su usuario y fecha (RF1.5).');
      ficha.recargar();
    } catch (ex) { setError(ex); }
  };

  if (ficha.cargando && !f) return <Cargando />;
  if (ficha.error) return <ErrorApi error={ficha.error} />;
  if (!f) return null;
  return (
    <>
      <div className="ficha-cab">
        <div>
          <div className="tenue"><Link to="/clientes">Clientes</Link> › Ficha 360°</div>
          <h1 data-testid="ficha-nombre">{f.razonSocial}</h1>
          <div className="acciones" style={{ marginTop: 6 }}>
            <Etiqueta valor={f.tipoCliente} /> <Etiqueta valor={f.estado} />
            <span className="tenue">{f.codigo} · {f.tipoDocumento} {f.numeroDocumento} · Sede {f.ciudad} · versión {f.version}</span>
          </div>
        </div>
        <div className="acciones">
          {puedeEditar && !editando && <button className="btn btn-sec" onClick={() => setEditando({ version: f.version, razonSocial: f.razonSocial, nombreComercial: f.nombreComercial ?? '',
            telefono: f.telefono, correo: f.correo, direccion: f.direccion, ciudad: f.ciudad })} data-testid="editar-cliente">Editar datos (RF1.2)</button>}
          {tiene('COMERCIAL', 'SUPERVISOR_VENTAS') && <Link className="btn" to={`/pedidos/nuevo?clienteId=${f.id}`} data-testid="nuevo-pedido-cliente">+ Nuevo pedido</Link>}
          {tiene('ATENCION', 'SUPERVISOR_POSTVENTA', 'COMERCIAL') && <Link className="btn btn-sec" to={`/atencion/nuevo?clienteId=${f.id}`}>+ Registrar caso</Link>}
          {tiene('COMERCIAL', 'SUPERVISOR_VENTAS', 'GERENCIA_COMERCIAL') && <button className="btn btn-sec" onClick={cambiarEstado} data-testid="cambiar-estado">{f.estado === 'ACTIVO' ? 'Inactivar' : 'Reactivar'} (RF1.10)</button>}
          <button className="btn btn-sec" onClick={() => ficha.recargar()} data-testid="recargar-ficha">↻ Recargar</button>
        </div>
      </div>
      {mensaje && <Exito>{mensaje}</Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      {error?.codigo === 'CONFLICTO_VERSION' && (
        <div className="acciones"><button className="btn btn-ambar" onClick={() => { setEditando(null); setError(null); ficha.recargar(); }} data-testid="cargar-vigente">Descartar mis cambios y cargar la versión vigente</button></div>
      )}

      {editando && (
        <Seccion titulo={`Editar cliente (versión leída ${editando.version})`}>
          <div className="formulario">
            {[['razonSocial', 'Razón social / nombre'], ['nombreComercial', 'Nombre comercial'], ['telefono', 'Teléfono'], ['correo', 'Correo'], ['direccion', 'Dirección']].map(([k, t]) => (
              <div className="campo" key={k}><label>{t}</label><input value={editando[k]} onChange={(e) => setEditando({ ...editando, [k]: e.target.value })} data-testid={`editar-${k}`} /></div>
            ))}
            <div className="campo"><label>Sede</label><select value={editando.ciudad} onChange={(e) => setEditando({ ...editando, ciudad: e.target.value })}><option>LIMA</option><option>AREQUIPA</option></select></div>
          </div>
          <div className="acciones" style={{ marginTop: 12 }}>
            <button className="btn" onClick={guardar} data-testid="guardar-edicion">Guardar cambios</button>
            <button className="btn btn-sec" onClick={() => setEditando(null)}>Cancelar</button>
            <span className="tenue">El documento de identidad no se puede modificar.</span>
          </div>
        </Seccion>
      )}

      <Pestanas activa={pestana} cambiar={setPestana} opciones={[['resumen', 'Resumen'], ['pedidos', `Pedidos (${f.pedidos.length})`], ['casos', `Atención (${f.casos.length})`],
        ['interacciones', `Interacciones (${f.interacciones.length})`], ['notificaciones', 'Notificaciones'], ...(tiene('COMERCIAL', 'SUPERVISOR_VENTAS', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL') ? [['auditoria', 'Auditoría']] as [string, string][] : [])]} />

      {pestana === 'resumen' && (
        <div className="cuadricula">
          <Seccion titulo="Datos de contacto (RF1.3)">
            <div className="ficha-datos">
              <div><span>Teléfono</span>{f.telefono}</div><div><span>Correo</span>{f.correo}</div>
              <div><span>Dirección</span>{f.direccion}</div><div><span>Nombre comercial</span>{f.nombreComercial ?? '—'}</div>
              <div><span>Registrado</span>{fecha(f.creadoEn)} por {f.creadoPor}</div><div><span>Última modificación</span>{fecha(f.actualizadoEn, true)} por {f.actualizadoPor}</div>
            </div>
            <h3 style={{ marginTop: 14 }}>Contactos</h3>
            <Tabla filas={f.contactos} columnas={[['Nombre', (c) => <>{c.nombre}{c.es_principal && <> <span className="chip chip-verde">principal</span></>}</>], ['Cargo', (c) => c.cargo ?? '—'], ['Teléfono', (c) => c.telefono ?? '—'], ['Correo', (c) => c.correo ?? '—']]} />
          </Seccion>
          <Seccion titulo="Condiciones comerciales (RF1.9)">
            {f.condicionesRestringidas ? <div className="alerta alerta-azul">Su perfil no permite ver las condiciones comerciales de este cliente (RF1.3).</div> : (
              <Tabla filas={f.condiciones ?? []} columnas={[['Lista de precios', (c) => c.lista_precio], ['Descuento', (c) => `${Number(c.descuento_pct)} %`], ['Línea de crédito', (c) => moneda(c.linea_credito)], ['Días', (c) => c.dias_credito], ['Vigente desde', (c) => c.vigente_desde]]} />
            )}
            <h3 style={{ marginTop: 14 }}>Segmentos (RF1.8)</h3>
            <div className="acciones">{f.segmentos.length ? f.segmentos.map((s: any) => <span key={s.id} className="chip chip-violeta">{s.nombre}</span>) : <span className="tenue">Sin segmentos asignados</span>}</div>
            <h3 style={{ marginTop: 14 }}>Comportamiento de compra</h3>
            <div className="ficha-datos">
              <div><span>Pedidos válidos</span>{f.resumenCompras.pedidos_validos}</div>
              <div><span>Compras últimos 90 días</span>{moneda(f.resumenCompras.monto_90d)}</div>
              <div><span>Última compra</span>{fecha(f.resumenCompras.ultima_compra)}</div>
            </div>
          </Seccion>
        </div>
      )}

      {pestana === 'pedidos' && (
        <Seccion titulo="Historial de compras y pedidos (RF1.4)" acciones={<span className="tenue">Proyección del CRM alimentada por eventos de Pedidos (ESC-CRM-07)</span>}>
          <Tabla filas={f.pedidos} columnas={[
            ['Pedido', (p) => <Link to={`/pedidos/${p.pedido_id}`} data-testid={`ficha-pedido-${p.codigo_pedido}`}>{p.codigo_pedido}</Link>], ['Fecha', (p) => fecha(p.fecha_pedido)],
            ['Canal', (p) => <Etiqueta valor={p.canal} />], ['Sede', (p) => p.sede], ['Total', (p) => moneda(p.total)], ['Estado', (p) => <Etiqueta valor={p.estado} />],
            ['Asociado al CRM', (p) => <span className="tenue">{fecha(p.asociado_en, true)}</span>]]} vacio="El cliente aún no tiene pedidos" />
        </Seccion>
      )}

      {pestana === 'casos' && (
        <Seccion titulo="Historial de atención (RF3.8)">
          <Tabla filas={f.casos} columnas={[
            ['Caso', (c) => <Link to={`/atencion/${c.caso_id}`} data-testid={`ficha-caso-${c.codigo_caso}`}>{c.codigo_caso}</Link>], ['Libro', (c) => c.codigo_libro ?? '—'],
            ['Tipo', (c) => c.tipo_caso], ['Motivo', (c) => c.motivo], ['Pedido', (c) => c.pedido_codigo ?? '—'], ['Registrado', (c) => fecha(c.fecha_registro)], ['Estado', (c) => <Etiqueta valor={c.estado} />]]}
            vacio="Sin casos de atención" />
        </Seccion>
      )}

      {pestana === 'interacciones' && (
        <div className="cuadricula-2">
          <Seccion titulo="Historial de interacciones (RF1.6)">
            <ul className="linea-tiempo">
              {f.interacciones.map((i: any) => (
                <li key={i.id}><b>{i.tipo}</b> · {fecha(i.fecha_hora, true)} · <span className="tenue">{i.usuario}</span><div>{i.descripcion}</div></li>
              ))}
              {f.interacciones.length === 0 && <li className="tenue">Sin interacciones registradas</li>}
            </ul>
          </Seccion>
          {puedeEditar && (
            <Seccion titulo="Registrar interacción (RF1.5)">
              <form onSubmit={registrarInteraccion} className="formulario">
                <div className="campo"><label>Tipo</label><select value={interaccion.tipo} onChange={(e) => setInteraccion({ ...interaccion, tipo: e.target.value })}>
                  {['LLAMADA', 'CORREO', 'REUNION', 'VISITA', 'WHATSAPP'].map((t) => <option key={t}>{t}</option>)}</select></div>
                <div className="campo campo-ancho"><label className="requerido">Descripción</label><textarea rows={3} value={interaccion.descripcion} required
                  onChange={(e) => setInteraccion({ ...interaccion, descripcion: e.target.value })} data-testid="interaccion-descripcion" /></div>
                <div><button className="btn" type="submit" data-testid="registrar-interaccion">Registrar</button></div>
              </form>
              <p className="tenue">Las interacciones son de solo adición: no se pueden editar ni borrar.</p>
            </Seccion>
          )}
        </div>
      )}

      {pestana === 'notificaciones' && <NotificacionesCliente clienteId={f.id} />}
      {pestana === 'auditoria' && <AuditoriaCliente clienteId={f.id} />}
    </>
  );
}

function NotificacionesCliente({ clienteId }: { clienteId: number }) {
  const r = useCarga(() => (tiene('COMERCIAL', 'SUPERVISOR_VENTAS', 'ATENCION', 'SUPERVISOR_POSTVENTA', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL')
    ? api(`/api/notificaciones${qs({ clienteId, tamano: 30 })}`) : Promise.resolve({ items: [] })), [clienteId]);
  return (
    <Seccion titulo="Notificaciones del cliente (RF5.5)">
      <ErrorApi error={r.error} />
      <Tabla filas={r.datos?.items ?? []} columnas={[['Encolada', (n) => fecha(n.encolada_en, true)], ['Tipo', (n) => n.tipo], ['Asunto', (n) => n.asunto], ['Destinatario', (n) => n.destinatario],
        ['Estado', (n) => <Etiqueta valor={n.estado} />], ['Intentos', (n) => n.intentos], ['Proveedor', (n) => n.proveedor ?? '—'], ['Entregada', (n) => fecha(n.entregada_en, true)]]} vacio="Sin notificaciones" />
    </Seccion>
  );
}

function AuditoriaCliente({ clienteId }: { clienteId: number }) {
  const r = useCarga(() => api<any[]>(`/api/crm/clientes/${clienteId}/historial`), [clienteId]);
  return (
    <Seccion titulo="Auditoría de cambios (ESC-CRM-08, solo adición)">
      <ErrorApi error={r.error} />
      <Tabla filas={r.datos ?? []} columnas={[['Fecha y hora', (h) => fecha(h.fecha_hora, true)], ['Acción', (h) => h.accion], ['Usuario', (h) => h.usuario], ['Versión', (h) => h.version_resultante],
        ['Detalle', (h) => <span className="mono">{h.detalle}</span>], ['Instancia', (h) => h.instancia]]} />
    </Seccion>
  );
}
