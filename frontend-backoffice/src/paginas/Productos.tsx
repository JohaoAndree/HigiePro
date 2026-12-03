import { useState } from 'react';
import { api, qs } from '../api';
import { tiene } from '../auth';
import { ErrorApi, Etiqueta, Exito, Paginador, Seccion, Tabla, fecha, moneda, useCarga } from '../ui';

/** Stock por sede: físico (dueño: inventario legado), reservado (HigiePro) y disponible; precio y publicación web. */
export default function Productos() {
  const [q, setQ] = useState('');
  const [aplicado, setAplicado] = useState({ q: '', sede: 'LIMA' });
  const [pagina, setPagina] = useState(0);
  const stock = useCarga(() => api(`/api/pedidos/stock${qs({ ...aplicado, pagina, tamano: 25 })}`), [aplicado, pagina]);
  const esGerente = tiene('GERENCIA_COMERCIAL');
  const publicaciones = useCarga(() => (tiene('GERENCIA_COMERCIAL', 'SUPERVISOR_VENTAS', 'COMERCIAL') ? api<any[]>('/api/ecommerce/productos') : Promise.resolve([])), []);
  const [precios, setPrecios] = useState<Record<string, string>>({});
  const [error, setError] = useState<any>(null);
  const [ok, setOk] = useState<string | null>(null);
  const pub = Object.fromEntries((publicaciones.datos ?? []).map((p) => [p.sku, p.habilitado]));

  const accion = async (f: () => Promise<any>, msj: (r: any) => string) => {
    setError(null);
    try { const r = await f(); setOk(msj(r)); stock.recargar(); publicaciones.recargar(); } catch (e) { setError(e); }
  };
  return (
    <>
      <h1>Productos y stock</h1>
      <p className="tenue">El stock FÍSICO lo administra el inventario legado (RES-05) y llega por sincronización; HigiePro administra solo las RESERVAS. Disponible = físico − reservado.</p>
      {ok && <Exito>{ok}</Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      <Seccion titulo="Disponibilidad por sede (RF2.4)" acciones={<>
        <form className="filtros" onSubmit={(e) => { e.preventDefault(); setPagina(0); setAplicado({ ...aplicado, q }); }}>
          <input placeholder="Buscar producto" value={q} onChange={(e) => setQ(e.target.value)} data-testid="buscar-producto" />
          <select value={aplicado.sede} onChange={(e) => setAplicado({ ...aplicado, sede: e.target.value })}><option>LIMA</option><option>AREQUIPA</option></select>
          <button className="btn btn-sec" type="submit">Buscar</button>
        </form>
        {tiene('SUPERVISOR_VENTAS', 'ALMACEN') && <button className="btn btn-sec" onClick={() => accion(() => api('/api/pedidos/stock/sincronizar', { metodo: 'POST', cuerpo: {} }),
          (r) => `Sincronización: ${r.actualizados} actualizados, ${r.creados} creados, ${r.noSincronizados} sin sincronizar (${r.duracionMs} ms). ${r.errores.join(' ')}`)}>Sincronizar ahora</button>}
      </>}>
        <Tabla filas={stock.datos?.items ?? []} clave={(s) => s.sku + s.sede} columnas={[
          ['Producto', (s) => <><b>{s.nombre}</b><div className="tenue">{s.sku} · {s.presentacion}</div></>], ['Sede', (s) => s.sede],
          ['Físico', (s) => s.fisico], ['Reservado', (s) => s.reservado], ['Disponible', (s) => <b data-testid={`disponible-${s.sku}`}>{s.disponible}</b>],
          ['Precio vigente', (s) => moneda(s.precio)],
          ['Sincronizado', (s) => <><span className="tenue">{fecha(s.sincronizado_en, true)}</span><div className="tenue">{s.fuente}</div></>],
          ['Conciliación', (s) => (s.requiere_conciliacion ? <span className="chip chip-naranja" title={`El legado reporta ${s.fisico_reportado}`}>REQUERIDA</span> : <span className="chip chip-verde">OK</span>)],
          ['Tienda web', (s) => (pub[s.sku] === undefined ? '—' : <Etiqueta valor={pub[s.sku] ? 'DISPONIBLE' : 'AGOTADO'} titulo={pub[s.sku] ? 'Publicado' : 'Retirado'} />)],
          ...(esGerente ? [['Acciones (gerencia)', (s: any) => (
            <div className="filtros">
              <input style={{ width: 80 }} placeholder="S/" value={precios[s.sku] ?? ''} onChange={(e) => setPrecios({ ...precios, [s.sku]: e.target.value })} data-testid={`precio-${s.sku}`} />
              <button className="btn btn-mini" onClick={() => accion(() => api(`/api/integracion/productos/${s.sku}/precio`, { metodo: 'PUT', cuerpo: { precio: Number(precios[s.sku]) } }),
                (r) => `Precio de ${r.sku}: ${moneda(r.precioAnterior)} → ${moneda(r.precioNuevo)} (herramienta comercial simulada).`)} data-testid={`cambiar-precio-${s.sku}`}>Cambiar precio</button>
              {pub[s.sku] !== undefined && <button className="btn btn-sec btn-mini" onClick={() => accion(() => api(`/api/ecommerce/productos/${s.sku}/publicacion`, { metodo: 'PUT', cuerpo: { habilitado: !pub[s.sku] } }),
                (r) => `${r.sku} ${r.habilitado ? 'publicado' : 'retirado'} de la tienda (visible en ≤ 60 s por la caché del catálogo).`)}>{pub[s.sku] ? 'Retirar de la web' : 'Publicar en la web'}</button>}
            </div>
          )] as [string, (f: any) => any]] : [])]} />
        {stock.datos && <Paginador pagina={stock.datos.pagina} tamano={stock.datos.tamano} total={stock.datos.total} cambiar={setPagina} />}
      </Seccion>
    </>
  );
}
