import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { api, qs } from '../../api';
import { ErrorApi, Etiqueta, Seccion, Tabla, moneda } from '../../ui';

/** P-03: registro de pedido en ≤ 5 pasos (cliente → productos → cantidades → registrar → confirmar). */
export default function NuevoPedido() {
  const navegar = useNavigate();
  const [sp] = useSearchParams();
  const [cliente, setCliente] = useState<any>(null);
  const [busquedaCliente, setBusquedaCliente] = useState('');
  const [clientes, setClientes] = useState<any[]>([]);
  const [sede, setSede] = useState('LIMA');
  const [canal, setCanal] = useState('B2B');
  const [busquedaProducto, setBusquedaProducto] = useState('');
  const [productos, setProductos] = useState<any[]>([]);
  const [lineas, setLineas] = useState<any[]>([]);
  const [observacion, setObservacion] = useState('');
  const [error, setError] = useState<any>(null);
  const [enviando, setEnviando] = useState(false);

  useEffect(() => {
    const id = sp.get('clienteId');
    if (id) api(`/api/crm/clientes/${id}`).then((c) => { setCliente(c); setSede(c.ciudad); }).catch(setError);
  }, [sp]);
  useEffect(() => {
    if (!busquedaCliente || cliente) return;
    const t = setTimeout(() => api(`/api/crm/clientes${qs({ q: busquedaCliente, estado: 'ACTIVO', tamano: 8 })}`).then((r) => setClientes(r.items)).catch(setError), 250);
    return () => clearTimeout(t);
  }, [busquedaCliente, cliente]);
  useEffect(() => {
    const t = setTimeout(() => api(`/api/pedidos/productos${qs({ q: busquedaProducto, sede })}`).then(setProductos).catch(setError), 250);
    return () => clearTimeout(t);
  }, [busquedaProducto, sede]);

  const agregar = (p: any) => {
    if (lineas.some((l) => l.sku === p.sku)) return;
    setLineas([...lineas, { ...p, cantidad: 1 }]);
  };
  const total = lineas.reduce((s, l) => s + Number(l.precio) * l.cantidad, 0);
  const registrar = async () => {
    setEnviando(true);
    setError(null);
    try {
      const r = await api('/api/pedidos', { metodo: 'POST', cuerpo: { clienteId: cliente.id, sede, canal, observacion, lineas: lineas.map((l) => ({ sku: l.sku, cantidad: Number(l.cantidad) })) } });
      navegar(`/pedidos/${r.id}?nuevo=1`);
    } catch (e) { setError(e); } finally { setEnviando(false); }
  };

  return (
    <>
      <h1>Registrar pedido (RF2.1–RF2.3)</h1>
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      <Seccion titulo="Paso 1 · Cliente (RF2.2)">
        {cliente ? (
          <div className="acciones" data-testid="cliente-seleccionado">
            <b>{cliente.razonSocial}</b> <Etiqueta valor={cliente.tipoCliente} /> <span className="tenue">{cliente.codigo} · {cliente.tipoDocumento} {cliente.numeroDocumento} · {cliente.ciudad}</span>
            <button className="btn btn-sec btn-mini" onClick={() => { setCliente(null); setBusquedaCliente(''); }}>Cambiar</button>
          </div>
        ) : (
          <>
            <input className="campo" style={{ padding: 8, minWidth: 340, border: '1px solid #cfd8d6', borderRadius: 8 }} placeholder="Buscar cliente activo por nombre, RUC o DNI"
              value={busquedaCliente} onChange={(e) => setBusquedaCliente(e.target.value)} data-testid="pedido-buscar-cliente" />
            <ul>{clientes.map((c) => <li key={c.id}><button className="btn btn-sec btn-mini" onClick={() => { setCliente({ id: c.id, razonSocial: c.razon_social, tipoCliente: c.tipo_cliente, codigo: c.codigo,
              tipoDocumento: c.tipo_documento, numeroDocumento: c.numero_documento, ciudad: c.ciudad }); setSede(c.ciudad); }} data-testid={`elegir-cliente-${c.id}`}>{c.razon_social}</button> <span className="tenue">{c.numero_documento}</span></li>)}</ul>
          </>
        )}
        <div className="filtros" style={{ marginTop: 10 }}>
          <label>Sede de despacho <select value={sede} onChange={(e) => setSede(e.target.value)}><option>LIMA</option><option>AREQUIPA</option></select></label>
          <label>Canal <select value={canal} onChange={(e) => setCanal(e.target.value)}><option value="B2B">B2B (ejecutivo)</option><option value="TIENDA">Mostrador</option></select></label>
        </div>
      </Seccion>
      <div className="cuadricula-2">
        <Seccion titulo="Paso 2 · Productos y disponibilidad (RF2.4)">
          <input placeholder="Buscar producto por nombre, código o categoría" value={busquedaProducto} onChange={(e) => setBusquedaProducto(e.target.value)}
            style={{ padding: 8, width: '100%', border: '1px solid #cfd8d6', borderRadius: 8, marginBottom: 8 }} data-testid="pedido-buscar-producto" />
          <Tabla filas={productos} clave={(p) => p.sku} columnas={[
            ['Producto', (p) => <><b>{p.icono} {p.nombre}</b><div className="tenue">{p.sku} · {p.presentacion}</div></>], ['Precio lista', (p) => moneda(p.precio)],
            ['Disponible', (p) => <><b>{p.disponible}</b> <span className="tenue">({p.fisico} físico − {p.reservado} reservado)</span></>],
            ['', (p) => <button className="btn btn-mini" onClick={() => agregar(p)} disabled={lineas.some((l) => l.sku === p.sku)} data-testid={`agregar-${p.sku}`}>Agregar</button>]]} />
        </Seccion>
        <Seccion titulo="Pasos 3 y 4 · Cantidades y registro">
          <Tabla filas={lineas} clave={(l) => l.sku} vacio="Agregue al menos un producto" columnas={[
            ['Producto', (l) => <><b>{l.nombre}</b><div className="tenue">{l.sku}</div></>],
            ['Cantidad', (l) => <input type="number" min={1} value={l.cantidad} style={{ width: 80 }} data-testid={`cantidad-${l.sku}`}
              onChange={(e) => setLineas(lineas.map((x) => (x.sku === l.sku ? { ...x, cantidad: Math.max(1, Number(e.target.value)) } : x)))} />],
            ['Disponibilidad', (l) => (l.cantidad > l.disponible ? <span className="chip chip-rojo" data-testid={`alerta-${l.sku}`}>Solo {Math.max(0, l.disponible)} disp. (RF2.5)</span> : <span className="chip chip-verde">OK</span>)],
            ['Subtotal ref.', (l) => moneda(Number(l.precio) * l.cantidad)],
            ['', (l) => <button className="btn btn-sec btn-mini" onClick={() => setLineas(lineas.filter((x) => x.sku !== l.sku))}>Quitar</button>]]} />
          <div className="campo" style={{ marginTop: 10 }}><label>Observación</label><input value={observacion} onChange={(e) => setObservacion(e.target.value)} /></div>
          <p className="tenue">Total referencial antes de descuentos del cliente: <b>{moneda(total)}</b>. El precio final aplica las condiciones comerciales del CRM.</p>
          {lineas.some((l) => l.cantidad > l.disponible) && <div className="alerta alerta-ambar">Hay líneas sin disponibilidad suficiente: el pedido se puede registrar, pero la confirmación será rechazada si no se ajusta.</div>}
          <div className="acciones">
            <button className="btn" disabled={!cliente || lineas.length === 0 || enviando} onClick={registrar} data-testid="registrar-pedido">{enviando ? 'Registrando…' : 'Registrar pedido (PENDIENTE)'}</button>
            <Link className="btn btn-sec" to="/pedidos">Cancelar</Link>
          </div>
          <p className="tenue">Paso 5: en el detalle, «Confirmar» reserva el stock de forma atómica.</p>
        </Seccion>
      </div>
    </>
  );
}
