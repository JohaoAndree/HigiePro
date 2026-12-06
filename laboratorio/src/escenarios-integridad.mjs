// Escenarios de integridad y confiabilidad transaccional: ESCC-09, ESCC-10, ESCC-06, ESCC-07 y ESCC-14.
import { api, apiInterna, token, exigir, conBarrera, nuevoAgente, esperarHasta, resumenSolicitud, solicitar } from './http.mjs';
import { consultar, una, filas, probarSoloAdicion } from './bd.mjs';
import { guardar, idEjecucion } from './evidencias.mjs';
import { crearSkuLaboratorio, crearClientePrueba, configuracionActual, relojFactor, limpiarCarritoLaboratorio, PASARELA } from './preparacion.mjs';

// ======================================================================== ESCC-08 y ESCC-18 · Atención validada contra Pedidos y CRM
export async function atencionYCrm() {
  const ejecucion = idEjecucion('A');
  const configuracion = await configuracionActual();
  const [tEje, tAte, tSup] = [await token('ejecutivo.lima'), await token('atencion.lima'), await token('supervisor.postventa')];
  const pasos = [];
  // 1) Pedido confirmado del Colegio Horizonte (cliente 2) → aparece en la ficha del CRM por eventos (ESC-CRM-07, ≤ 5 s).
  const ped = exigir(await api('POST', '/api/pedidos', { token: tEje, cuerpo: { clienteId: 2, sede: 'LIMA', canal: 'B2B', observacion: `Atención y CRM ${ejecucion}`,
    lineas: [{ sku: 'HIG-PAP-013', cantidad: 1 }] } }), 'Registrar pedido');
  exigir(await api('POST', `/api/pedidos/${ped.id}/confirmar`, { token: tEje, cuerpo: { version: ped.version } }), 'Confirmar pedido');
  const enCrm = await esperarHasta(async () => una(`SELECT p.estado, p.asociado_en, p.actualizado_en, p.evento_creado_en,
      round(extract(epoch FROM (p.actualizado_en - p.evento_creado_en)) * 1000) AS ms_evento_a_crm
      FROM crm.pedido_cliente p JOIN pedidos.outbox_evento e ON e.id = p.ultimo_evento_id
      WHERE p.pedido_id = $1 AND p.estado = 'CONFIRMADO' AND e.tipo_evento = 'PedidoConfirmado'`, [ped.id]), { timeoutMs: 20000, intervaloMs: 200 });
  pasos.push(`Pedido ${ped.codigo} confirmado; en el CRM como CONFIRMADO ${enCrm ? `${enCrm.valor.ms_evento_a_crm} ms después del evento` : 'NO llegó en 20 s'}`);
  // 2) Incidencia con el pedido de OTRO cliente (Hotel Sillar, cliente 3) → rechazo.
  const ajena = await api('POST', '/api/atencion/casos', { token: tAte, cuerpo: { tipoCaso: 'INCIDENCIA', clienteId: 3, pedidoId: ped.id, motivoCodigo: 'ENVASE_DANADO',
    descripcion: `Prueba ${ejecucion}: pedido que no pertenece al cliente`, prioridad: 'MEDIA', canal: 'TELEFONO' } });
  pasos.push(`Incidencia de Hotel Sillar con ${ped.codigo} (del Colegio) → HTTP ${ajena.status} ${ajena.body?.codigo || ''}`);
  // 3) Incidencia correcta del Colegio con su pedido.
  const caso = exigir(await api('POST', '/api/atencion/casos', { token: tAte, cuerpo: { tipoCaso: 'INCIDENCIA', clienteId: 2, pedidoId: ped.id, motivoCodigo: 'ENVASE_DANADO',
    descripcion: `Prueba ${ejecucion}: un paquete llegó con el envase dañado`, prioridad: 'ALTA', canal: 'TELEFONO' } }), 'Registrar incidencia');
  pasos.push(`Incidencia ${caso.codigoCaso} registrada para el Colegio (REGISTRADO)`);
  // 4) Cierre SIN respuesta → bloqueado (ESC-ATC-06).
  const sinRespuesta = await api('POST', `/api/atencion/casos/${caso.id}/cerrar`, { token: tSup, cuerpo: { resultado: 'Cierre sin respuesta (debe rechazarse)', version: caso.version } });
  pasos.push(`Cierre sin respuesta por supervisor.postventa → HTTP ${sinRespuesta.status} ${sinRespuesta.body?.codigo || ''}`);
  // 5) Asignación, respuesta y cierre correcto.
  const asignado = exigir(await api('POST', `/api/atencion/casos/${caso.id}/asignar`, { token: tAte, cuerpo: { responsable: 'atencion.lima', version: caso.version } }), 'Asignar');
  const respondido = exigir(await api('POST', `/api/atencion/casos/${caso.id}/respuestas`, { token: tAte, cuerpo: { descripcion: 'Se repone el paquete en el próximo despacho sin costo.', version: asignado.version } }), 'Responder');
  const cerrado = exigir(await api('POST', `/api/atencion/casos/${caso.id}/cerrar`, { token: tSup, cuerpo: { resultado: 'Reposición acordada con el cliente', version: respondido.version } }), 'Cerrar');
  pasos.push(`Asignado → respuesta registrada → cerrado: ${cerrado.estado}`);
  const historial = await consultar(`SELECT estado_anterior, estado_nuevo, usuario, canal, observacion, fecha_hora FROM atencion.bitacora_reclamo WHERE caso_id = $1 ORDER BY fecha_hora, id`, [caso.id]);
  const casoCrm = await esperarHasta(async () => una(`SELECT estado, pedido_codigo, actualizado_en FROM crm.caso_cliente WHERE caso_id = $1 AND estado = 'CERRADO'`, [caso.id]), { timeoutMs: 20000, intervaloMs: 300 });
  const notificaciones = await consultar(`SELECT tipo, estado, proveedor, destinatario FROM notificaciones.notificacion WHERE referencia = $1 ORDER BY id`, [caso.codigoCaso]);
  const checks = {
    pedidoEnCrmMenorA5s: !!enCrm && Number(enCrm.valor.ms_evento_a_crm) <= 5000,
    incidenciaConPedidoAjenoRechazada: ajena.status === 409 && ajena.body?.codigo === 'PEDIDO_DE_OTRO_CLIENTE',
    cierreSinRespuestaBloqueado: sinRespuesta.status === 409 && sinRespuesta.body?.codigo === 'SIN_RESPUESTA',
    cierreConRespuestaPermitido: cerrado.estado === 'CERRADO',
    historialCompleto: historial.filas.length >= 3 && historial.filas.every((h) => h.usuario && h.fecha_hora),
    casoVisibleEnFichaCrm: !!casoCrm,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'atencion-y-crm', titulo: 'Atención validada contra Pedidos y reflejada en el CRM (incidencia, cierre con respuesta)', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-08', 'ESCC-18', 'ESC-ATC-06', 'ESC-ATC-07', 'ESC-CRM-07', 'RF1.4', 'RF3.3', 'RF3.5', 'RF3.6', 'RF3.7', 'RF3.8', 'RF3.10'],
    objetivo: 'Comprobar que Atención valida el pedido contra su cliente, que un caso no se cierra sin respuesta y que pedidos y casos llegan a la ficha del CRM por eventos.',
    pasos, verificaciones: [{ titulo: 'Historial de estados del caso (solo adición)', ...historial }, { titulo: 'Notificaciones con la referencia del caso', ...notificaciones }],
    criterios: checks,
    esperado: ['Pedido confirmado visible en el CRM ≤ 5 s', 'Incidencia con pedido de otro cliente → 409 PEDIDO_DE_OTRO_CLIENTE', 'Cierre sin respuesta → 409 SIN_RESPUESTA', 'Cierre con respuesta → CERRADO con historial completo'],
    observado: pasos.concat([`Caso en la ficha del CRM: ${casoCrm ? 'CERRADO' : 'no llegó'}`, `Notificaciones del caso: ${notificaciones.filas.map((n) => `${n.tipo}=${n.estado}`).join(', ') || 'ninguna'}`]),
    enlaces: { pedido: `/pedidos/${ped.id}`, caso: `/atencion/${caso.id}`, fichaCliente: '/clientes/2?pestana=casos' },
    conclusion: { cumple, resumen: `${caso.codigoCaso}: ajeno ${ajena.status}, sin respuesta ${sinRespuesta.status}, cerrado ${cerrado.estado}; CRM ${enCrm ? enCrm.valor.ms_evento_a_crm + ' ms' : '—'}` },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

/** Microsegundos → texto en milisegundos con coma decimal (p. ej. 246.6 µs → "0,247 ms"). */
const ms = (micros) => (micros == null ? 'n/d' : `${(micros / 1000).toFixed(3).replace('.', ',')} ms`);

async function esperarPropagacion(pedidoId) {
  return esperarHasta(async () => {
    const f = await una(`SELECT
        (SELECT count(*) FROM pedidos.outbox_evento WHERE agregado_id = $1 AND tipo_evento = 'PedidoConfirmado' AND estado = 'PROCESADO')::int AS publicados,
        (SELECT estado FROM crm.pedido_cliente WHERE pedido_id = $2) AS estado_crm,
        (SELECT n.estado FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id WHERE e.agregado_id = $1 AND e.tipo_evento = 'PedidoConfirmado' LIMIT 1) AS notificacion`,
    [String(pedidoId), Number(pedidoId)]);
    return f.publicados > 0 && f.estado_crm === 'CONFIRMADO' && f.notificacion === 'ENTREGADA' ? f : null;
  }, { timeoutMs: 20000, intervaloMs: 400 });
}

// ======================================================================== ESCC-09 · escena principal
export async function carrera({ lineaExtraSinStock = false } = {}) {
  const ejecucion = idEjecucion('R');
  const configuracion = await configuracionActual();
  const factor = await relojFactor();
  const prep = await crearSkuLaboratorio({ ejecucion, fisico: 5 });
  const sku = prep.sku;
  let skuExtra = null;
  const preparacion = [...prep.acciones];
  if (lineaExtraSinStock) {
    const extra = await crearSkuLaboratorio({ ejecucion, sufijo: '-X', fisico: 0, precio: 85, nombre: 'Desinfectante amonio (lote agotado)' });
    skuExtra = extra.sku;
    preparacion.push(...extra.acciones);
  }
  const skus = [sku, skuExtra].filter(Boolean);
  const estadoInicial = await consultar(`SELECT sku, sede, fisico, reservado, fisico - reservado AS disponible, fuente, sincronizado_en
      FROM pedidos.stock_producto WHERE sku = ANY($1) AND sede = 'LIMA' ORDER BY sku`, [skus]);
  const reservasIniciales = await consultar(`SELECT count(*)::int AS reservas_activas FROM pedidos.reserva_stock WHERE sku = ANY($1) AND estado = 'ACTIVA'`, [skus]);

  // Canal B2B: el ejecutivo registra el pedido de la Clínica Vida Plena (cliente 1). Queda PENDIENTE (sin reserva).
  const tEje = await token('ejecutivo.lima');
  const lineas = [{ sku, cantidad: 4 }];
  if (skuExtra) lineas.push({ sku: skuExtra, cantidad: 1 });
  const pedB2b = exigir(await api('POST', '/api/pedidos', { token: tEje, cuerpo: { clienteId: 1, sede: 'LIMA', canal: 'B2B',
    observacion: `Escena de concurrencia ${ejecucion}`, lineas } }), 'Registrar pedido B2B');
  preparacion.push(`B2B: ejecutivo.lima registra ${pedB2b.codigo} (PENDIENTE) para ${pedB2b.clienteNombre}: ${lineas.map((l) => l.cantidad + ' × ' + l.sku).join(' + ')}`);

  // Canal B2C: Lucía Ramos (cliente 6) agrega 4 unidades al carrito y revisa el resumen revalidado.
  const tCli = await token('cliente-6');
  const retirados = await limpiarCarritoLaboratorio(tCli, 6);
  if (retirados.length) preparacion.push(`B2C: se retiran del carrito de cliente-6 los SKU de ejecuciones anteriores (${retirados.join(', ')})`);
  exigir(await api('PUT', `/api/tienda/clientes/6/carrito/items/${sku}?sede=LIMA`, { token: tCli, cuerpo: { cantidad: 4 } }), 'Agregar al carrito');
  const resumen = exigir(await api('GET', '/api/tienda/clientes/6/carrito/resumen?sede=LIMA', { token: tCli }), 'Resumen del carrito');
  const items = resumen.items.filter((i) => i.sku === sku).map((i) => ({ sku: i.sku, cantidad: i.cantidad, precioAceptado: i.precioVigente }));
  const clave = `lab-${ejecucion}-b2c`;
  preparacion.push(`B2C: cliente-6 (Lucía Ramos Quispe) tiene 4 × ${sku} en el carrito a S/ ${items[0]?.precioAceptado}; clave de operación ${clave}`);

  // Conexiones TLS precalentadas por canal para que la barrera mida concurrencia real y no el handshake.
  const agB2b = nuevoAgente();
  const agB2c = nuevoAgente();
  await Promise.all([api('GET', '/api/info', { agente: agB2b }), api('GET', '/api/info', { agente: agB2c })]);
  const corrida = await conBarrera([
    { nombre: 'B2B · ejecutivo.lima confirma el pedido (4 u.)', preparar: async () => () => api('POST', `/api/pedidos/${pedB2b.id}/confirmar`,
        { token: tEje, agente: agB2b, cuerpo: { version: pedB2b.version }, cabeceras: { 'X-Solicitud-Id': `${ejecucion}-B2B` } }) },
    { nombre: 'B2C · cliente-6 genera el pedido web (4 u.)', preparar: async () => () => api('POST', '/api/tienda/checkout',
        { token: tCli, agente: agB2c, cuerpo: { items, sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': clave, 'X-Solicitud-Id': `${ejecucion}-B2C` } }) },
  ]);
  const [rB2b, rB2c] = corrida.resultados;
  const okB2b = rB2b.status === 200;
  const okB2c = rB2c.status === 200;
  let ganador = null;
  let pago = null;
  if (okB2b && !okB2c) ganador = { canal: 'B2B', pedidoId: pedB2b.id, codigo: rB2b.body?.pedido?.codigo, clienteId: 1 };
  if (okB2c && !okB2b) {
    ganador = { canal: 'ECOMMERCE', pedidoId: rB2c.body.pedido.id, codigo: rB2c.body.pedido.codigo, clienteId: 6 };
    // El pedido web queda PENDIENTE_PAGO; la pasarela FICTICIA aprueba y su callback lo confirma (RES-03).
    const dec = await solicitar('POST', `${PASARELA}/pasarela/api/pagos/${rB2c.body.pago.referencia}/decidir`, { cuerpo: { resultado: 'APROBADO' } });
    pago = { referencia: rB2c.body.pago.referencia, decision: dec.body?.pago?.resultado, callback: dec.body?.callback };
  }
  const propagacion = ganador ? await esperarPropagacion(ganador.pedidoId) : null;

  // ------------------------------------------------ verificación en PostgreSQL
  const v = [];
  const stockFinal = await consultar(`SELECT sku, fisico, reservado, fisico - reservado AS disponible,
        (SELECT coalesce(sum(r.cantidad),0) FROM pedidos.reserva_stock r WHERE r.sku = s.sku AND r.sede = s.sede AND r.estado = 'ACTIVA')::int AS suma_reservas_activas,
        reservado <= fisico AS sin_sobreventa
      FROM pedidos.stock_producto s WHERE sku = ANY($1) AND sede = 'LIMA' ORDER BY sku`, [skus]);
  v.push({ titulo: 'Stock físico, reservado y disponible tras la carrera', ...stockFinal });
  const pedidosSku = await consultar(`SELECT p.id, p.codigo, p.canal, p.cliente_nombre, p.estado, d.sku, d.cantidad,
        (SELECT count(*) FROM pedidos.reserva_stock r WHERE r.pedido_id = p.id AND r.estado = 'ACTIVA')::int AS reservas_activas
      FROM pedidos.pedido p JOIN pedidos.detalle_pedido d ON d.pedido_id = p.id WHERE d.sku = ANY($1) ORDER BY p.id, d.sku`, [skus]);
  v.push({ titulo: 'Pedidos que contienen los SKU de esta ejecución', ...pedidosSku });
  const rechazos = await consultar(`SELECT id, operacion, canal, cliente_id, pedido_id, usuario, motivo, instancia, creado_en
      FROM pedidos.intento_rechazado WHERE detalle::text LIKE '%' || $1 || '%' ORDER BY id`, [sku]);
  v.push({ titulo: 'Operaciones rechazadas registradas', ...rechazos });
  let historial = null;
  let eventos = null;
  let crm = null;
  let notif = null;
  if (ganador) {
    historial = await consultar(`SELECT estado_anterior, estado_nuevo, usuario, canal, motivo, instancia, fecha_hora FROM pedidos.historial_estado_pedido WHERE pedido_id = $1 ORDER BY fecha_hora, id`, [ganador.pedidoId]);
    eventos = await consultar(`SELECT id, tipo_evento, estado, creado_en, publicado_en FROM pedidos.outbox_evento WHERE agregado_id = $1::text ORDER BY creado_en`, [String(ganador.pedidoId)]);
    crm = await consultar(`SELECT cliente_id, codigo_pedido, estado, asociado_en, actualizado_en, round(extract(epoch FROM (actualizado_en - evento_creado_en))*1000) AS ms_evento_a_crm
        FROM crm.pedido_cliente WHERE pedido_id = $1`, [ganador.pedidoId]);
    notif = await consultar(`SELECT n.id, n.estado, n.destinatario, n.proveedor, n.intentos, n.encolada_en, n.entregada_en,
        round(extract(epoch FROM (n.encolada_en - n.evento_creado_en))*1000) AS ms_evento_a_cola
        FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id WHERE e.agregado_id = $1::text ORDER BY n.id`, [String(ganador.pedidoId)]);
    v.push({ titulo: 'Historial de estados del pedido ganador', ...historial }, { titulo: 'Eventos de la bandeja de salida', ...eventos },
      { titulo: 'Proyección en el CRM (ficha del cliente)', ...crm }, { titulo: 'Notificación generada', ...notif });
  }

  // ------------------------------------------------ criterios
  const fila = stockFinal.filas.find((f) => f.sku === sku);
  const filaX = skuExtra ? stockFinal.filas.find((f) => f.sku === skuExtra) : null;
  const confirmados = pedidosSku.filas.filter((p) => p.sku === sku && ['CONFIRMADO', 'PENDIENTE_VERIFICACION'].includes(p.estado));
  const perdedor = okB2b ? rB2c : rB2b;
  const b2bPendienteSinReservas = pedidosSku.filas.filter((p) => p.id === pedB2b.id).every((p) => okB2b || (p.estado === 'PENDIENTE' && p.reservas_activas === 0));
  const checks = {
    unSoloGanador: okB2b !== okB2c,
    rechazoPorInsuficiencia: perdedor.status === 409 && perdedor.body?.codigo === 'STOCK_INSUFICIENTE',
    reservado4: fila?.reservado === 4,
    disponible1: fila?.disponible === 1,
    sinSobreventa: stockFinal.filas.every((f) => f.sin_sobreventa) && fila?.suma_reservas_activas === fila?.reservado,
    unPedidoConfirmado: confirmados.length === 1,
    pedidoB2bConsistente: b2bPendienteSinReservas,
    lineaAgotadaSinReservas: filaX ? filaX.reservado === 0 : true,
  };
  if (lineaExtraSinStock) checks.b2bRechazadoPorLineaSinStock = !okB2b && (rB2b.body?.detalle?.faltantes || []).some((f) => f.sku === skuExtra);
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: lineaExtraSinStock ? 'carrera-linea-sin-stock' : 'carrera-5-unidades',
    titulo: lineaExtraSinStock ? 'Dos canales compiten por 5 unidades — pedido B2B con línea adicional sin stock' : 'Dos canales compiten por 5 unidades',
    ejecucion, configuracion, fecha: new Date().toISOString(), relojFactor: factor,
    escenariosCalidad: ['ESCC-09', 'ESC-PED-06', 'ESC-ECO-06', 'RF2.4', 'RF2.5', 'RF2.7', 'RF4.9'],
    objetivo: 'Un ejecutivo (B2B) y una compradora web (B2C) solicitan 4 unidades cada uno de un SKU con 5 unidades físicas y 0 reservas, al mismo tiempo, por las rutas normales de negocio.',
    estadoInicial: { stock: estadoInicial.filas, reservas: reservasIniciales.filas[0] },
    preparacion,
    barrera: corrida.barrera,
    solicitudes: corrida.resultados.map((r) => ({ participante: r.nombre, ...resumenSolicitud(r), desfaseSalidaMicros: r.desfaseSalidaMicros,
      recibidoEnServidorMicros: r.recibidoEnMicros, respuesta: r.body })),
    pago,
    propagacion: propagacion ? { msHastaCrmYNotificacion: propagacion.ms, ...propagacion.valor } : null,
    esperado: ['1 pedido confirmado y 1 operación rechazada por disponibilidad insuficiente', '4 unidades reservadas y 1 disponible', '0 sobreventas (reservado ≤ físico; reservas activas = reservado)',
      ...(lineaExtraSinStock ? ['El pedido B2B se rechaza completo: ninguna de sus líneas queda reservada'] : [])],
    observado: [
      `Ganador: ${ganador ? `${ganador.canal} (${ganador.codigo})` : 'ninguno'}; perdedor: HTTP ${perdedor.status} ${perdedor.body?.codigo || ''}`,
      `Stock final ${sku}: físico ${fila?.fisico}, reservado ${fila?.reservado}, disponible ${fila?.disponible}, reservas activas ${fila?.suma_reservas_activas}`,
      ...(filaX ? [`Stock final ${skuExtra}: físico ${filaX.fisico}, reservado ${filaX.reservado}`] : []),
      `Barrera común: las solicitudes salieron con ${ms(corrida.barrera.dispersionSalidaMicros)} de diferencia y llegaron al servidor con ${ms(corrida.barrera.dispersionRecepcionServidorMicros)} de diferencia`,
      `Instancias que atendieron: B2B ${rB2b.instancia}, B2C ${rB2c.instancia}`,
    ],
    verificaciones: v,
    criterios: checks,
    enlaces: { pedidoGanador: ganador ? `/pedidos/${ganador.pedidoId}` : null, pedidoB2b: `/pedidos/${pedB2b.id}`,
      fichaCliente: `/clientes/${ganador ? ganador.clienteId : 1}?pestana=pedidos`,
      fichaClienteB2b: '/clientes/1?pestana=pedidos', fichaClienteB2c: '/clientes/6?pestana=pedidos' },
    conclusion: { cumple, resumen: `${ganador ? ganador.canal + ' ganó' : 'sin ganador'}; reservado ${fila?.reservado}/5; disponible ${fila?.disponible}`,
      detalle: cumple ? 'La base de datos arbitró la competencia con la actualización condicional: una sola reserva de 4 unidades, el otro canal recibió un rechazo explícito y no hubo sobreventa.'
        : 'Al menos un criterio no se cumplió; revise "criterios" y las consultas de verificación.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-10 · idempotencia
export async function idempotencia() {
  const ejecucion = idEjecucion('I');
  const configuracion = await configuracionActual();
  const { sku, acciones } = await crearSkuLaboratorio({ ejecucion, fisico: 30 });
  const tCli = await token('cliente-8');
  const items = [{ sku, cantidad: 2, precioAceptado: 48 }];
  const pasos = [];
  // 1) Reintento secuencial con la misma clave (doble clic tardío o recarga).
  const k1 = `lab-${ejecucion}-k1`;
  const a = await apiInterna('POST', '/api/tienda/checkout', { token: tCli, cuerpo: { items, sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': k1 } });
  const b = await apiInterna('POST', '/api/tienda/checkout', { token: tCli, cuerpo: { items, sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': k1 } });
  pasos.push({ paso: 'Misma compra enviada dos veces (secuencial)', solicitudes: [a, b].map((r) => ({ ...resumenSolicitud(r), pedido: r.body?.pedido?.codigo, repetido: r.body?.repetido })) });
  // 2) Cinco envíos simultáneos con la misma clave (barrera).
  const k2 = `lab-${ejecucion}-k2`;
  const paralelo = await conBarrera([1, 2, 3, 4, 5].map((n) => ({ nombre: `envío ${n}`, preparar: async () => {
    const ag = nuevoAgente();
    await apiInterna('GET', '/api/info', { agente: ag });
    return () => apiInterna('POST', '/api/tienda/checkout', { token: tCli, agente: ag, cuerpo: { items, sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': k2 } });
  } })));
  pasos.push({ paso: '5 envíos simultáneos con la misma clave', barrera: paralelo.barrera,
    solicitudes: paralelo.resultados.map((r) => ({ ...resumenSolicitud(r), pedido: r.body?.pedido?.codigo, repetido: r.body?.repetido })) });
  // 3) Clave repetida con contenido incompatible.
  const c = await apiInterna('POST', '/api/tienda/checkout', { token: tCli, cuerpo: { items: [{ sku, cantidad: 3, precioAceptado: 48 }], sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': k2 } });
  pasos.push({ paso: 'Clave repetida con contenido distinto (3 unidades)', solicitudes: [{ ...resumenSolicitud(c), mensaje: c.body?.mensaje }] });
  // 4) Callbacks repetidos de la pasarela ficticia para el pedido de k1.
  const ref = a.body?.pago?.referencia;
  const decision = await solicitar('POST', `${PASARELA}/pasarela/api/pagos/${ref}/decidir`, { cuerpo: { resultado: 'APROBADO' } });
  const repetidos = [];
  for (let i = 0; i < 3; i++) repetidos.push(await solicitar('POST', `${PASARELA}/pasarela/api/pagos/${ref}/reenviar-callback`));
  pasos.push({ paso: 'Pago aprobado y su callback reenviado 3 veces', callbacks: [decision.body?.callback, ...repetidos.map((r) => r.body?.callback)] });
  // 5) Doble clic en "Confirmar" del back-office: 3 confirmaciones simultáneas del mismo pedido B2B.
  const tEje = await token('ejecutivo.lima');
  const ped = exigir(await api('POST', '/api/pedidos', { token: tEje, cuerpo: { clienteId: 2, sede: 'LIMA', lineas: [{ sku, cantidad: 3 }] } }), 'Pedido B2B');
  const conf = await conBarrera([1, 2, 3].map((n) => ({ nombre: `clic ${n}`, preparar: async () => {
    const ag = nuevoAgente();
    await api('GET', '/api/info', { agente: ag });
    return () => api('POST', `/api/pedidos/${ped.id}/confirmar`, { token: tEje, agente: ag, cuerpo: {} });
  } })));
  pasos.push({ paso: 'Triple clic simultáneo en Confirmar (B2B)', barrera: conf.barrera, solicitudes: conf.resultados.map((r) => ({ ...resumenSolicitud(r), resultado: r.body?.resultado })) });

  const ver = [];
  const pedidosClave = await consultar(`SELECT k.clave, k.usos, p.id, p.codigo, p.estado, p.total,
      (SELECT count(*) FROM pedidos.reserva_stock r WHERE r.pedido_id = p.id)::int AS reservas
      FROM pedidos.clave_operacion k JOIN pedidos.pedido p ON p.id = k.pedido_id WHERE k.clave = ANY($1) ORDER BY k.clave`, [[k1, k2]]);
  ver.push({ titulo: 'Un pedido por clave de operación y una reserva lógica por línea', ...pedidosClave });
  const pedidosSku = await consultar(`SELECT p.codigo, p.canal, p.estado, d.cantidad FROM pedidos.pedido p JOIN pedidos.detalle_pedido d ON d.pedido_id = p.id WHERE d.sku = $1 ORDER BY p.id`, [sku]);
  ver.push({ titulo: 'Todos los pedidos con el SKU de la ejecución', ...pedidosSku });
  const stock = await consultar(`SELECT fisico, reservado, (SELECT coalesce(sum(cantidad),0) FROM pedidos.reserva_stock r WHERE r.sku = $1 AND r.estado = 'ACTIVA')::int AS suma_reservas FROM pedidos.stock_producto WHERE sku = $1 AND sede = 'LIMA'`, [sku]);
  ver.push({ titulo: 'Stock reservado = suma de reservas activas', ...stock });
  const pagos = await consultar(`SELECT referencia, estado, callbacks_recibidos, callbacks_duplicados FROM integracion.transaccion_pago WHERE referencia = $1`, [ref]);
  ver.push({ titulo: 'Transacción de pago y callbacks', ...pagos });
  const eventos = await consultar(`SELECT tipo_evento, count(*)::int AS cantidad FROM pedidos.outbox_evento WHERE agregado_id = $1::text GROUP BY tipo_evento ORDER BY tipo_evento`, [String(a.body?.pedido?.id)]);
  ver.push({ titulo: 'Eventos del pedido web (un solo PedidoConfirmado)', ...eventos });
  const resConf = await consultar(`SELECT count(*)::int AS reservas, (SELECT estado FROM pedidos.pedido WHERE id = $1) AS estado FROM pedidos.reserva_stock WHERE pedido_id = $1`, [ped.id]);
  ver.push({ titulo: 'Pedido B2B con triple clic', ...resConf });

  const creados = paralelo.resultados.filter((r) => r.status === 200 && r.body?.repetido === false).length;
  const mismos = new Set(paralelo.resultados.filter((r) => r.status === 200).map((r) => r.body?.pedido?.id));
  const checks = {
    secuencialMismoPedido: a.status === 200 && b.status === 200 && b.body?.repetido === true && a.body?.pedido?.id === b.body?.pedido?.id,
    paraleloUnSoloPedido: creados === 1 && mismos.size === 1 && paralelo.resultados.every((r) => r.status === 200),
    contenidoIncompatibleRechazado: c.status === 409 && c.body?.codigo === 'IDEMPOTENCIA_CONFLICTO',
    unaReservaPorPedido: pedidosClave.filas.every((f) => f.reservas === 1) && pedidosClave.filas.length === 2,
    sinReservasRedundantes: stock.filas[0]?.reservado === stock.filas[0]?.suma_reservas,
    callbacksSinDuplicar: (eventos.filas.find((e) => e.tipo_evento === 'PedidoConfirmado')?.cantidad || 0) === 1 && pagos.filas[0]?.callbacks_duplicados === 3,
    tripleClicUnaConfirmacion: conf.resultados.filter((r) => r.body?.resultado === 'CONFIRMADO').length === 1 && resConf.filas[0]?.reservas === 1,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'idempotencia', titulo: 'Idempotencia: compras repetidas, en paralelo, clave incompatible, doble clic y callbacks repetidos',
    ejecucion, configuracion, fecha: new Date().toISOString(), escenariosCalidad: ['ESCC-10', 'ESC-PED-08', 'ESC-ECO-08', 'RF4.9', 'RF4.10'],
    entrada: 'Las compras repetidas usan la entrada interna de Nginx (puerto 8443: mismas rutas y réplicas, sin limitación de tasa) para que el resultado mida la idempotencia del backend y no el limitador de /api/tienda/checkout, que se prueba en el escenario limite-solicitudes.',
    objetivo: 'Verificar que la misma compra (misma clave de operación) produce un solo pedido y una sola reserva, también en paralelo, y que una clave reutilizada con otro contenido se rechaza.',
    preparacion: acciones, pasos, verificaciones: ver, criterios: checks,
    esperado: ['1 pedido y 1 reserva lógica por clave', 'Clave repetida con contenido distinto → 409 IDEMPOTENCIA_CONFLICTO', 'Callbacks repetidos sin duplicar pedido, reserva ni evento', 'Doble clic → 1 confirmación y respuestas YA_CONFIRMADO'],
    observado: [`Paralelo: ${creados} creado(s) y ${paralelo.resultados.length - creados} repetido(s) del mismo pedido`, `Incompatible: HTTP ${c.status} ${c.body?.codigo}`,
      `Callbacks: ${pagos.filas[0]?.callbacks_recibidos} recibidos, ${pagos.filas[0]?.callbacks_duplicados} duplicados`,
      `Triple clic: ${conf.resultados.map((r) => r.body?.resultado || r.status).join(', ')}`],
    conclusion: { cumple, resumen: cumple ? 'Sin duplicados' : 'Revisar criterios', detalle: cumple ? 'La restricción UNIQUE(clave) y el bloqueo del pedido serializaron los reintentos: un solo pedido, una reserva por línea y un único evento de confirmación.' : 'Algún criterio no se cumplió.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-06 · edición concurrente
export async function edicionConcurrente() {
  const ejecucion = idEjecucion('E');
  const configuracion = await configuracionActual();
  const cliente = await crearClientePrueba(ejecucion, 'Cliente edición concurrente');
  const t1 = await token('ejecutivo.lima');
  const t2 = await token('ejecutivo2.lima');
  const lectura1 = exigir(await api('GET', `/api/crm/clientes/${cliente.id}`, { token: t1 }), 'Lectura usuario 1');
  const lectura2 = exigir(await api('GET', `/api/crm/clientes/${cliente.id}`, { token: t2 }), 'Lectura usuario 2');
  const base = { razonSocial: lectura1.razonSocial, nombreComercial: lectura1.nombreComercial, correo: lectura1.correo, direccion: lectura1.direccion, ciudad: lectura1.ciudad };
  const g1 = await api('PUT', `/api/crm/clientes/${cliente.id}`, { token: t1, cuerpo: { ...base, telefono: '+51 900 111 111', version: lectura1.version } });
  const g2 = await api('PUT', `/api/crm/clientes/${cliente.id}`, { token: t2, cuerpo: { ...base, telefono: '+51 900 222 222', version: lectura2.version } });
  // Variante simultánea con barrera (misma versión leída por ambos).
  const fresca = exigir(await api('GET', `/api/crm/clientes/${cliente.id}`, { token: t1 }), 'Relectura');
  const sim = await conBarrera([['ejecutivo.lima', t1, '+51 900 333 333'], ['ejecutivo2.lima', t2, '+51 900 444 444']].map(([u, t, tel]) => ({ nombre: u, preparar: async () => {
    const ag = nuevoAgente();
    await api('GET', '/api/info', { agente: ag });
    return () => api('PUT', `/api/crm/clientes/${cliente.id}`, { token: t, agente: ag, cuerpo: { ...base, telefono: tel, version: fresca.version } });
  } })));
  // Caso de atención (ESC-ATC-05) y pedido pendiente (ESC-PED-05).
  const tAt1 = await token('atencion.lima');
  const tAt2 = await token('atencion2.lima');
  const caso = exigir(await api('POST', '/api/atencion/casos', { token: tAt1, cuerpo: { tipoCaso: 'CONSULTA', clienteId: cliente.id, motivoCodigo: 'PRECIOS', descripcion: 'Consulta de prueba de concurrencia', canal: 'TELEFONO' } }), 'Caso');
  const casoSim = await conBarrera([['atencion.lima', tAt1], ['atencion2.lima', tAt2]].map(([u, t]) => ({ nombre: u, preparar: async () => {
    const ag = nuevoAgente();
    await api('GET', '/api/info', { agente: ag });
    return () => api('POST', `/api/atencion/casos/${caso.id}/asignar`, { token: t, agente: ag, cuerpo: { responsable: u, version: caso.version } });
  } })));
  const ped = exigir(await api('POST', '/api/pedidos', { token: t1, cuerpo: { clienteId: cliente.id, sede: 'LIMA', lineas: [{ sku: 'HIG-BOL-030', cantidad: 2 }] } }), 'Pedido');
  const pedSim = await conBarrera([['ejecutivo.lima', t1, 3], ['ejecutivo2.lima', t2, 5]].map(([u, t, q]) => ({ nombre: u, preparar: async () => {
    const ag = nuevoAgente();
    await api('GET', '/api/info', { agente: ag });
    return () => api('PUT', `/api/pedidos/${ped.id}`, { token: t, agente: ag, cuerpo: { version: ped.version, lineas: [{ sku: 'HIG-BOL-030', cantidad: q }] } });
  } })));

  const final = await consultar(`SELECT telefono, version, actualizado_por, actualizado_en FROM crm.cliente WHERE id = $1`, [cliente.id]);
  const hist = await consultar(`SELECT accion, detalle, version_resultante, usuario, fecha_hora FROM crm.historial_cliente WHERE cliente_id = $1 ORDER BY id`, [cliente.id]);
  const casoFinal = await consultar(`SELECT estado, responsable, version FROM atencion.caso_atencion WHERE id = $1`, [caso.id]);
  const pedFinal = await consultar(`SELECT p.version, d.cantidad FROM pedidos.pedido p JOIN pedidos.detalle_pedido d ON d.pedido_id = p.id WHERE p.id = $1`, [ped.id]);
  const unoOkUnConflicto = (rs) => rs.filter((r) => r.status === 200).length === 1 && rs.filter((r) => r.status === 409 && r.body?.codigo === 'CONFLICTO_VERSION').length === 1;
  const ganadorSim = sim.resultados.find((r) => r.status === 200);
  const checks = {
    secuencialPrimeroGuarda: g1.status === 200,
    secuencialSegundoRecibeConflicto: g2.status === 409 && g2.body?.codigo === 'CONFLICTO_VERSION',
    simultaneoClienteUnoYUnConflicto: unoOkUnConflicto(sim.resultados),
    cambioGanadorConservado: final.filas[0]?.telefono === (ganadorSim ? JSON.parse(JSON.stringify(ganadorSim.body?.telefono || '')) : ''),
    simultaneoCasoUnoYUnConflicto: unoOkUnConflicto(casoSim.resultados),
    simultaneoPedidoUnoYUnConflicto: unoOkUnConflicto(pedSim.resultados),
    historialSinSobrescrituras: hist.filas.filter((h) => h.accion === 'ACTUALIZACION').length === 2,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'edicion-concurrente', titulo: 'Control de concurrencia en edición (bloqueo optimista)', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-06', 'ESC-CRM-05', 'ESC-PED-05', 'ESC-ATC-05', 'RF1.2', 'RF2.6', 'RF3.6'],
    objetivo: 'Dos usuarios abren la misma versión; el primero guarda y el segundo recibe un conflicto visible sin sobrescribir el cambio del primero.',
    preparacion: [`Cliente de prueba ${cliente.codigo} (${cliente.razonSocial})`],
    solicitudes: { secuencial: [g1, g2].map((r) => ({ ...resumenSolicitud(r), mensaje: r.body?.mensaje })),
      simultaneoCliente: { barrera: sim.barrera, resultados: sim.resultados.map((r) => ({ participante: r.nombre, ...resumenSolicitud(r) })) },
      simultaneoCaso: { barrera: casoSim.barrera, resultados: casoSim.resultados.map((r) => ({ participante: r.nombre, ...resumenSolicitud(r) })) },
      simultaneoPedido: { barrera: pedSim.barrera, resultados: pedSim.resultados.map((r) => ({ participante: r.nombre, ...resumenSolicitud(r) })) } },
    verificaciones: [{ titulo: 'Estado final del cliente', ...final }, { titulo: 'Auditoría del cliente (solo adición)', ...hist }, { titulo: 'Caso final', ...casoFinal }, { titulo: 'Pedido final', ...pedFinal }],
    criterios: checks,
    esperado: ['El primero guarda (200) y el segundo recibe 409 CONFLICTO_VERSION con quién y cuándo modificó', 'El cambio del primero se conserva', 'Mismo comportamiento para caso y pedido'],
    observado: [`Secuencial: ${g1.status} / ${g2.status} (${g2.body?.codigo})`, `Teléfono final: ${final.filas[0]?.telefono} (versión ${final.filas[0]?.version})`,
      `Simultáneo cliente: ${sim.resultados.map((r) => r.status).join(' / ')}; caso: ${casoSim.resultados.map((r) => r.status).join(' / ')}; pedido: ${pedSim.resultados.map((r) => r.status).join(' / ')}`],
    conclusion: { cumple, resumen: cumple ? '0 sobrescrituras silenciosas' : 'Revisar criterios', detalle: 'La columna version (@Version) detecta la colisión; el segundo usuario recibe 409 con el autor del cambio vigente.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-07 · revalidación en checkout
export async function revalidacionCheckout() {
  const ejecucion = idEjecucion('V');
  const configuracion = await configuracionActual();
  const { sku, acciones } = await crearSkuLaboratorio({ ejecucion, fisico: 10, precio: 48 });
  const tCli = await token('cliente-8');
  const tGer = await token('gerente.comercial');
  const tEje = await token('ejecutivo.lima');
  const pasos = [];
  exigir(await api('PUT', `/api/tienda/clientes/8/carrito/items/${sku}?sede=LIMA`, { token: tCli, cuerpo: { cantidad: 2 } }), 'Agregar 2 al carrito');
  pasos.push('Rosa (cliente-8) agrega 2 unidades a S/ 48.00');
  const precio = exigir(await api('PUT', `/api/integracion/productos/${sku}/precio`, { token: tGer, cuerpo: { precio: 52.5 } }), 'Cambiar precio');
  pasos.push(`Gerencia comercial cambia el precio vigente: S/ ${precio.precioAnterior} → S/ ${precio.precioNuevo}`);
  const res1 = exigir(await api('GET', '/api/tienda/clientes/8/carrito/resumen?sede=LIMA', { token: tCli }), 'Resumen 1');
  const it1 = res1.items.find((i) => i.sku === sku);
  const intento1 = await api('POST', '/api/tienda/checkout', { token: tCli, cuerpo: { items: [{ sku, cantidad: 2, precioAceptado: 48 }], sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': `lab-${ejecucion}-1` } });
  pasos.push(`Checkout con el precio antiguo → HTTP ${intento1.status} ${intento1.body?.codigo}`);
  // Otro canal compromete 9 de las 10 unidades mientras el cliente revisa.
  const ped = exigir(await api('POST', '/api/pedidos', { token: tEje, cuerpo: { clienteId: 4, sede: 'LIMA', lineas: [{ sku, cantidad: 9 }] } }), 'Pedido B2B');
  exigir(await api('POST', `/api/pedidos/${ped.id}/confirmar`, { token: tEje, cuerpo: {} }), 'Confirmar B2B');
  pasos.push(`Canal B2B confirma ${ped.codigo} con 9 unidades (queda 1 disponible)`);
  const res2 = exigir(await api('GET', '/api/tienda/clientes/8/carrito/resumen?sede=LIMA', { token: tCli }), 'Resumen 2');
  const it2 = res2.items.find((i) => i.sku === sku);
  const intento2 = await api('POST', '/api/tienda/checkout', { token: tCli, cuerpo: { items: [{ sku, cantidad: 2, precioAceptado: 52.5 }], sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': `lab-${ejecucion}-2` } });
  pasos.push(`Checkout de 2 unidades con 1 disponible → HTTP ${intento2.status} ${intento2.body?.codigo}`);
  exigir(await api('PUT', `/api/tienda/clientes/8/carrito/items/${sku}?sede=LIMA`, { token: tCli, cuerpo: { cantidad: 1 } }), 'Ajustar a 1');
  const intento3 = await api('POST', '/api/tienda/checkout', { token: tCli, cuerpo: { items: [{ sku, cantidad: 1, precioAceptado: 52.5 }], sede: 'LIMA' }, cabeceras: { 'Idempotency-Key': `lab-${ejecucion}-3` } });
  pasos.push(`Checkout ajustado (1 unidad a S/ 52.50) → HTTP ${intento3.status} ${intento3.body?.pedido?.codigo || ''}`);

  const pedidosWeb = await consultar(`SELECT p.codigo, p.estado, d.cantidad, d.precio_unitario FROM pedidos.pedido p JOIN pedidos.detalle_pedido d ON d.pedido_id = p.id
      WHERE d.sku = $1 AND p.canal = 'ECOMMERCE' ORDER BY p.id`, [sku]);
  const transacciones = await consultar(`SELECT t.referencia, t.monto, t.estado FROM integracion.transaccion_pago t JOIN pedidos.pedido p ON p.id = t.pedido_id
      JOIN pedidos.detalle_pedido d ON d.pedido_id = p.id WHERE d.sku = $1 ORDER BY t.id`, [sku]);
  const revalidaciones = await consultar(`SELECT clave_operacion, resultado, creado_en FROM ecommerce.revalidacion_checkout WHERE clave_operacion LIKE $1 ORDER BY id`, [`lab-${ejecucion}-%`]);
  const checks = {
    resumenMarcaCambioDePrecio: it1?.precioCambio === true && Number(it1?.precioVigente) === 52.5,
    checkoutPrecioAntiguoRechazado: intento1.status === 409 && intento1.body?.codigo === 'PRECIO_CAMBIO',
    resumenMarcaFaltaDeStock: it2?.stockInsuficiente === true && it2?.disponible === 1,
    checkoutSinStockRechazado: intento2.status === 409 && intento2.body?.codigo === 'STOCK_INSUFICIENTE',
    soloUnPedidoWebConPrecioVigente: pedidosWeb.filas.length === 1 && Number(pedidosWeb.filas[0].precio_unitario) === 52.5,
    unaSolaTransaccionDePago: transacciones.filas.length === 1 && Number(transacciones.filas[0].monto) === 52.5,
    cienPorCientoRevalidado: revalidaciones.filas.length === 3,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'revalidacion-checkout', titulo: 'Revalidación de precio y disponibilidad antes del pago', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-07', 'ESC-ECO-05', 'ESC-ECO-09', 'RF4.4', 'RF4.5', 'RF4.7', 'RF4.8'],
    objetivo: 'Cambiar el precio y la disponibilidad después de agregar al carrito y comprobar que el checkout revalida y no genera cobros con condiciones obsoletas.',
    preparacion: acciones, pasos,
    solicitudes: [intento1, intento2, intento3].map((r) => ({ ...resumenSolicitud(r), mensaje: r.body?.mensaje, detalle: r.body?.detalle })),
    resumenes: { trasCambioPrecio: it1, trasCompromisoB2B: it2 },
    verificaciones: [{ titulo: 'Pedidos web generados', ...pedidosWeb }, { titulo: 'Transacciones de pago (sin datos de tarjeta)', ...transacciones }, { titulo: 'Bitácora de revalidaciones', ...revalidaciones }],
    criterios: checks,
    esperado: ['El resumen marca el cambio de precio y la falta de stock', 'Checkout con condiciones obsoletas → 409, sin pedido ni transacción de pago', 'El checkout válido usa el precio vigente'],
    observado: pasos,
    conclusion: { cumple, resumen: cumple ? '0 cobros con condiciones obsoletas' : 'Revisar criterios', detalle: 'Cada intento quedó registrado en ecommerce.revalidacion_checkout; solo el intento con precio y stock vigentes generó pedido y transacción.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-14 · trazabilidad
export async function trazabilidad() {
  const ejecucion = idEjecucion('T');
  const configuracion = await configuracionActual();
  const tEje = await token('ejecutivo.lima');
  const tAlm = await token('almacen.lima');
  const tAt = await token('atencion.lima');
  const tSup = await token('supervisor.postventa');
  const idUi = `${ejecucion}-UI`;
  const ped = exigir(await api('POST', '/api/pedidos', { token: tEje, cuerpo: { clienteId: 2, sede: 'LIMA', lineas: [{ sku: 'HIG-PAP-013', cantidad: 2 }, { sku: 'HIG-DES-005', cantidad: 3 }] },
    cabeceras: { 'X-Solicitud-Id': idUi } }), 'Registrar');
  const conf = await api('POST', `/api/pedidos/${ped.id}/confirmar`, { token: tEje, cuerpo: {}, cabeceras: { 'X-Solicitud-Id': `${ejecucion}-confirmar` } });
  exigir(conf, 'Confirmar');
  for (const est of ['EN_PREPARACION', 'DESPACHADO', 'ENTREGADO']) {
    exigir(await api('POST', `/api/pedidos/${ped.id}/estado`, { token: tAlm, cuerpo: { estado: est, motivo: `Avance de almacén (${ejecucion})` } }), est);
  }
  const caso = exigir(await api('POST', '/api/atencion/casos', { token: tAt, cuerpo: { tipoCaso: 'INCIDENCIA', clienteId: 2, pedidoId: ped.id, motivoCodigo: 'RETRASO_TRANSPORTE',
    descripcion: `Incidencia de trazabilidad ${ejecucion}`, prioridad: 'MEDIA', canal: 'TELEFONO' } }), 'Caso');
  let c = exigir(await api('POST', `/api/atencion/casos/${caso.id}/asignar`, { token: tAt, cuerpo: { responsable: 'atencion.lima', version: caso.version } }), 'Asignar');
  c = exigir(await api('POST', `/api/atencion/casos/${caso.id}/respuestas`, { token: tAt, cuerpo: { descripcion: 'Se reprogramó la entrega.', version: c.version } }), 'Responder');
  exigir(await api('POST', `/api/atencion/casos/${caso.id}/cerrar`, { token: tSup, cuerpo: { resultado: 'Resuelto', version: c.version } }), 'Cerrar');
  await esperarHasta(async () => (await una(`SELECT count(*)::int AS n FROM pedidos.outbox_evento WHERE agregado_id = $1::text AND estado = 'PENDIENTE'`, [String(ped.id)])).n === 0, { timeoutMs: 10000 });

  const histPed = await consultar(`SELECT id, estado_anterior, estado_nuevo, usuario, canal, motivo, instancia, fecha_hora FROM pedidos.historial_estado_pedido WHERE pedido_id = $1 ORDER BY fecha_hora, id`, [ped.id]);
  const histCaso = await consultar(`SELECT id, estado_anterior, estado_nuevo, responsable, usuario, canal, instancia, fecha_hora FROM atencion.bitacora_reclamo WHERE caso_id = $1 ORDER BY fecha_hora, id`, [caso.id]);
  const eventos = await consultar(`SELECT id, tipo_evento, usuario, instancia, estado, creado_en, publicado_en FROM pedidos.outbox_evento WHERE agregado_id = $1::text ORDER BY creado_en`, [String(ped.id)]);
  const proyecciones = await consultar(`SELECT 'crm.pedido_cliente' AS tabla, estado, actualizado_en FROM crm.pedido_cliente WHERE pedido_id = $1
      UNION ALL SELECT 'dashboard.hechos_pedidos', estado, actualizado_en FROM dashboard.hechos_pedidos WHERE pedido_id = $1`, [ped.id]);
  const notifs = await consultar(`SELECT n.tipo, n.estado, n.destinatario, n.encolada_en, n.entregada_en, b.intento, b.proveedor, b.resultado, b.fecha_hora
      FROM notificaciones.notificacion n LEFT JOIN notificaciones.bitacora_envio b ON b.notificacion_id = n.id WHERE n.referencia = $1 ORDER BY n.id, b.id`, [ped.codigo]);
  const completos = histPed.filas.every((h) => h.usuario && h.fecha_hora && h.estado_nuevo && h.canal && (h.estado_anterior || h.id === histPed.filas[0].id))
    && histCaso.filas.every((h) => h.usuario && h.fecha_hora && h.estado_nuevo && h.canal);
  const soloAdicion = await probarSoloAdicion('pedidos.historial_estado_pedido', histPed.filas[0]?.id);
  const soloAdicionCaso = await probarSoloAdicion('atencion.bitacora_reclamo', histCaso.filas[0]?.id);
  const checks = {
    transicionesPedidoCompletas: histPed.filas.length >= 5 && completos,
    transicionesCasoCompletas: histCaso.filas.length >= 4,
    mismoIdDesdeUi: conf.solicitudId === `${ejecucion}-confirmar`,
    eventosPublicados: eventos.filas.length >= 5 && eventos.filas.every((e) => e.estado === 'PROCESADO'),
    historialSoloAdicion: soloAdicion.rechazado === true && soloAdicionCaso.rechazado === true,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'trazabilidad', titulo: 'Trazabilidad integral de estados y auditoría', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-14', 'ESC-PED-09', 'ESC-ATC-08', 'ESC-CRM-08', 'ESC-ECO-10', 'ESC-ND-08', 'RF2.9', 'RF3.6'],
    objetivo: 'Seguir un pedido y un caso desde la solicitud (X-Solicitud-Id) hasta la persistencia y comprobar actor, fecha/hora, estado anterior/nuevo, canal y la política de solo adición.',
    identificadores: { pedido: ped.codigo, pedidoId: ped.id, caso: caso.codigoCaso, solicitudConfirmacion: conf.solicitudId, instanciaConfirmacion: conf.instancia },
    verificaciones: [{ titulo: 'Historial del pedido', ...histPed }, { titulo: 'Historial del caso', ...histCaso }, { titulo: 'Eventos de salida', ...eventos },
      { titulo: 'Proyecciones alimentadas por eventos', ...proyecciones }, { titulo: 'Notificaciones y bitácora de envíos', ...notifs }],
    pruebaSoloAdicion: { pedido: soloAdicion, caso: soloAdicionCaso },
    criterios: checks,
    esperado: ['100 % de transiciones con usuario, fecha/hora, estado anterior, estado nuevo y canal', 'UPDATE sobre historiales rechazado por la base de datos'],
    observado: [`${histPed.filas.length} transiciones del pedido y ${histCaso.filas.length} del caso registradas`, `UPDATE en historial: ${soloAdicion.mensaje}`],
    conclusion: { cumple, resumen: cumple ? '100 % trazable, historial inmutable' : 'Revisar criterios', detalle: 'Cada transición se escribió en la misma transacción que el cambio de estado; los disparadores impiden UPDATE/DELETE/TRUNCATE.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}
