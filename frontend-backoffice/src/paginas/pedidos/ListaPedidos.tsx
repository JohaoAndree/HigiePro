import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, qs } from '../../api';
import { tiene } from '../../auth';
import { Cargando, ErrorApi, Etiqueta, Paginador, Seccion, Tabla, fecha, moneda, useCarga } from '../../ui';

const ESTADOS = ['PENDIENTE', 'PENDIENTE_PAGO', 'PENDIENTE_VERIFICACION', 'CONFIRMADO', 'EN_PREPARACION', 'DESPACHADO', 'ENTREGADO', 'CANCELADO'];

export default function ListaPedidos() {
  const [f, setF] = useState({ q: '', estado: '', canal: '', sede: '' });
  const [aplicados, setAplicados] = useState(f);
  const [pagina, setPagina] = useState(0);
  const { datos, error, cargando, recargar } = useCarga(() => api(`/api/pedidos${qs({ ...aplicados, pagina, tamano: 20 })}`), [aplicados, pagina]);
  return (
    <>
      <h1>Pedidos</h1>
      <Seccion titulo="Buscar pedidos (RF2.8)" acciones={<>{tiene('COMERCIAL', 'SUPERVISOR_VENTAS') && <Link className="btn" to="/pedidos/nuevo" data-testid="nuevo-pedido">+ Nuevo pedido</Link>}
        <button className="btn btn-sec" onClick={recargar}>↻</button></>}>
        <form className="filtros" onSubmit={(e) => { e.preventDefault(); setPagina(0); setAplicados(f); }}>
          <input placeholder="Código o cliente" value={f.q} onChange={(e) => setF({ ...f, q: e.target.value })} data-testid="buscar-pedido" />
          <select value={f.estado} onChange={(e) => setF({ ...f, estado: e.target.value })}><option value="">Estado: todos</option>{ESTADOS.map((s) => <option key={s}>{s}</option>)}</select>
          <select value={f.canal} onChange={(e) => setF({ ...f, canal: e.target.value })}><option value="">Canal: todos</option><option>B2B</option><option>ECOMMERCE</option><option>TIENDA</option></select>
          <select value={f.sede} onChange={(e) => setF({ ...f, sede: e.target.value })}><option value="">Sede: todas</option><option>LIMA</option><option>AREQUIPA</option></select>
          <button className="btn" type="submit">Buscar</button>
        </form>
      </Seccion>
      <Seccion titulo="Pedidos registrados">
        <ErrorApi error={error} />
        {cargando && !datos ? <Cargando /> : datos && (
          <>
            <Tabla filas={datos.items} clave={(p) => p.id} columnas={[
              ['Pedido', (p) => <Link to={`/pedidos/${p.id}`} data-testid={`pedido-${p.codigo}`}>{p.codigo}</Link>], ['Cliente', (p) => p.cliente_nombre],
              ['Canal', (p) => <Etiqueta valor={p.canal} />], ['Sede', (p) => p.sede], ['Líneas', (p) => p.lineas], ['Total', (p) => moneda(p.total)],
              ['Estado', (p) => <Etiqueta valor={p.estado} />], ['Creado', (p) => <>{fecha(p.creado_en)}<div className="tenue">{p.creado_por}</div></>]]} />
            <Paginador pagina={datos.pagina} tamano={datos.tamano} total={datos.total} cambiar={setPagina} />
          </>
        )}
      </Seccion>
    </>
  );
}
