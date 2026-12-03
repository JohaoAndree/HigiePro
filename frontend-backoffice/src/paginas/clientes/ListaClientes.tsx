import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, qs } from '../../api';
import { tiene } from '../../auth';
import { Cargando, ErrorApi, Etiqueta, Paginador, Seccion, Tabla, useCarga } from '../../ui';

export default function ListaClientes() {
  const navegar = useNavigate();
  const [f, setF] = useState({ q: '', tipo: '', estado: '', ciudad: '', segmentoId: '' });
  const [aplicados, setAplicados] = useState(f);
  const [pagina, setPagina] = useState(0);
  const segmentos = useCarga(() => (tiene('COMERCIAL', 'SUPERVISOR_VENTAS', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL') ? api<any[]>('/api/crm/segmentos') : Promise.resolve([])), []);
  const { datos, error, cargando } = useCarga(() => api(`/api/crm/clientes${qs({ ...aplicados, pagina, tamano: 15 })}`), [aplicados, pagina]);
  const buscar = (e: any) => { e.preventDefault(); setPagina(0); setAplicados(f); };
  return (
    <>
      <h1>Clientes (CRM)</h1>
      <Seccion titulo="Buscar y filtrar clientes (RF1.7)" acciones={tiene('COMERCIAL', 'SUPERVISOR_VENTAS') && <Link className="btn" to="/clientes/nuevo" data-testid="nuevo-cliente">+ Nuevo cliente</Link>}>
        <form className="filtros" onSubmit={buscar}>
          <input placeholder="RUC, DNI, razón social, nombre o correo" value={f.q} onChange={(e) => setF({ ...f, q: e.target.value })} style={{ minWidth: 300 }} data-testid="buscar-cliente" aria-label="Buscar cliente" />
          <select value={f.tipo} onChange={(e) => setF({ ...f, tipo: e.target.value })} aria-label="Tipo"><option value="">Tipo: todos</option><option>B2B</option><option>B2C</option></select>
          <select value={f.estado} onChange={(e) => setF({ ...f, estado: e.target.value })} aria-label="Estado"><option value="">Estado: todos</option><option>ACTIVO</option><option>INACTIVO</option></select>
          <select value={f.ciudad} onChange={(e) => setF({ ...f, ciudad: e.target.value })} aria-label="Sede"><option value="">Sede: todas</option><option>LIMA</option><option>AREQUIPA</option></select>
          {(segmentos.datos?.length ?? 0) > 0 && (
            <select value={f.segmentoId} onChange={(e) => setF({ ...f, segmentoId: e.target.value })} aria-label="Segmento">
              <option value="">Segmento: todos</option>{segmentos.datos!.map((s) => <option key={s.id} value={s.id}>{s.nombre}</option>)}
            </select>
          )}
          <button className="btn" type="submit" data-testid="btn-buscar">Buscar</button>
        </form>
      </Seccion>
      <Seccion titulo="Resultados">
        <ErrorApi error={error} />
        {cargando && !datos ? <Cargando /> : datos && (
          <>
            <Tabla filas={datos.items} clave={(c) => c.id} columnas={[
              ['Código', (c) => <Link to={`/clientes/${c.id}`} data-testid={`cliente-${c.id}`}>{c.codigo}</Link>],
              ['Cliente', (c) => <><b>{c.razon_social}</b>{c.nombre_comercial && <div className="tenue">{c.nombre_comercial}</div>}</>],
              ['Documento', (c) => `${c.tipo_documento} ${c.numero_documento}`],
              ['Tipo', (c) => <Etiqueta valor={c.tipo_cliente} />],
              ['Sede', (c) => c.ciudad],
              ['Contacto', (c) => <><div>{c.telefono}</div><div className="tenue">{c.correo}</div></>],
              ['Segmentos', (c) => <span className="tenue">{c.segmentos ?? '—'}</span>],
              ['Estado', (c) => <Etiqueta valor={c.estado} />],
              ['', (c) => <button className="btn btn-sec btn-mini" onClick={() => navegar(`/clientes/${c.id}`)}>Ver ficha</button>],
            ]} />
            <Paginador pagina={datos.pagina} tamano={datos.tamano} total={datos.total} cambiar={setPagina} />
          </>
        )}
      </Seccion>
    </>
  );
}
