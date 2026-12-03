import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, moneda } from '../api';
import { useTienda } from '../App';

/** P-05: catálogo, búsqueda y filtros (RF4.1, RF4.2, RF4.4, RF4.5). */
export default function Catalogo() {
  const [sp, setSp] = useSearchParams();
  const { sede, agregar } = useTienda();
  const [categorias, setCategorias] = useState<any[]>([]);
  const [datos, setDatos] = useState<any>(null);
  const [error, setError] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);
  const [cargadoEnMs, setCargadoEnMs] = useState<number | null>(null);
  const q = sp.get('q') ?? '';
  const categoria = sp.get('categoria') ?? '';
  const [min, setMin] = useState(sp.get('min') ?? '');
  const [max, setMax] = useState(sp.get('max') ?? '');
  const soloStock = sp.get('stock') === '1';
  const pagina = Number(sp.get('p') ?? 0);
  const fijar = (k: string, v: string) => { const n = new URLSearchParams(sp); if (v) n.set(k, v); else n.delete(k); if (k !== 'p') n.delete('p'); setSp(n); };

  useEffect(() => { api('/api/tienda/categorias').then(setCategorias).catch(() => {}); }, []);
  useEffect(() => {
    const t0 = performance.now();
    const p = new URLSearchParams({ sede, pagina: String(pagina), tamano: '12' });
    if (q) p.set('q', q);
    if (categoria) p.set('categoria', categoria);
    if (sp.get('min')) p.set('precioMin', sp.get('min')!);
    if (sp.get('max')) p.set('precioMax', sp.get('max')!);
    if (soloStock) p.set('soloStock', 'true');
    api(`/api/tienda/catalogo?${p}`).then((d) => { setDatos(d); setError(null); requestAnimationFrame(() => setCargadoEnMs(Math.round(performance.now() - t0))); }).catch((e) => setError(e.message));
  }, [q, categoria, soloStock, pagina, sede, sp]);

  const agregarUno = async (p: any) => {
    try { await agregar(p.sku, 1); setAviso(`Agregaste 1 ${p.unidad} de ${p.nombre} al carrito.`); } catch (e: any) { setAviso(e.message); }
  };
  return (
    <>
      <h1>{q ? `Resultados para «${q}»` : 'Productos de limpieza e higiene'}</h1>
      <div className="categorias">
        <button className={!categoria ? 'activa' : ''} onClick={() => fijar('categoria', '')}>Todas</button>
        {categorias.map((c) => <button key={c.categoria} className={categoria === c.categoria ? 'activa' : ''} onClick={() => fijar('categoria', c.categoria)} data-testid={`categoria-${c.categoria}`}>{c.categoria} ({c.productos})</button>)}
      </div>
      <form className="filtros" onSubmit={(e) => { e.preventDefault(); const n = new URLSearchParams(sp); min ? n.set('min', min) : n.delete('min'); max ? n.set('max', max) : n.delete('max'); setSp(n); }}>
        Precio S/ <input type="number" min={0} placeholder="desde" value={min} onChange={(e) => setMin(e.target.value)} aria-label="Precio mínimo" />
        – <input type="number" min={0} placeholder="hasta" value={max} onChange={(e) => setMax(e.target.value)} aria-label="Precio máximo" />
        <button className="btn btn-sec" type="submit">Aplicar</button>
        <label><input type="checkbox" checked={soloStock} onChange={(e) => fijar('stock', e.target.checked ? '1' : '')} /> Solo con stock</label>
        <span className="tenue">Sede {sede}</span>
      </form>
      {aviso && <div className="alerta alerta-verde" role="status" data-testid="aviso-carrito">{aviso} <Link to="/carrito">Ver carrito</Link></div>}
      {error && <div className="alerta alerta-roja">{error}</div>}
      {datos && (
        <>
          <div className="grilla" data-testid="grilla-catalogo">
            {datos.items.map((p: any) => (
              <article className="prod" key={p.sku} data-testid={`producto-${p.sku}`}>
                <div className="icono" aria-hidden>{p.icono}</div>
                <Link className="nombre" to={`/producto/${p.sku}`}>{p.nombre}</Link>
                <div className="tenue">{p.presentacion} · {p.categoria}</div>
                <div className="precio">{moneda(p.precio_referencia)}</div>
                <div><span className={`chip chip-${p.indicador}`}>{p.indicador === 'AGOTADO' ? 'Agotado' : p.indicador === 'POCAS_UNIDADES' ? `Últimas ${p.disponible}` : `${p.disponible} disponibles`}</span></div>
                <button className="btn btn-ancho" disabled={p.disponible <= 0} onClick={() => agregarUno(p)} data-testid={`agregar-${p.sku}`}>Agregar al carrito</button>
              </article>
            ))}
          </div>
          {datos.items.length === 0 && <p className="tenue">No hay productos que coincidan.</p>}
          <div className="filtros" style={{ justifyContent: 'center', marginTop: 14 }}>
            <button className="btn btn-sec" disabled={pagina <= 0} onClick={() => fijar('p', String(pagina - 1))}>‹</button>
            <span>Página {pagina + 1} de {Math.max(1, Math.ceil(datos.total / 12))} · {datos.total} productos</span>
            <button className="btn btn-sec" disabled={(pagina + 1) * 12 >= datos.total} onClick={() => fijar('p', String(pagina + 1))}>›</button>
          </div>
          <p className="tenue" data-testid="tiempo-catalogo">Catálogo mostrado en {cargadoEnMs ?? '—'} ms (lista con caché de 60 s; disponibilidad consultada al momento).</p>
        </>
      )}
    </>
  );
}
