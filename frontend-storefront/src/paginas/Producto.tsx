import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, fecha, moneda } from '../api';
import { useTienda } from '../App';

/** RF4.3–RF4.5: detalle con precio vigente y disponibilidad consultados sin caché. */
export default function Producto() {
  const { sku } = useParams();
  const { sede, agregar } = useTienda();
  const [p, setP] = useState<any>(null);
  const [cantidad, setCantidad] = useState(1);
  const [mensaje, setMensaje] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => { api(`/api/tienda/productos/${sku}?sede=${sede}`).then(setP).catch((e) => setError(e.message)); }, [sku, sede]);
  if (error) return <div className="alerta alerta-roja">{error} <Link to="/">Volver</Link></div>;
  if (!p) return <p className="tenue">Cargando…</p>;
  const agregarAlCarrito = async () => {
    setError(null);
    try { await agregar(p.sku, cantidad); setMensaje(`Agregaste ${cantidad} ${p.unidad}(s) al carrito.`); } catch (e: any) { setError(e.message); }
  };
  return (
    <div className="detalle">
      <div className="icono-grande" aria-hidden>{p.icono}</div>
      <div>
        <div className="tenue"><Link to="/">Catálogo</Link> › {p.categoria}</div>
        <h1 data-testid="producto-nombre">{p.nombre}</h1>
        <p>{p.descripcion}</p>
        <p className="tenue">{p.presentacion} · {p.marca} · código {p.sku}</p>
        <p style={{ fontSize: '1.6rem', fontWeight: 800 }} data-testid="producto-precio">{moneda(p.precioVigente)}</p>
        <p className="tenue">Precio vigente consultado ahora (actualizado {fecha(p.precioActualizadoEn)}). IGV incluido.</p>
        <p><span className={`chip chip-${p.indicador}`} data-testid="producto-disponibilidad">{p.indicador === 'AGOTADO' ? 'Agotado' : `${p.disponible} ${p.unidad}(s) disponibles en ${p.sede}`}</span></p>
        <div className="cantidad" style={{ margin: '12px 0' }}>
          <button onClick={() => setCantidad(Math.max(1, cantidad - 1))} aria-label="Menos">−</button>
          <b data-testid="producto-cantidad">{cantidad}</b>
          <button onClick={() => setCantidad(Math.min(p.disponible, cantidad + 1))} aria-label="Más">+</button>
        </div>
        <button className="btn btn-ancho" disabled={p.disponible <= 0} onClick={agregarAlCarrito} data-testid="producto-agregar">Agregar al carrito</button>
        {mensaje && <div className="alerta alerta-verde" style={{ marginTop: 10 }}>{mensaje} <Link to="/carrito">Ir al carrito</Link></div>}
      </div>
    </div>
  );
}
