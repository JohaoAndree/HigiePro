import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, qs } from '../../api';
import { tiene } from '../../auth';
import { Cargando, ErrorApi, Etiqueta, Paginador, Seccion, Tabla, fecha, useCarga } from '../../ui';

export default function Bandeja() {
  const [f, setF] = useState({ q: '', tipo: '', estado: '', prioridad: '' });
  const [aplicados, setAplicados] = useState(f);
  const [pagina, setPagina] = useState(0);
  const { datos, error, cargando, recargar } = useCarga(() => api(`/api/atencion/casos${qs({ ...aplicados, pagina, tamano: 15 })}`), [aplicados, pagina]);
  const puedeRegistrar = tiene('ATENCION', 'SUPERVISOR_POSTVENTA', 'COMERCIAL');
  const esAtencion = tiene('ATENCION', 'SUPERVISOR_POSTVENTA');
  return (
    <>
      <h1>Atención al cliente (P-04)</h1>
      <Seccion titulo="Bandeja de casos (RF3.9)" acciones={<>
        {puedeRegistrar && <Link className="btn btn-sec" to="/atencion/nuevo?tipo=CONSULTA">+ Consulta</Link>}
        {esAtencion && <Link className="btn" to="/atencion/nuevo?tipo=RECLAMO" data-testid="nuevo-reclamo">📖 Reclamo</Link>}
        {puedeRegistrar && <Link className="btn btn-sec" to="/atencion/nuevo?tipo=INCIDENCIA">⚠️ Incidencia</Link>}
        {esAtencion && <Link className="btn btn-sec" to="/atencion/nuevo?tipo=DEVOLUCION">↩ Devolución</Link>}
        {tiene('SUPERVISOR_POSTVENTA', 'GERENCIA_COMERCIAL') && <Link className="btn btn-sec" to="/atencion/configuracion">⚙ Motivos</Link>}
        <button className="btn btn-sec" onClick={recargar}>↻</button></>}>
        <form className="filtros" onSubmit={(e) => { e.preventDefault(); setPagina(0); setAplicados(f); }}>
          <input placeholder="Código, LR, cliente o pedido" value={f.q} onChange={(e) => setF({ ...f, q: e.target.value })} data-testid="buscar-caso" />
          <select value={f.tipo} onChange={(e) => setF({ ...f, tipo: e.target.value })}><option value="">Tipo: todos</option>{['CONSULTA', 'RECLAMO', 'INCIDENCIA', 'DEVOLUCION'].map((t) => <option key={t}>{t}</option>)}</select>
          <select value={f.estado} onChange={(e) => setF({ ...f, estado: e.target.value })}><option value="">Estado: todos</option>{['REGISTRADO', 'EN_EVALUACION', 'CON_RESPUESTA', 'CERRADO'].map((t) => <option key={t}>{t}</option>)}</select>
          <select value={f.prioridad} onChange={(e) => setF({ ...f, prioridad: e.target.value })}><option value="">Prioridad: todas</option>{['ALTA', 'MEDIA', 'BAJA'].map((t) => <option key={t}>{t}</option>)}</select>
          <button className="btn" type="submit">Filtrar</button>
        </form>
      </Seccion>
      <Seccion titulo="Casos">
        <ErrorApi error={error} />
        {cargando && !datos ? <Cargando /> : datos && (
          <>
            <Tabla filas={datos.items} clave={(c) => c.id} columnas={[
              ['Caso', (c) => <><Link to={`/atencion/${c.id}`} data-testid={`caso-${c.codigo_caso}`}>{c.codigo_caso}</Link>{c.codigo_libro && <div className="chip chip-violeta">{c.codigo_libro}</div>}</>],
              ['Tipo', (c) => c.tipo_caso], ['Cliente', (c) => <Link to={`/clientes/${c.cliente_id}`}>{c.cliente_nombre}</Link>], ['Pedido', (c) => (c.pedido_id ? <Link to={`/pedidos/${c.pedido_id}`}>{c.pedido_codigo}</Link> : '—')],
              ['Motivo', (c) => c.motivo_descripcion], ['Canal', (c) => c.canal_origen], ['Prioridad', (c) => <Etiqueta valor={c.prioridad} />], ['Responsable', (c) => c.responsable ?? <span className="tenue">sin asignar</span>],
              ['Estado', (c) => <Etiqueta valor={c.estado} />], ['Registrado', (c) => fecha(c.fecha_registro)]]} />
            <Paginador pagina={datos.pagina} tamano={datos.tamano} total={datos.total} cambiar={setPagina} />
          </>
        )}
      </Seccion>
    </>
  );
}
