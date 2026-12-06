// Preparación de datos de cada ejecución SIN borrar el trabajo previo: SKUs y clientes nuevos con el id de la ejecución.
import { api, solicitar, token, exigir } from './http.mjs';
import { fijarStockLaboratorio } from './bd.mjs';
import { contenedores } from './docker.mjs';

export const SIM = process.env.LAB_SIMULADORES_URL || 'http://higiepro-simuladores:7000';
export const PASARELA = 'http://higiepro-simuladores:7301';

/** Alta de un SKU de laboratorio por los canales normales: legado (físico) → maestro → sincronización M2 → publicación web. */
export async function crearSkuLaboratorio({ ejecucion, sufijo = '', fisico = 5, precio = 48, nombre = 'Alcohol en gel 70°', publicar = true, sede = 'LIMA' }) {
  const sku = `LAB-${ejecucion.replace(/^[A-Z]+/, '')}${sufijo}`.toUpperCase().slice(0, 30);
  const tTec = await token('demo.tecnico');
  const acciones = [];
  const r1 = await solicitar('POST', `${SIM}/simuladores/api/inventario/articulos`, { cuerpo: { sku, sede, cantidad: fisico } });
  exigir(r1, 'Registrar stock físico en el inventario legado (simulador)');
  acciones.push(`Inventario legado (simulador): ${sku} con ${fisico} unidad(es) físicas en ${sede}`);
  exigir(await api('POST', '/api/integracion/productos', { token: tTec, cuerpo: { sku, nombre: `${nombre} · lote ${ejecucion}`,
    descripcion: 'Producto FICTICIO de laboratorio para escenarios de calidad', categoria: 'Jabones y geles', presentacion: 'Bidón 4 L',
    unidad: 'bidón', icono: '🧪', precio } }), 'Alta en el maestro de productos');
  acciones.push(`Maestro de productos (herramienta comercial simulada): ${sku} a S/ ${precio}`);
  const verif = exigir(await api('POST', '/api/integracion/inventario/verificar', { token: tTec, cuerpo: { skus: [sku], sede } }), 'Verificar stock en inventario');
  await fijarStockLaboratorio(sku, sede, fisico);
  acciones.push(`Pedidos registra stock físico verificado desde el legado: ${JSON.stringify({ sku, sede, fisico, verificado: verif.fisicoPorSku?.[sku] ?? fisico })}`);
  if (publicar) {
    exigir(await api('PUT', `/api/ecommerce/productos/${sku}/publicacion`, { token: tTec, cuerpo: { habilitado: true } }), 'Publicar en la tienda');
    acciones.push(`E-commerce publica ${sku} en la tienda`);
  }
  return { sku, acciones };
}

/** Crea un cliente B2B nuevo (RUC ficticio único por ejecución) para no alterar a los clientes de la historia. */
export async function crearClientePrueba(ejecucion, etiqueta) {
  const tEje = await token('ejecutivo.lima');
  const digitos = String(Date.now()).slice(-9);
  const r = await api('POST', '/api/crm/clientes', { token: tEje, cuerpo: {
    tipoCliente: 'B2B', tipoDocumento: 'RUC', numeroDocumento: `20${digitos}`, razonSocial: `${etiqueta} ${ejecucion} S.A.C.`,
    telefono: '+51 900 999 000', correo: `prueba.${ejecucion.toLowerCase()}@laboratorio.example`, direccion: 'Av. Laboratorio 123, Lima', ciudad: 'LIMA',
    aceptaPromociones: false } });
  return exigir(r, 'Registrar cliente de prueba');
}

/** Retira del carrito del cliente (por la API normal de la tienda) los SKU LAB-* que dejaron ejecuciones anteriores. */
export async function limpiarCarritoLaboratorio(tokenCliente, clienteId, sede = 'LIMA') {
  const c = await api('GET', `/api/tienda/clientes/${clienteId}/carrito?sede=${sede}`, { token: tokenCliente });
  const lab = (c.body?.items || []).map((i) => i.sku).filter((s) => s.startsWith('LAB-'));
  for (const s of lab) await api('DELETE', `/api/tienda/clientes/${clienteId}/carrito/items/${s}?sede=${sede}`, { token: tokenCliente });
  return lab;
}

export async function configuracionActual() {
  try {
    const c = await contenedores();
    const b2 = c.find((x) => x.servicio === 'higiepro-backend-2');
    return b2 && b2.estado === 'running' ? 'HA' : 'NORMAL';
  } catch {
    return 'NORMAL';
  }
}

export async function relojFactor() {
  const r = await api('GET', '/api/info');
  return r.body?.relojFactor ?? 1;
}

export async function fijarModo(proveedor, modo, retardoMs) {
  return exigir(await solicitar('POST', `${SIM}/simuladores/api/modo`, { cuerpo: { proveedor, modo, retardoMs } }), `Modo ${proveedor}`);
}
