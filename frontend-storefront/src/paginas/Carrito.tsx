import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError, api, moneda } from '../api';
import { autenticado, clienteId, ingresar } from '../auth';
import { useTienda } from '../App';

/**
 * P-06: 1 Carrito → 2 Confirmación (resumen revalidado en el servidor) → 3 Pago seguro (pasarela FICTICIA).
 * La clave de operación se genera una vez por intento y se reutiliza en reintentos o doble clic (ESCC-10).
 */
export default function Carrito() {
  const { sede, refrescarCarrito } = useTienda();
  const id = clienteId();
  const [paso, setPaso] = useState(1);
  const [carrito, setCarrito] = useState<any>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [enviando, setEnviando] = useState(false);
  const local: Record<string, number> = JSON.parse(localStorage.getItem('higiepro-carrito-local') || '{}');

  const cargar = useCallback(async (resumen = false) => {
    if (!id) return;
    const c = await api(`/api/tienda/clientes/${id}/carrito${resumen ? '/resumen' : ''}?sede=${sede}`);
    setCarrito(c);
    refrescarCarrito();
  }, [id, sede, refrescarCarrito]);
  useEffect(() => { cargar().catch((e) => setError(e)); }, [cargar]);

  const cambiar = async (sku: string, cantidad: number) => {
    setError(null);
    try {
      if (cantidad <= 0) await api(`/api/tienda/clientes/${id}/carrito/items/${sku}?sede=${sede}`, { metodo: 'DELETE' });
      else await api(`/api/tienda/clientes/${id}/carrito/items/${sku}?sede=${sede}`, { metodo: 'PUT', cuerpo: { cantidad } });
      await cargar(paso === 2);
    } catch (e: any) { setError(e); }
  };
  const irAConfirmacion = async () => { setError(null); try { await cargar(true); setPaso(2); } catch (e: any) { setError(e); } };
  const generarPedido = async () => {
    if (enviando) return;
    setEnviando(true);
    setError(null);
    let clave = sessionStorage.getItem('higiepro-clave-checkout');
    if (!clave) { clave = `web-${crypto.randomUUID()}`; sessionStorage.setItem('higiepro-clave-checkout', clave); }
    try {
      const r = await api('/api/tienda/checkout', { metodo: 'POST', cabeceras: { 'Idempotency-Key': clave },
        cuerpo: { sede, items: carrito.items.map((i: any) => ({ sku: i.sku, cantidad: i.cantidad, precioAceptado: i.precioVigente })) } });
      sessionStorage.removeItem('higiepro-clave-checkout');
      setPaso(3);
      window.location.href = r.pago.url;
    } catch (e: any) {
      setError(e);
      if (['PRECIO_CAMBIO', 'STOCK_INSUFICIENTE', 'IDEMPOTENCIA_CONFLICTO'].includes(e.codigo)) {
        sessionStorage.removeItem('higiepro-clave-checkout');
        await cargar(true).catch(() => {});
      }
      setEnviando(false);
    }
  };

  if (!autenticado()) {
    return (
      <div className="tarjeta">
        <h1>Tu carrito</h1>
        {Object.keys(local).length === 0 ? <p>Tu carrito está vacío.</p> : <ul>{Object.entries(local).map(([s, c]) => <li key={s}>{c} × {s}</li>)}</ul>}
        <p>Para revisar precios vigentes y comprar, ingresa con tu cuenta. Tu carrito se conservará.</p>
        <button className="btn" onClick={ingresar} data-testid="ingresar-para-comprar">Ingresar y continuar</button>
      </div>
    );
  }
  if (!carrito) return <p className="tenue">Cargando carrito…</p>;
  const items = carrito.items as any[];
  return (
    <>
      <div className="pasos" aria-label="Pasos de la compra"><span className={paso === 1 ? 'activo' : ''}>1 Carrito</span><span className={paso === 2 ? 'activo' : ''}>2 Confirmación</span><span className={paso === 3 ? 'activo' : ''}>3 Pago seguro</span></div>
      {error && (
        <div className={`alerta ${error.status === 409 ? 'alerta-ambar' : 'alerta-roja'}`} role="alert" data-testid="error-checkout">
          <b>{error.message}</b>
          {error.detalle?.cambios && <ul>{error.detalle.cambios.map((c: any) => <li key={c.sku}>{c.nombre}: {moneda(c.precioAceptado)} → <b>{moneda(c.precioVigente)}</b></li>)}</ul>}
          {error.detalle?.faltantes && <ul>{error.detalle.faltantes.map((f: any) => <li key={f.sku}>{f.nombre ?? f.descripcion ?? f.sku}: pediste {f.solicitado}, quedan {f.disponible}</li>)}</ul>}
        </div>
      )}
      <div className="tarjeta">
        <h1>{paso === 1 ? 'Tu carrito' : 'Confirma tu compra'}</h1>
        {items.length === 0 && <p>Tu carrito está vacío. <Link to="/">Ver productos</Link></p>}
        {items.map((i) => (
          <div className="item" key={i.sku} data-testid={`item-${i.sku}`}>
            <div className="icono" aria-hidden>{i.icono}</div>
            <div>
              <b>{i.nombre}</b><div className="tenue">{i.presentacion} · {moneda(i.precioVigente)} c/u</div>
              {i.precioCambio && <div className="chip chip-POCAS_UNIDADES" data-testid={`precio-cambio-${i.sku}`}>Precio actualizado: antes {moneda(i.precioVisto)}</div>}
              {i.stockInsuficiente && <div className="chip chip-AGOTADO" data-testid={`sin-stock-${i.sku}`}>Solo quedan {i.disponible}</div>}
              <div className="cantidad" style={{ marginTop: 6 }}>
                <button onClick={() => cambiar(i.sku, i.cantidad - 1)} aria-label="Quitar uno">−</button><b>{i.cantidad}</b>
                <button onClick={() => cambiar(i.sku, i.cantidad + 1)} aria-label="Agregar uno" disabled={i.cantidad >= i.disponible}>+</button>
                <button onClick={() => cambiar(i.sku, 0)} aria-label="Eliminar" title="Eliminar">🗑️</button>
              </div>
            </div>
            <b>{moneda(i.subtotal)}</b>
          </div>
        ))}
      </div>
      {items.length > 0 && (
        <div className="tarjeta">
          <div className="totales">
            <span>Subtotal (sin IGV)</span><span>{moneda(carrito.subtotalSinIgv)}</span>
            <span>IGV (18 %)</span><span>{moneda(carrito.igv)}</span>
            <span>Envío ({sede})</span><span>Gratis</span>
            <span className="total">Total a pagar</span><span className="total" data-testid="total-carrito">{moneda(carrito.total)}</span>
          </div>
          {paso === 2 && !carrito.requiereRevision && <div className="alerta alerta-verde" style={{ marginTop: 10 }} data-testid="revalidado">✓ Precios y disponibilidad revalidados en el servidor.</div>}
          {carrito.requiereRevision && <div className="alerta alerta-ambar" style={{ marginTop: 10 }} data-testid="requiere-revision">Algunos productos cambiaron de precio o disponibilidad. Revisa antes de pagar.</div>}
          {paso === 1 ? (
            <button className="btn btn-ancho" onClick={irAConfirmacion} data-testid="continuar-confirmacion">Continuar</button>
          ) : (
            <>
              <button className="btn btn-ancho" disabled={enviando || carrito.items.some((i: any) => i.stockInsuficiente)} onClick={generarPedido} data-testid="generar-pedido">
                {enviando ? 'Generando pedido…' : `Generar pedido y pagar ${moneda(carrito.total)}`}</button>
              <p className="tenue">🔒 El pago se realiza en una pasarela externa (aquí, un simulador ficticio). HigiePro no recibe ni guarda datos de tarjeta. <Link to="/libro-reclamaciones">Libro de Reclamaciones</Link></p>
              <button className="btn btn-sec" onClick={() => setPaso(1)}>← Volver al carrito</button>
            </>
          )}
        </div>
      )}
    </>
  );
}
