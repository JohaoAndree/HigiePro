// Recorrido funcional: verifica los requisitos funcionales de los 5 módulos contra la API REAL (mismas rutas que las
// interfaces), con las cuentas de cada rol. Cada paso registra qué RF demuestra, qué se esperaba y qué se observó.
import { api, token, esperarHasta } from './http.mjs';
import { una } from './bd.mjs';
import { guardar, idEjecucion } from './evidencias.mjs';
import { configuracionActual } from './preparacion.mjs';

const c4 = (r) => `HTTP ${r.status}${r.body?.codigo ? ' ' + r.body.codigo : ''}`;

export async function recorridoFuncional() {
  const ejecucion = idEjecucion('F');
  const configuracion = await configuracionActual();
  const t = {};
  for (const u of ['ejecutivo.lima', 'supervisor.ventas', 'almacen.lima', 'atencion.lima', 'supervisor.postventa', 'gerente.comercial', 'gerente.general', 'cliente-7']) t[u] = await token(u);
  const pasos = [];
  const paso = async (rf, descripcion, fn) => {
    try {
      const { ok, detalle } = await fn();
      pasos.push({ rf, descripcion, cumple: !!ok, observado: detalle });
    } catch (e) {
      pasos.push({ rf, descripcion, cumple: false, observado: `Error: ${e.message}` });
    }
  };
  const sufijo = String(Date.now()).slice(-7);
  let nuevo = null;
  let pedido = null;

  // ------------------------------------------------------------------ M1 · CRM
  await paso(['RF1.1'], 'Registrar cliente B2C; documento duplicado y datos incompletos rechazados', async () => {
    const cuerpo = { tipoCliente: 'B2C', tipoDocumento: 'DNI', numeroDocumento: `7${sufijo}`, razonSocial: `Cliente recorrido ${ejecucion}`, telefono: '+51 900 555 010',
      correo: `recorrido.${sufijo}@cliente.example`, direccion: 'Jr. Prueba 101, Lima', ciudad: 'LIMA', aceptaPromociones: false };
    const a = await api('POST', '/api/crm/clientes', { token: t['ejecutivo.lima'], cuerpo });
    nuevo = a.body;
    const dup = await api('POST', '/api/crm/clientes', { token: t['ejecutivo.lima'], cuerpo });
    const inc = await api('POST', '/api/crm/clientes', { token: t['ejecutivo.lima'], cuerpo: { ...cuerpo, numeroDocumento: `6${sufijo}`, correo: '' } });
    return { ok: a.status === 201 && dup.status === 409 && dup.body?.codigo === 'CLIENTE_DUPLICADO' && inc.status === 400,
      detalle: `alta ${c4(a)} ${a.body?.codigo || ''}; duplicado ${c4(dup)}; sin correo ${c4(inc)}` };
  });
  await paso(['RF1.2'], 'Actualizar datos con versión; un segundo guardado con la versión antigua recibe conflicto', async () => {
    const f = (await api('GET', `/api/crm/clientes/${nuevo.id}`, { token: t['ejecutivo.lima'] })).body;
    const base = { razonSocial: f.razonSocial, nombreComercial: f.nombreComercial, telefono: '+51 900 555 011', correo: f.correo, direccion: f.direccion, ciudad: f.ciudad };
    const a = await api('PUT', `/api/crm/clientes/${nuevo.id}`, { token: t['ejecutivo.lima'], cuerpo: { ...base, version: f.version } });
    const b = await api('PUT', `/api/crm/clientes/${nuevo.id}`, { token: t['ejecutivo.lima'], cuerpo: { ...base, telefono: '+51 900 555 012', version: f.version } });
    return { ok: a.status === 200 && a.body?.version === f.version + 1 && b.status === 409, detalle: `primero ${c4(a)} (versión ${f.version}→${a.body?.version}); segundo ${c4(b)}` };
  });
  await paso(['RF1.3', 'RF1.9'], 'Ficha 360°: contactos, condiciones comerciales, segmentos, pedidos y casos; condiciones ocultas para Atención', async () => {
    const com = (await api('GET', '/api/crm/clientes/1', { token: t['ejecutivo.lima'] })).body;
    const ate = (await api('GET', '/api/crm/clientes/1', { token: t['atencion.lima'] })).body;
    const cond = com.condiciones?.[0];
    return { ok: com.contactos?.length >= 1 && Number(cond?.descuento_pct) === 10 && Number(cond?.linea_credito) === 50000 && Array.isArray(com.pedidos) && Array.isArray(com.casos)
      && !Array.isArray(ate.condiciones),
      detalle: `contactos ${com.contactos?.length}; condiciones ${cond?.lista_precio} ${cond?.descuento_pct} % y S/ ${cond?.linea_credito}; pedidos ${com.pedidos?.length}; casos ${com.casos?.length}; Atención ve condiciones: ${Array.isArray(ate.condiciones)}` };
  });
  await paso(['RF1.4'], 'Historial de compras en la ficha (proyección por eventos)', async () => {
    const f = (await api('GET', '/api/crm/clientes/1', { token: t['ejecutivo.lima'] })).body;
    const conf = f.pedidos.filter((p) => ['CONFIRMADO', 'ENTREGADO', 'EN_PREPARACION'].includes(p.estado));
    return { ok: conf.length >= 1, detalle: `${f.pedidos.length} pedidos en la ficha; último ${f.pedidos[0]?.codigo_pedido} ${f.pedidos[0]?.estado}` };
  });
  await paso(['RF1.5', 'RF1.6'], 'Registrar interacción y verla primero en el historial (orden descendente, con responsable)', async () => {
    const a = await api('POST', `/api/crm/clientes/${nuevo.id}/interacciones`, { token: t['ejecutivo.lima'], cuerpo: { tipo: 'LLAMADA', descripcion: `Llamada de seguimiento ${ejecucion}` } });
    const l = (await api('GET', `/api/crm/clientes/${nuevo.id}/interacciones`, { token: t['ejecutivo.lima'] })).body;
    return { ok: a.status === 201 && l[0]?.descripcion?.includes(ejecucion) && l[0]?.usuario === 'ejecutivo.lima', detalle: `alta ${c4(a)}; primera del historial: ${l[0]?.tipo} por ${l[0]?.usuario}` };
  });
  await paso(['RF1.7'], 'Buscar y filtrar clientes (texto, tipo y ciudad)', async () => {
    const a = (await api('GET', '/api/crm/clientes?q=Vida%20Plena', { token: t['ejecutivo.lima'] })).body;
    const b = (await api('GET', '/api/crm/clientes?tipo=B2B&ciudad=AREQUIPA&tamano=50', { token: t['ejecutivo.lima'] })).body;
    return { ok: a.items.some((c) => c.id === 1) && b.items.length > 0 && b.items.every((c) => c.tipo_cliente === 'B2B' && c.ciudad === 'AREQUIPA'),
      detalle: `«Vida Plena» → ${a.total} resultado(s); B2B de Arequipa → ${b.total} (todos cumplen el filtro)` };
  });
  await paso(['RF1.8'], 'Segmentos configurables: recálculo y miembros', async () => {
    const r = await api('POST', '/api/crm/segmentos/recalcular', { token: t['gerente.comercial'] });
    const s = (await api('GET', '/api/crm/segmentos', { token: t['gerente.comercial'] })).body;
    const aqp = s.find((x) => x.codigo === 'SEDE_AREQUIPA');
    const m = (await api('GET', `/api/crm/segmentos/${aqp.id}/clientes`, { token: t['gerente.comercial'] })).body;
    return { ok: r.status === 200 && s.length >= 3 && m.length > 0, detalle: `recálculo ${c4(r)}; ${s.length} criterios; SEDE_AREQUIPA con ${m.length} clientes` };
  });
  await paso(['RF1.10'], 'Inactivar cliente: conserva su historial y bloquea pedidos nuevos; luego se reactiva', async () => {
    const f = (await api('GET', `/api/crm/clientes/${nuevo.id}`, { token: t['ejecutivo.lima'] })).body;
    const a = await api('PATCH', `/api/crm/clientes/${nuevo.id}/estado`, { token: t['ejecutivo.lima'], cuerpo: { version: f.version, estado: 'INACTIVO', motivo: 'Prueba del recorrido funcional' } });
    const p = await api('POST', '/api/pedidos', { token: t['ejecutivo.lima'], cuerpo: { clienteId: nuevo.id, sede: 'LIMA', lineas: [{ sku: 'HIG-JAB-001', cantidad: 1 }] } });
    const h = (await api('GET', `/api/crm/clientes/${nuevo.id}/interacciones`, { token: t['ejecutivo.lima'] })).body;
    const f2 = (await api('GET', `/api/crm/clientes/${nuevo.id}`, { token: t['ejecutivo.lima'] })).body;
    const b = await api('PATCH', `/api/crm/clientes/${nuevo.id}/estado`, { token: t['ejecutivo.lima'], cuerpo: { version: f2.version, estado: 'ACTIVO', motivo: 'Fin de la prueba' } });
    return { ok: a.status === 200 && p.status === 409 && p.body?.codigo === 'CLIENTE_INACTIVO' && h.length >= 1 && b.status === 200,
      detalle: `inactivar ${c4(a)}; pedido nuevo ${c4(p)}; interacciones conservadas ${h.length}; reactivar ${c4(b)}` };
  });

  // ------------------------------------------------------------------ M2 · Pedidos
  await paso(['RF2.1', 'RF2.2', 'RF2.3'], 'Registrar pedido multilínea (PENDIENTE); cliente inexistente, cantidad 0 y SKU inexistente rechazados', async () => {
    const a = await api('POST', '/api/pedidos', { token: t['ejecutivo.lima'], cuerpo: { clienteId: 5, sede: 'AREQUIPA', canal: 'B2B', observacion: `Recorrido ${ejecucion}`,
      lineas: [{ sku: 'HIG-JAB-002', cantidad: 3 }, { sku: 'HIG-BOL-030', cantidad: 2 }] } });
    pedido = a.body;
    const x1 = await api('POST', '/api/pedidos', { token: t['ejecutivo.lima'], cuerpo: { clienteId: 999999, sede: 'LIMA', lineas: [{ sku: 'HIG-JAB-001', cantidad: 1 }] } });
    const x2 = await api('POST', '/api/pedidos', { token: t['ejecutivo.lima'], cuerpo: { clienteId: 5, sede: 'AREQUIPA', lineas: [{ sku: 'HIG-JAB-001', cantidad: 0 }] } });
    const x3 = await api('POST', '/api/pedidos', { token: t['ejecutivo.lima'], cuerpo: { clienteId: 5, sede: 'AREQUIPA', lineas: [{ sku: 'NO-EXISTE-999', cantidad: 1 }] } });
    return { ok: [200, 201].includes(a.status) && pedido?.estado === 'PENDIENTE' && pedido?.lineas?.length === 2 && x1.status >= 400 && x2.status === 400 && x3.status >= 400 && x3.status < 500,
      detalle: `${pedido?.codigo} ${pedido?.estado} con ${pedido?.lineas?.length} líneas; inexistente ${c4(x1)}; cantidad 0 ${c4(x2)}; SKU inexistente ${c4(x3)}` };
  });
  await paso(['RF2.4'], 'Disponibilidad por SKU y sede: físico − reservado', async () => {
    const d = (await api('GET', '/api/pedidos/disponibilidad?skus=HIG-JAB-002,HIG-GEL-003&sede=LIMA', { token: t['ejecutivo.lima'] })).body;
    const ok = ['HIG-JAB-002', 'HIG-GEL-003'].every((s) => d[s] && d[s].disponible === d[s].fisico - d[s].reservado);
    return { ok, detalle: Object.entries(d).map(([s, v]) => `${s}: ${v.fisico} − ${v.reservado} = ${v.disponible}`).join('; ') };
  });
  await paso(['RF2.6'], 'Modificar pedido PENDIENTE con versión; un pedido confirmado ya no se edita', async () => {
    const a = await api('PUT', `/api/pedidos/${pedido.id}`, { token: t['ejecutivo.lima'], cuerpo: { version: pedido.version, observacion: 'Se ajusta la cantidad',
      lineas: [{ sku: 'HIG-JAB-002', cantidad: 4 }, { sku: 'HIG-BOL-030', cantidad: 2 }] } });
    const c = await api('POST', `/api/pedidos/${pedido.id}/confirmar`, { token: t['ejecutivo.lima'], cuerpo: { version: a.body?.version } });
    const b = await api('PUT', `/api/pedidos/${pedido.id}`, { token: t['ejecutivo.lima'], cuerpo: { version: c.body?.pedido?.version, lineas: [{ sku: 'HIG-JAB-002', cantidad: 1 }] } });
    return { ok: a.status === 200 && c.status === 200 && b.status === 409, detalle: `edición ${c4(a)}; confirmación ${c.body?.resultado}; edición tras confirmar ${c4(b)}` };
  });
  await paso(['RF2.8'], 'Detalle del pedido: cliente, líneas, reservas, historial y eventos', async () => {
    const d = (await api('GET', `/api/pedidos/${pedido.id}`, { token: t['ejecutivo.lima'] })).body;
    return { ok: d.clienteNombre && d.lineas?.length === 2 && d.reservas?.length === 2 && d.historial?.length >= 2 && d.eventos?.length >= 1,
      detalle: `${d.codigo} de ${d.clienteNombre}: ${d.lineas?.length} líneas, ${d.reservas?.length} reservas, ${d.historial?.length} estados, ${d.eventos?.length} eventos` };
  });
  await paso(['RF2.9'], 'Estados: transición inválida (409), rol sin permiso (403) y avance válido de Almacén', async () => {
    const x1 = await api('POST', `/api/pedidos/${pedido.id}/estado`, { token: t['almacen.lima'], cuerpo: { estado: 'ENTREGADO' } });
    const x2 = await api('POST', `/api/pedidos/${pedido.id}/estado`, { token: t['ejecutivo.lima'], cuerpo: { estado: 'EN_PREPARACION' } });
    const a = await api('POST', `/api/pedidos/${pedido.id}/estado`, { token: t['almacen.lima'], cuerpo: { estado: 'EN_PREPARACION', motivo: 'Picking' } });
    return { ok: x1.status === 409 && x2.status === 403 && a.status === 200, detalle: `CONFIRMADO→ENTREGADO ${c4(x1)}; ejecutivo→EN_PREPARACION ${c4(x2)}; almacén ${c4(a)} ${a.body?.pedido?.estado}` };
  });

  // ------------------------------------------------------------------ M3 · Atención
  let consulta = null;
  await paso(['RF3.1', 'RF3.5'], 'Registrar consulta y ver su detalle con historial', async () => {
    const a = await api('POST', '/api/atencion/casos', { token: t['atencion.lima'], cuerpo: { tipoCaso: 'CONSULTA', clienteId: 3, motivoCodigo: 'FICHA_TECNICA',
      descripcion: `Consulta de dosificación ${ejecucion}`, prioridad: 'BAJA', canal: 'TELEFONO' } });
    consulta = a.body;
    const d = (await api('GET', `/api/atencion/casos/${consulta.id}`, { token: t['atencion.lima'] })).body;
    return { ok: a.status === 201 && d.codigoCaso === consulta.codigoCaso && Array.isArray(d.historial), detalle: `${consulta.codigoCaso} ${d.estado}; historial ${d.historial?.length} fila(s)` };
  });
  await paso(['RF3.2'], 'Reclamo desde el Libro de Reclamaciones de la tienda (correlativo LR)', async () => {
    const a = await api('POST', '/api/tienda/libro-reclamaciones', { token: t['cliente-7'], cuerpo: { tipoRegistro: 'RECLAMO', motivoCodigo: 'PRODUCTO_DEFECTUOSO',
      detalle: `Guantes con defectos (recorrido ${ejecucion})`, pedidoConsumidor: 'Cambio del producto' } });
    return { ok: a.status === 201 && /^LR-\d{4}-\d{6}$/.test(a.body?.libro?.codigo || ''), detalle: `${c4(a)} · ${a.body?.libro?.codigo} (caso ${a.body?.codigoCaso})` };
  });
  await paso(['RF3.4'], 'Devolución: cantidad mayor a la comprada rechazada; cantidad válida registrada', async () => {
    const base = { tipoCaso: 'DEVOLUCION', clienteId: 7, pedidoId: 7, motivoCodigo: 'NO_CONFORME', descripcion: `Devolución ${ejecucion}`, prioridad: 'MEDIA', canal: 'TELEFONO' };
    const x = await api('POST', '/api/atencion/casos', { token: t['atencion.lima'], cuerpo: { ...base, items: [{ sku: 'HIG-GUA-050', cantidad: 5, motivo: 'Exceso' }] } });
    const a = await api('POST', '/api/atencion/casos', { token: t['atencion.lima'], cuerpo: { ...base, items: [{ sku: 'HIG-GUA-050', cantidad: 1, motivo: 'Caja abierta' }] } });
    return { ok: x.status === 409 && x.body?.codigo === 'CANTIDAD_EXCEDE' && a.status === 201, detalle: `5 de 2 comprados ${c4(x)}; 1 unidad ${c4(a)} ${a.body?.codigoCaso || ''}` };
  });
  await paso(['RF3.8', 'RF3.9'], 'Historial de atención del cliente (descendente) y filtros por tipo y estado', async () => {
    const h = (await api('GET', '/api/atencion/casos?clienteId=7&tamano=50', { token: t['atencion.lima'] })).body.items;
    const ordenado = h.every((c, i) => i === 0 || new Date(h[i - 1].fecha_registro) >= new Date(c.fecha_registro));
    const r = (await api('GET', '/api/atencion/casos?tipo=RECLAMO&tamano=50', { token: t['atencion.lima'] })).body.items;
    const e = (await api('GET', '/api/atencion/casos?estado=REGISTRADO&tamano=50', { token: t['atencion.lima'] })).body.items;
    return { ok: h.length >= 2 && ordenado && r.length > 0 && r.every((c) => c.tipo_caso === 'RECLAMO') && e.every((c) => c.estado === 'REGISTRADO'),
      detalle: `cliente 7: ${h.length} casos en orden ${ordenado ? 'descendente' : 'INCORRECTO'}; filtro RECLAMO ${r.length}; filtro REGISTRADO ${e.length}` };
  });

  // ------------------------------------------------------------------ M4 · E-commerce
  await paso(['RF4.1', 'RF4.2', 'RF4.3'], 'Catálogo, búsqueda, filtro por categoría y detalle con precio vigente', async () => {
    const c = (await api('GET', '/api/tienda/catalogo?sede=AREQUIPA&tamano=12')).body;
    const b = (await api('GET', '/api/tienda/catalogo?sede=AREQUIPA&q=guantes')).body;
    const f = (await api('GET', `/api/tienda/catalogo?sede=AREQUIPA&categoria=${encodeURIComponent('Protección personal')}`)).body;
    const d = (await api('GET', '/api/tienda/productos/HIG-GUA-050?sede=AREQUIPA')).body;
    return { ok: c.items.length > 0 && b.items.some((p) => p.sku === 'HIG-GUA-050') && f.items.every((p) => p.categoria === 'Protección personal') && Number(d.precioVigente) > 0,
      detalle: `catálogo ${c.total} productos; «guantes» → ${b.total}; categoría → ${f.total}; detalle ${d.nombre} S/ ${d.precioVigente}` };
  });
  await paso(['RF4.5'], 'La disponibilidad de la tienda coincide con la de Pedidos (físico − reservado)', async () => {
    const d = (await api('GET', '/api/tienda/productos/HIG-GEL-003?sede=LIMA')).body;
    const p = (await api('GET', '/api/pedidos/disponibilidad?skus=HIG-GEL-003&sede=LIMA', { token: t['ejecutivo.lima'] })).body['HIG-GEL-003'];
    return { ok: d.disponible === p.disponible, detalle: `tienda ${d.disponible} · pedidos ${p.fisico} − ${p.reservado} = ${p.disponible}` };
  });
  await paso(['RF4.6', 'RF4.7', 'RF4.8'], 'Carrito: cantidad 0 y mayor a la disponible rechazadas; agregar, modificar, quitar y resumen con IGV', async () => {
    const h = { token: t['cliente-7'] };
    const url = '/api/tienda/clientes/7/carrito/items/HIG-GUA-050?sede=AREQUIPA';
    const x0 = await api('PUT', url, { ...h, cuerpo: { cantidad: 0 } });
    const x9 = await api('PUT', url, { ...h, cuerpo: { cantidad: 99999 } });
    const a = await api('PUT', url, { ...h, cuerpo: { cantidad: 1 } });
    const m = await api('PUT', url, { ...h, cuerpo: { cantidad: 2 } });
    const r = (await api('GET', '/api/tienda/clientes/7/carrito/resumen?sede=AREQUIPA', h)).body;
    const linea = r.items.find((i) => i.sku === 'HIG-GUA-050');
    const q = await api('DELETE', url, h);
    const despues = (await api('GET', '/api/tienda/clientes/7/carrito?sede=AREQUIPA', h)).body;
    return { ok: x0.status === 400 && x9.status === 409 && a.status === 200 && m.status === 200 && linea?.cantidad === 2 && Number(r.igv) > 0 && Number(r.total) > 0
      && [200, 204].includes(q.status) && !despues.items.some((i) => i.sku === 'HIG-GUA-050'),
      detalle: `0 ${c4(x0)}; 99999 ${c4(x9)}; agregar ${c4(a)}; modificar a 2 ${c4(m)}; resumen subtotal S/ ${r.subtotalSinIgv} + IGV S/ ${r.igv} = S/ ${r.total}; quitar ${c4(q)}` };
  });

  await paso(['ESC-ECO-11'], 'Retirar un producto desde el back-office: la tienda deja de mostrarlo en ≤ 5 min (caché de 60 s)', async () => {
    // Se usa un lote FICTICIO de laboratorio (LAB-*), nunca un producto de la historia, y se vuelve a publicar al final.
    const lab = await una(`SELECT sku FROM ecommerce.producto_publicado WHERE sku LIKE 'LAB-%' AND habilitado ORDER BY sku DESC LIMIT 1`);
    if (!lab) return { ok: false, detalle: 'No hay lotes LAB-* publicados (ejecute antes la carrera)' };
    const visible = async () => (await api('GET', `/api/tienda/catalogo?sede=LIMA&q=${encodeURIComponent(lab.sku)}&tamano=5`)).body.items.some((p) => p.sku === lab.sku);
    const antes = await visible();
    const t0 = Date.now();
    const r = await api('PUT', `/api/ecommerce/productos/${lab.sku}/publicacion`, { token: t['gerente.comercial'], cuerpo: { habilitado: false } });
    const oculto = await esperarHasta(async () => !(await visible()), { timeoutMs: 300000, intervaloMs: 1000 });
    const segundos = ((Date.now() - t0) / 1000).toFixed(1);
    const vuelta = await api('PUT', `/api/ecommerce/productos/${lab.sku}/publicacion`, { token: t['gerente.comercial'], cuerpo: { habilitado: true } });
    return { ok: antes && r.status === 200 && !!oculto && vuelta.status === 200,
      detalle: `${lab.sku}: visible antes ${antes}; retirado por gerente.comercial ${c4(r)}; fuera del catálogo en ${segundos} s; republicado ${c4(vuelta)}` };
  });

  // ------------------------------------------------------------------ M5 · Notificaciones y dashboard
  await paso(['RF5.2', 'RF5.3', 'RF5.5'], 'Notificaciones de incidencia y de respuesta entregadas, con bitácora de envío', async () => {
    const ped = await una(`SELECT id FROM pedidos.pedido WHERE cliente_id = 2 AND estado IN ('CONFIRMADO','EN_PREPARACION','ENTREGADO') ORDER BY id DESC LIMIT 1`);
    const inc = (await api('POST', '/api/atencion/casos', { token: t['atencion.lima'], cuerpo: { tipoCaso: 'INCIDENCIA', clienteId: 2, pedidoId: Number(ped.id), motivoCodigo: 'RETRASO_TRANSPORTE',
      descripcion: `Entrega demorada (recorrido ${ejecucion})`, prioridad: 'MEDIA', canal: 'TELEFONO' } })).body;
    const asg = (await api('POST', `/api/atencion/casos/${inc.id}/asignar`, { token: t['atencion.lima'], cuerpo: { responsable: 'atencion.lima', version: inc.version } })).body;
    await api('POST', `/api/atencion/casos/${inc.id}/respuestas`, { token: t['atencion.lima'], cuerpo: { descripcion: 'El transportista entregará hoy antes de las 18:00.', version: asg.version } });
    const listo = await esperarHasta(async () => {
      const n = (await api('GET', `/api/notificaciones?referencia=${inc.codigoCaso}`, { token: t['atencion.lima'] })).body.items;
      const tipos = (tipo) => n.filter((x) => x.tipo === tipo && x.estado === 'ENTREGADA');
      return tipos('CasoRegistrado').length && tipos('RespuestaRegistrada').length ? n : null;
    }, { timeoutMs: 30000, intervaloMs: 1000 });
    const n = listo?.valor || [];
    const det = n[0] ? (await api('GET', `/api/notificaciones/${n[0].id}`, { token: t['atencion.lima'] })).body : null;
    return { ok: !!listo && det?.bitacora?.length >= 1, detalle: `${inc.codigoCaso}: ${n.map((x) => `${x.tipo}=${x.estado}`).join(', ') || 'sin entregas en 30 s'}; bitácora ${det?.bitacora?.length ?? 0} intento(s) por ${det?.proveedor ?? '—'}` };
  });
  await paso(['RF5.4'], 'Campaña promocional a un segmento: solo clientes con consentimiento', async () => {
    const s = (await api('GET', '/api/crm/segmentos', { token: t['gerente.comercial'] })).body.find((x) => x.codigo === 'SEDE_AREQUIPA');
    const hasta = new Date(Date.now() + 7 * 864e5).toISOString().slice(0, 10);
    const a = await api('POST', '/api/notificaciones/campanas', { token: t['gerente.comercial'], cuerpo: { nombre: `Campaña recorrido ${ejecucion}`, segmentoId: s.id,
      asunto: 'Promoción ficticia de verano', mensaje: 'Descuento ficticio en desinfectantes (demo).', vigenteHasta: hasta } });
    return { ok: a.status === 200 && a.body.encoladas + a.body.omitidasSinConsentimientoOInactivas >= 1,
      detalle: `${c4(a)}: ${a.body?.encoladas} encoladas, ${a.body?.omitidasSinConsentimientoOInactivas} omitidas (sin consentimiento o inactivas)` };
  });
  const periodo = 'desde=2026-01-01&hasta=2026-12-31';
  await paso(['RF5.6'], 'Dashboard general con indicadores base', async () => {
    const d = (await api('GET', `/api/dashboard/metricas?${periodo}`, { token: t['gerente.general'] })).body;
    return { ok: d.indicadores?.length >= 10 && d.indicadores.every((i) => !i.error), detalle: `${d.indicadores?.length} indicadores en ${d.duracionMs} ms` };
  });
  await paso(['RF5.7'], 'Ventas: registros de origen y conciliación con Pedidos (M2)', async () => {
    const r = (await api('GET', `/api/dashboard/indicadores/VENTAS_TOTAL/registros?${periodo}`, { token: t['gerente.general'] })).body;
    const c = (await api('GET', `/api/dashboard/indicadores/VENTAS_TOTAL/conciliacion?${periodo}`, { token: t['gerente.general'] })).body;
    return { ok: r.cantidad > 0 && c.coincide === true, detalle: `${r.cantidad} registros; fuente ${c.pedidosEnFuente} pedidos S/ ${c.montoEnFuente} · dashboard ${c.pedidosEnDashboard} S/ ${c.montoEnDashboard}; coincide ${c.coincide}` };
  });
  await paso(['RF5.8'], 'Clientes: indicador de clientes nuevos con registros de origen', async () => {
    const r = (await api('GET', `/api/dashboard/indicadores/CLIENTES_NUEVOS/registros?${periodo}`, { token: t['gerente.general'] })).body;
    return { ok: r.cantidad > 0, detalle: `${r.cantidad} registros desde ${r.fuente}` };
  });
  await paso(['RF5.9'], 'Pedidos por estado conciliados con el estado vigente en Pedidos', async () => {
    const c = (await api('GET', `/api/dashboard/indicadores/PEDIDOS_POR_ESTADO/conciliacion?${periodo}`, { token: t['gerente.general'] })).body;
    return { ok: c.coincide === true, detalle: `coincide ${c.coincide}; fuente ${JSON.stringify(c.porEstadoEnFuente).slice(0, 160)}` };
  });
  await paso(['RF5.10'], 'Reclamos abiertos (registros) y casos por tipo conciliados con Atención (M3)', async () => {
    const r = (await api('GET', `/api/dashboard/indicadores/RECLAMOS_ABIERTOS/registros?${periodo}`, { token: t['gerente.general'] })).body;
    const c = (await api('GET', `/api/dashboard/indicadores/CASOS_POR_TIPO/conciliacion?${periodo}`, { token: t['gerente.general'] })).body;
    return { ok: r.cantidad >= 1 && c.coincide === true, detalle: `${r.cantidad} reclamos abiertos; casos por tipo coincide ${c.coincide}` };
  });

  const porRequisito = {};
  for (const p of pasos) for (const rf of p.rf) porRequisito[rf] = { cumple: p.cumple && (porRequisito[rf]?.cumple ?? true), observado: p.observado };
  const cumplen = pasos.filter((p) => p.cumple).length;
  const evidencia = {
    escenario: 'recorrido-funcional', titulo: 'Recorrido funcional de los 5 módulos contra la API real', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: Object.keys(porRequisito).filter((k) => porRequisito[k].cumple),
    objetivo: 'Ejercitar los requisitos funcionales con las cuentas de cada rol y registrar lo esperado y lo observado en cada paso.',
    pasos, porRequisito,
    observado: pasos.map((p) => `${p.cumple ? '✔' : '✘'} ${p.rf.join(', ')} · ${p.descripcion}: ${p.observado}`),
    conclusion: { cumple: cumplen === pasos.length, resumen: `${cumplen}/${pasos.length} pasos correctos` },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}
