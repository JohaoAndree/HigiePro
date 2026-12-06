import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { Link, Route, Routes, useNavigate, useSearchParams } from 'react-router-dom';
import { autenticado, clienteId, ingresar, nombre, salir } from './auth';
import { api } from './api';
import Catalogo from './paginas/Catalogo';
import Producto from './paginas/Producto';
import Carrito from './paginas/Carrito';
import { DetallePedidoWeb, LibroReclamaciones, MisNotificaciones, MisPedidos } from './paginas/Cuenta';

type Ctx = { sede: string; perfil: any; cantidadCarrito: number; refrescarCarrito: () => Promise<void>; agregar: (sku: string, cantidad: number) => Promise<void> };
export const TiendaCtx = createContext<Ctx>(null as any);
export const useTienda = () => useContext(TiendaCtx);

const LOCAL = 'higiepro-carrito-local';
const leerLocal = (): Record<string, number> => JSON.parse(localStorage.getItem(LOCAL) || '{}');

export default function App() {
  const navegar = useNavigate();
  const [sp] = useSearchParams();
  const [perfil, setPerfil] = useState<any>(null);
  const [cantidad, setCantidad] = useState(0);
  const [q, setQ] = useState(sp.get('q') ?? '');
  const sede = perfil?.ciudad ?? 'LIMA';

  const refrescarCarrito = useCallback(async () => {
    const id = clienteId();
    if (!id) { setCantidad(Object.values(leerLocal()).reduce((a, b) => a + b, 0)); return; }
    try {
      const c = await api(`/api/tienda/clientes/${id}/carrito?sede=${perfil?.ciudad ?? 'LIMA'}`);
      setCantidad(c.items.reduce((a: number, i: any) => a + i.cantidad, 0));
    } catch { /* sin carrito */ }
  }, [perfil]);

  // Carrito de visitante: vive en el navegador y se une al del cliente al iniciar sesión (4.4 D3).
  const agregar = useCallback(async (sku: string, cant: number) => {
    const id = clienteId();
    if (!id) {
      const l = leerLocal();
      l[sku] = (l[sku] ?? 0) + cant;
      localStorage.setItem(LOCAL, JSON.stringify(l));
    } else {
      const actual = await api(`/api/tienda/clientes/${id}/carrito?sede=${sede}`);
      const previo = actual.items.find((i: any) => i.sku === sku)?.cantidad ?? 0;
      await api(`/api/tienda/clientes/${id}/carrito/items/${sku}?sede=${sede}`, { metodo: 'PUT', cuerpo: { cantidad: previo + cant } });
    }
    await refrescarCarrito();
  }, [sede, refrescarCarrito]);

  useEffect(() => {
    if (!autenticado()) { refrescarCarrito(); return; }
    api('/api/tienda/mi-perfil').then(async (p) => {
      // Primero se une el carrito de visitante y DESPUÉS se publica el perfil: así las vistas que se recargan
      // al conocer el perfil (carrito, contador) ya leen el carrito unido y no uno vacío.
      const l = leerLocal();
      for (const [sku, c] of Object.entries(l)) {
        try { await api(`/api/tienda/clientes/${p.clienteId}/carrito/items/${sku}?sede=${p.ciudad}`, { metodo: 'PUT', cuerpo: { cantidad: c } }); } catch { /* sin stock */ }
      }
      localStorage.removeItem(LOCAL);
      setPerfil(p);
    }).catch(() => setPerfil(null));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => { refrescarCarrito(); }, [refrescarCarrito]);

  return (
    <TiendaCtx.Provider value={{ sede, perfil, cantidadCarrito: cantidad, refrescarCarrito, agregar }}>
      <header className="cab">
        <Link to="/" className="logo">HigiePro<small>Tienda virtual</small></Link>
        <form onSubmit={(e) => { e.preventDefault(); navegar(`/?q=${encodeURIComponent(q)}`); }} role="search">
          <input placeholder="Buscar jabón, alcohol en gel, papel…" value={q} onChange={(e) => setQ(e.target.value)} aria-label="Buscar productos" data-testid="tienda-buscar" />
          <button type="submit" aria-label="Buscar">🔍</button>
        </form>
        <nav>
          <Link to="/carrito" data-testid="ir-carrito">🛒 Carrito ({cantidad})</Link>
          <Link to="/libro-reclamaciones" data-testid="nav-libro">📖 Reclamaciones</Link>
          {autenticado() ? (
            <>
              <Link to="/pedidos" data-testid="mis-pedidos">📦 Mis pedidos</Link>
              <Link to="/notificaciones">🔔</Link>
              <button onClick={salir} title={nombre()} data-testid="tienda-salir">👤 {nombre().split(' ')[0]} · Salir</button>
            </>
          ) : <button onClick={ingresar} data-testid="tienda-ingresar">👤 Ingresar</button>}
        </nav>
      </header>
      <div className="aviso">Demo académica: productos, precios y clientes FICTICIOS. Los pagos se simulan (no ingrese datos de tarjeta) y ningún mensaje sale de esta computadora.</div>
      <main>
        <Routes>
          <Route path="/" element={<Catalogo />} />
          <Route path="/producto/:sku" element={<Producto />} />
          <Route path="/carrito" element={<Carrito />} />
          <Route path="/pedidos" element={<MisPedidos />} />
          <Route path="/pedidos/:id" element={<DetallePedidoWeb />} />
          <Route path="/libro-reclamaciones" element={<LibroReclamaciones />} />
          <Route path="/notificaciones" element={<MisNotificaciones />} />
          <Route path="*" element={<p>Página no encontrada. <Link to="/">Volver al catálogo</Link></p>} />
        </Routes>
      </main>
      <footer className="pie">
        HigiePro Comercial S.A.C. (ficticia) · Lima y Arequipa ·{' '}
        <Link to="/libro-reclamaciones" data-testid="enlace-libro">📖 Libro de Reclamaciones</Link> (Ley N.° 29571) · Pagos procesados por pasarela externa (PCI DSS); HigiePro no almacena datos de tarjetas.
      </footer>
    </TiendaCtx.Provider>
  );
}
