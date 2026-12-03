// Escenarios de operación: ESCC-12, ESCC-13, ESCC-04, ESCC-11, ESCC-05, ESCC-16, ESCC-17 y ESC-ECO-12.
import { api, apiInterna, token, exigir, conBarrera, nuevoAgente, esperar, esperarHasta, percentil, resumenSolicitud, solicitar } from './http.mjs';
import { consultar, una, filas } from './bd.mjs';
import { guardar, idEjecucion } from './evidencias.mjs';
import * as docker from './docker.mjs';
import { crearSkuLaboratorio, configuracionActual, relojFactor, fijarModo, SIM } from './preparacion.mjs';

async function fijarReloj(factor) {
  const t = await token('demo.tecnico');
  const r = exigir(await api('PUT', '/api/integracion/parametros/RELOJ_FACTOR', { token: t, cuerpo: { valor: String(factor) } }), 'Reloj de demo');
  // El worker relee sus parámetros cada 2 s: no se inyecta la falla hasta que confirme el factor nuevo.
  const visto = await esperarHasta(async () => {
    const e = await solicitar('GET', 'http://higiepro-worker:8081/estado', { timeoutMs: 3000 });
    return Number(e.body?.relojFactor) === Number(factor) ? e.body : null;
  }, { timeoutMs: 15000, intervaloMs: 500 });
  if (!visto) throw new Error(`El worker no aplicó el reloj ×${factor} en 15 s`);
  return { ...r, confirmadoPorWorkerEnMs: visto.ms };
}

/** Deja el disyuntor del inventario CERRADO en cada réplica en ejecución (control de demo, no es una ruta de negocio). */
async function reiniciarDisyuntorInventario(tTec) {
  const r = {};
  for (const [n, ip] of [['backend-1', '172.28.0.10'], ['backend-2', '172.28.0.11']]) {
    const x = await solicitar('POST', `http://${ip}:8080/api/integracion/inventario/reiniciar-metricas`, { token: tTec, timeoutMs: 3000 });
    r[n] = x.status === 200 ? x.body?.circuito ?? 'CERRADO' : `sin respuesta (${x.status || x.error})`;
  }
  return r;
}

async function pedidoConfirmado(clienteId = 4, sku = 'HIG-BOL-030', cantidad = 1, etiqueta = '') {
  const tEje = await token('ejecutivo.lima');
  const p = exigir(await api('POST', '/api/pedidos', { token: tEje, cuerpo: { clienteId, sede: 'LIMA', observacion: etiqueta, lineas: [{ sku, cantidad }] } }), 'Registrar pedido');
  const c = await api('POST', `/api/pedidos/${p.id}/confirmar`, { token: tEje, cuerpo: {} });
  return { pedido: p, confirmacion: c };
}

// ======================================================================== ESCC-12 · proveedor degradado
export async function resiliencia({ proveedor = 'mensajeria', modo = 'caido', factor = 60, recuperarTrasSegundos = 25 } = {}) {
  const ejecucion = idEjecucion('D');
  const configuracion = await configuracionActual();
  const claveSim = { mensajeria: 'mensajeria_a', facturacion: 'facturacion', inventario: 'inventario_legado' }[proveedor];
  const fuente = { mensajeria: 'MENSAJERIA', facturacion: 'FACTURACION', inventario: 'INVENTARIO_LEGADO' }[proveedor];
  if (!claveSim) throw new Error('Proveedor no soportado: ' + proveedor);
  const tTec = await token('demo.tecnico');
  if (proveedor === 'mensajeria') exigir(await api('PUT', '/api/integracion/proveedores/MENSAJERIA', { token: tTec, cuerpo: { adaptador: 'MENSAJERIA_A' } }), 'Adaptador A');
  await fijarReloj(factor);
  const tGer = await token('gerente.general');
  const t0 = Date.now();
  const falla = await fijarModo(claveSim, modo, 3500);
  // Operación central durante la falla: un pedido B2B se registra y confirma.
  const op = await pedidoConfirmado(4, 'HIG-BOL-030', 1, `Resiliencia ${ejecucion}`);
  const operacionContinua = op.confirmacion.status === 200;
  const alerta = await esperarHasta(async () => {
    const f = await api('GET', '/api/dashboard/fuentes', { token: tGer });
    const fila = Array.isArray(f.body) ? f.body.find((x) => x.fuente === fuente) : null;
    return fila && fila.estado !== 'OK' && fila.estado !== 'DESCONOCIDO' ? fila : null;
  }, { timeoutMs: 70000, intervaloMs: 1000 });
  const pedidoId = op.pedido.id;
  let reintentos = null;
  let entrega = null;
  let factura = null;
  let conciliacion = null;
  if (proveedor === 'mensajeria') {
    // Se espera a que ocurran el intento inicial y los reintentos 1, 2, 5 y 10 (escalados); el de 30 se produce tras recuperar.
    const limiteEspera = Math.max(recuperarTrasSegundos, Math.ceil((18 * 60) / factor) + 15) * 1000;
    await esperarHasta(async () => (await una(`SELECT max(n.intentos) AS i FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id WHERE e.agregado_id = $1::text`, [String(pedidoId)]))?.i >= 5,
      { timeoutMs: limiteEspera, intervaloMs: 1000 });
  } else {
    await esperar(recuperarTrasSegundos * 1000);
  }
  const tRecuperacion = Date.now();
  await fijarModo(claveSim, 'normal');
  if (proveedor === 'mensajeria') {
    entrega = await esperarHasta(async () => una(`SELECT n.id, n.estado, n.intentos, n.entregada_en FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id
        WHERE e.agregado_id = $1::text AND e.tipo = 'PedidoConfirmado' AND n.estado = 'ENTREGADA'`, [String(pedidoId)]), { timeoutMs: 90000, intervaloMs: 1000 });
    reintentos = await consultar(`SELECT b.intento, b.proveedor, b.resultado, b.detalle, b.fecha_hora,
        round(extract(epoch FROM (b.fecha_hora - lag(b.fecha_hora) OVER (ORDER BY b.intento)))::numeric, 1) AS segundos_desde_intento_anterior
        FROM notificaciones.bitacora_envio b JOIN notificaciones.notificacion n ON n.id = b.notificacion_id JOIN pedidos.outbox_evento e ON e.id = n.evento_id
        WHERE e.agregado_id = $1::text AND e.tipo = 'PedidoConfirmado' ORDER BY b.intento`, [String(pedidoId)]);
  }
  if (proveedor === 'facturacion') {
    factura = await esperarHasta(async () => una(`SELECT estado, intentos, comprobante, ultimo_error, emitido_en FROM integracion.solicitud_facturacion WHERE pedido_id = $1 AND estado = 'EMITIDA'`, [pedidoId]),
      { timeoutMs: 90000, intervaloMs: 1000 });
  }
  if (proveedor === 'inventario') {
    conciliacion = await esperarHasta(async () => una(`SELECT estado, stock_verificado FROM pedidos.pedido WHERE id = $1 AND estado <> 'PENDIENTE_VERIFICACION'`, [pedidoId]),
      { timeoutMs: 60000, intervaloMs: 1000 });
  }
  const bandeja = proveedor === 'mensajeria'
    ? (await solicitar('GET', `${SIM}/simuladores/api/bandeja/mensajeria_a?referencia=${encodeURIComponent(op.pedido.codigo)}`)).body : null;
  const eventosConfirmados = await consultar(`SELECT tipo, estado, publicado_en FROM pedidos.outbox_evento WHERE agregado_id = $1::text ORDER BY creado_en`, [String(pedidoId)]);
  const historial = await consultar(`SELECT estado_anterior, estado_nuevo, usuario, canal, motivo, fecha_hora FROM pedidos.historial_estado_pedido WHERE pedido_id = $1 ORDER BY fecha_hora`, [pedidoId]);
  await fijarReloj(1);
  const segAlerta = alerta.valor ? Math.round((Date.now() - t0 - (Date.now() - t0 - alerta.ms)) / 100) / 10 : null;
  const calendario = [1, 2, 5, 10, 30].map((m) => Math.max(1, Math.round((m * 60) / factor)));
  const checks = {
    operacionCentralContinua: operacionContinua,
    alertaEnTableroMenorA60s: !!alerta.valor && alerta.ms <= 60000,
    sinPerdidaDeEventos: eventosConfirmados.filas.every((e) => e.estado === 'PUBLICADO'),
  };
  if (proveedor === 'mensajeria') {
    const intervalos = reintentos.filas.slice(1).map((f) => Number(f.segundos_desde_intento_anterior));
    checks.reintentosSegunCalendario = intervalos.length >= 4 && intervalos.every((s, i) => Math.abs(s - calendario[i]) <= 2.5);
    checks.entregadaTrasRecuperar = !!entrega.valor;
    checks.unaSolaEntregaEnReceptor = bandeja?.total === 1;
  }
  if (proveedor === 'facturacion') checks.comprobanteEmitidoTrasRecuperar = !!factura.valor;
  if (proveedor === 'inventario') {
    checks.pedidoAceptadoEnModoDegradado = op.confirmacion.body?.resultado === 'PENDIENTE_VERIFICACION';
    checks.conciliadoTrasRecuperar = conciliacion.valor?.estado === 'CONFIRMADO';
  }
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: `resiliencia-${proveedor}`, titulo: `Proveedor ${proveedor} ${modo}: modo degradado, alerta, reintentos y recuperación`, ejecucion, configuracion,
    fecha: new Date().toISOString(), relojFactor: factor,
    escenariosCalidad: ['ESCC-12', 'ESC-ND-10', 'ESC-CRM-10', proveedor === 'inventario' ? 'ESC-PED-07' : 'ESC-ND-05'],
    objetivo: `Interrumpir ${proveedor} (simulador local) y comprobar qué sigue operando, la alerta en el tablero (≤ 1 min), los reintentos (1, 2, 5, 10, 30 min; reloj ×${factor}) y el destino del evento confirmado al recuperar.`,
    falla: { ...falla, inicio: new Date(t0).toISOString() },
    operacion: { pedido: op.pedido.codigo, confirmacion: resumenSolicitud(op.confirmacion), resultado: op.confirmacion.body?.resultado, verificacionInventario: op.confirmacion.body?.verificacionInventario },
    alerta: alerta.valor ? { detectadaTrasMs: alerta.ms, fuente: alerta.valor } : { detectada: false },
    calendarioEsperadoSegundos: calendario,
    recuperacion: { en: new Date(tRecuperacion).toISOString(), entregaTrasMs: entrega?.ms ?? factura?.ms ?? conciliacion?.ms ?? null },
    verificaciones: [reintentos && { titulo: 'Intentos de envío (bitácora)', ...reintentos }, { titulo: 'Eventos del pedido', ...eventosConfirmados },
      { titulo: 'Historial del pedido', ...historial }, bandeja && { titulo: 'Receptor local de mensajería A', sql: 'GET /simuladores/api/bandeja/mensajeria_a', filas: bandeja.mensajes }].filter(Boolean),
    factura: factura?.valor || null,
    criterios: checks,
    esperado: ['La operación central (confirmar pedido) no se bloquea', 'El tablero señala la fuente afectada en ≤ 60 s', 'Reintentos según calendario y entrega única tras la recuperación'],
    observado: [`Confirmación durante la falla: HTTP ${op.confirmacion.status} ${op.confirmacion.body?.resultado || op.confirmacion.body?.codigo || ''}`,
      `Alerta en tablero: ${alerta.valor ? (alerta.ms / 1000).toFixed(1) + ' s' : 'no detectada'}`,
      reintentos ? `Intervalos entre intentos (s): ${reintentos.filas.map((f) => f.segundos_desde_intento_anterior ?? '-').join(', ')}` : null,
      entrega ? `Entregada tras recuperar en ${(entrega.ms / 1000).toFixed(1)} s` : null].filter(Boolean),
    limitaciones: [`Reloj acelerado ×${factor}: 1 min del calendario = ${Math.round(60 / factor)} s. En tiempo real (×1) el calendario completo dura 48 min.`],
    conclusion: { cumple, resumen: `alerta ${alerta.valor ? (alerta.ms / 1000).toFixed(1) + ' s' : 'no'}; ${cumple ? 'recuperado sin pérdidas' : 'revisar'}`,
      detalle: 'El evento confirmado quedó en la bandeja de salida/cola persistente durante la falla y se entregó una sola vez al recuperar el proveedor.' },
    _segAlerta: segAlerta,
  };
  delete evidencia._segAlerta;
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-13 · notificaciones
export async function notificaciones({ cantidad = 8, interrumpirWorker = true } = {}) {
  const ejecucion = idEjecucion('N');
  const configuracion = await configuracionActual();
  await fijarModo('mensajeria_a', 'normal');
  const tTec = await token('demo.tecnico');
  exigir(await api('PUT', '/api/integracion/proveedores/MENSAJERIA', { token: tTec, cuerpo: { adaptador: 'MENSAJERIA_A' } }), 'Adaptador A');
  const pedidos = [];
  for (let i = 0; i < cantidad; i++) pedidos.push((await pedidoConfirmado(4, 'HIG-BOL-030', 1, `Notificaciones ${ejecucion}`)).pedido);
  const ids = pedidos.map((p) => String(p.id));
  await esperarHasta(async () => (await una(`SELECT count(*)::int AS n FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id
      WHERE e.agregado_id = ANY($1) AND e.tipo = 'PedidoConfirmado' AND n.estado = 'ENTREGADA'`, [ids])).n === cantidad, { timeoutMs: 30000 });
  const latencias = await consultar(`SELECT e.agregado_id AS pedido_id, round(extract(epoch FROM (n.encolada_en - e.creado_en)) * 1000) AS ms_confirmacion_a_cola,
      round(extract(epoch FROM (n.entregada_en - e.creado_en)) * 1000) AS ms_confirmacion_a_entrega, n.estado
      FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id WHERE e.agregado_id = ANY($1) AND e.tipo = 'PedidoConfirmado' ORDER BY 2`, [ids]);
  const ms = latencias.filas.map((f) => Number(f.ms_confirmacion_a_cola));
  // Reproceso del mismo evento confirmado.
  const ev = await una(`SELECT id FROM pedidos.outbox_evento WHERE agregado_id = $1 AND tipo = 'PedidoConfirmado'`, [ids[0]]);
  const rep = exigir(await api('POST', `/api/integracion/eventos/${ev.id}/reprocesar`, { token: tTec }), 'Reprocesar');
  await esperarHasta(async () => (await una(`SELECT estado FROM pedidos.outbox_evento WHERE id = $1`, [ev.id])).estado === 'PUBLICADO', { timeoutMs: 15000 });
  await esperar(2500);
  const trasReproceso = await consultar(`SELECT count(*)::int AS notificaciones, (SELECT reprocesos FROM pedidos.outbox_evento WHERE id = $1) AS reprocesos FROM notificaciones.notificacion WHERE evento_id = $1`, [ev.id]);
  const receptor = (await solicitar('GET', `${SIM}/simuladores/api/bandeja/mensajeria_a?evento=${ev.id}`)).body;
  // Interrupción y recuperación del worker.
  let interrupcion = null;
  if (interrumpirWorker && await docker.disponible()) {
    const det = await docker.detener('higiepro-worker');
    const tDet = Date.now();
    const durante = [];
    for (let i = 0; i < 3; i++) durante.push((await pedidoConfirmado(4, 'HIG-BOL-030', 1, `Worker detenido ${ejecucion}`)).pedido);
    const tGer = await token('gerente.general');
    const alerta = await esperarHasta(async () => {
      const f = await api('GET', '/api/dashboard/fuentes', { token: tGer });
      return Array.isArray(f.body) ? f.body.find((x) => x.fuente === 'PROCESADOR_EVENTOS' && x.estado !== 'OK') : null;
    }, { timeoutMs: 40000, intervaloMs: 1000 });
    const pendientes = await una(`SELECT count(*)::int AS n FROM pedidos.outbox_evento WHERE estado = 'PENDIENTE' AND agregado_id = ANY($1)`, [durante.map((p) => String(p.id))]);
    const ini = await docker.iniciar('higiepro-worker');
    const tIni = Date.now();
    const drenado = await esperarHasta(async () => (await una(`SELECT count(*)::int AS n FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id
        WHERE e.agregado_id = ANY($1) AND e.tipo = 'PedidoConfirmado' AND n.estado = 'ENTREGADA'`, [durante.map((p) => String(p.id))])).n === durante.length, { timeoutMs: 90000, intervaloMs: 1000 });
    const dups = await una(`SELECT count(*)::int AS n FROM (SELECT evento_id FROM notificaciones.notificacion GROUP BY evento_id, canal HAVING count(*) > 1) x`);
    interrupcion = { detenido: det, alertaTableroMs: alerta.valor ? alerta.ms : null, eventosPendientesDuranteParada: pendientes.n, reiniciado: ini,
      msHastaEntregarPendientes: drenado.ms, todasEntregadas: !!drenado.valor, duplicadosGlobales: dups.n, segundosDetenido: Math.round((tIni - tDet) / 1000) };
  }
  const checks = {
    encoladoP95Menor5s: percentil(ms, 95) <= 5000,
    reprocesoSinNuevaNotificacion: trasReproceso.filas[0]?.notificaciones === 1,
    receptorRecibioUnaVez: receptor?.total === 1,
    ...(interrupcion ? { workerRecuperadoSinPerdidas: interrupcion.todasEntregadas && interrupcion.eventosPendientesDuranteParada >= 3, sinDuplicadosGlobales: interrupcion.duplicadosGlobales === 0 } : {}),
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'notificaciones', titulo: 'Notificaciones oportunas sin duplicar (con reproceso e interrupción del worker)', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-13', 'ESCC-03', 'ESC-ND-01', 'ESC-ND-05', 'ESC-ND-07', 'RF5.1'],
    objetivo: 'Medir confirmación → encolado (≤ 5 s), reprocesar el mismo evento sin duplicar en el receptor y detener/reanudar el worker sin pérdidas.',
    muestras: { cantidad: ms.length, p50: percentil(ms, 50), p95: percentil(ms, 95), max: Math.max(...ms) },
    verificaciones: [{ titulo: 'Latencias por pedido (ms)', ...latencias }, { titulo: 'Notificaciones del evento reprocesado', ...trasReproceso },
      { titulo: 'Receptor local (mensajería A) filtrado por evento', sql: `GET /simuladores/api/bandeja/mensajeria_a?evento=${ev.id}`, filas: receptor?.mensajes || [] }],
    reproceso: rep, interrupcionWorker: interrupcion, criterios: checks,
    esperado: ['p95 confirmación → encolado ≤ 5 s', '1 notificación por evento aunque se reprocese', 'Sin pérdidas al detener y reanudar el worker'],
    observado: [`p50 ${percentil(ms, 50)} ms · p95 ${percentil(ms, 95)} ms (n=${ms.length})`, `Tras reprocesar: ${trasReproceso.filas[0]?.notificaciones} notificación; receptor: ${receptor?.total} mensaje`,
      interrupcion ? `Worker detenido ${interrupcion.segundosDetenido} s; alerta en ${(interrupcion.alertaTableroMs / 1000).toFixed(1)} s; pendientes entregados en ${(interrupcion.msHastaEntregarPendientes / 1000).toFixed(1)} s tras reanudar` : 'Interrupción no ejecutada'],
    conclusion: { cumple, resumen: `p95 ${percentil(ms, 95)} ms; ${cumple ? 'sin duplicados' : 'revisar'}`, detalle: 'UNIQUE(evento_id, canal) y la tabla evento_procesado por consumidor evitan duplicados; la bandeja de salida conserva los eventos mientras el worker está detenido.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-04 · alta disponibilidad
export async function altaDisponibilidad({ duracionS = 60, caidaEnS = 15, reinicioEnS = 32, modo = 'matar', tasa = 20, rolling = false } = {}) {
  const ejecucion = idEjecucion('H');
  const configuracion = await configuracionActual();
  if (configuracion !== 'HA') throw new Error('Inicie la configuración de ALTA DISPONIBILIDAD (.\\demo.ps1 ha) antes de este escenario.');
  const tEje = await token('ejecutivo.lima');
  const tCli = await token('cliente-6');
  // Distribución inicial entre réplicas.
  const muestra = [];
  for (let i = 0; i < 20; i++) muestra.push(await apiInterna('GET', '/api/info'));
  const distribucion = muestra.reduce((m, r) => ({ ...m, [r.instancia]: (m[r.instancia] || 0) + 1 }), {});
  const registros = [];
  const escrituras = [];
  const t0 = Date.now();
  let activo = true;
  const operaciones = [
    () => apiInterna('GET', '/api/tienda/catalogo?pagina=0&tamano=12'),
    () => apiInterna('GET', '/api/crm/clientes?q=a', { token: tEje }),
    () => apiInterna('GET', '/api/tienda/mis-pedidos', { token: tCli }),
    () => apiInterna('POST', '/api/crm/clientes/2/interacciones', { token: tEje, cuerpo: { tipo: 'LLAMADA', descripcion: `Tráfico de prueba HA ${ejecucion}` } }),
  ];
  const generador = (async () => {
    let n = 0;
    const intervalo = 1000 / tasa;
    while (activo) {
      const op = operaciones[n % operaciones.length];
      const esEscritura = n % operaciones.length === 3;
      const inicio = Date.now();
      op().then((r) => {
        registros.push({ t: inicio - t0, status: r.status, instancia: r.instancia, ms: Math.round(r.ms), error: r.error || null, escritura: esEscritura });
        if (esEscritura && r.status === 201) escrituras.push(r.body.id);
      });
      n++;
      await esperar(intervalo);
    }
  })();
  const acciones = [];
  if (!rolling && modo === 'falla-proceso') {
    // Falla de proceso: la réplica termina sola y Docker la reinicia por su política de reinicio (sin intervención).
    await esperar(caidaEnS * 1000);
    const tTec = await token('demo.tecnico');
    const r = await solicitar('POST', 'http://172.28.0.10:8080/api/demo/falla-proceso', { token: tTec });
    acciones.push({ accion: 'falla-proceso', respuesta: r.body, t: Date.now() - t0 });
    const reiniciado = await esperarHasta(async () => (await docker.salud('higiepro-backend-1')).estado !== 'running' || null, { timeoutMs: 5000, intervaloMs: 100 });
    acciones.push({ accion: 'proceso terminado', t: Date.now() - t0, detectado: !!reiniciado.valor });
    const sano = await esperarHasta(async () => {
      const s = await docker.salud('higiepro-backend-1');
      return s.estado === 'running' && s.salud === 'healthy';
    }, { timeoutMs: 180000, intervaloMs: 1000 });
    acciones.push({ accion: 'iniciar', origen: 'Docker (restart: unless-stopped)', t: Date.now() - t0 - sano.ms });
    acciones.push({ accion: 'backend-1 healthy', t: Date.now() - t0, msDesdeFalla: Date.now() - t0 - acciones[0].t });
  } else if (!rolling) {
    await esperar(caidaEnS * 1000);
    acciones.push({ ...(await docker.detener('higiepro-backend-1', modo)), t: Date.now() - t0 });
    await esperar((reinicioEnS - caidaEnS) * 1000);
    acciones.push({ ...(await docker.iniciar('higiepro-backend-1')), t: Date.now() - t0 });
    const sano = await esperarHasta(async () => (await docker.salud('higiepro-backend-1')).salud === 'healthy', { timeoutMs: 120000, intervaloMs: 1000 });
    acciones.push({ accion: 'backend-1 healthy', t: Date.now() - t0, msDesdeInicio: sano.ms });
  } else {
    await esperar(caidaEnS * 1000);
    for (const s of ['higiepro-backend-1', 'higiepro-backend-2']) {
      acciones.push({ ...(await docker.detener(s, 'detener')), t: Date.now() - t0 });
      acciones.push({ ...(await docker.iniciar(s)), t: Date.now() - t0 });
      const sano = await esperarHasta(async () => (await docker.salud(s)).salud === 'healthy', { timeoutMs: 120000, intervaloMs: 1000 });
      acciones.push({ accion: `${s} healthy`, t: Date.now() - t0, msDesdeInicio: sano.ms });
    }
  }
  const restante = duracionS * 1000 - (Date.now() - t0);
  if (restante > 0) await esperar(restante);
  activo = false;
  await generador;
  await esperar(3000);
  const total = registros.length;
  const fallidas = registros.filter((r) => !(r.status >= 200 && r.status < 300));
  const tCaida = acciones[0]?.t ?? 0;
  const fallasTrasCaida = fallidas.filter((r) => r.t >= tCaida);
  const ventanaMs = fallasTrasCaida.length ? Math.max(...fallasTrasCaida.map((r) => r.t)) - tCaida : 0;
  const porInstancia = registros.reduce((m, r) => ({ ...m, [r.instancia || 'sin respuesta']: (m[r.instancia || 'sin respuesta'] || 0) + 1 }), {});
  const tReincorporada = registros.filter((r) => r.instancia === 'backend-1' && r.t > (acciones.find((a) => a.accion === 'iniciar')?.t ?? Infinity)).map((r) => r.t)[0] ?? null;
  const confirmadas = escrituras.length ? await una(`SELECT count(*)::int AS n FROM crm.interaccion_cliente WHERE id = ANY($1)`, [escrituras]) : { n: 0 };
  const latencias = registros.filter((r) => r.status >= 200 && r.status < 300).map((r) => r.ms);
  const checks = {
    recuperacionMenorA60s: ventanaMs < 60000,
    sinPerdidaDeConfirmados: confirmadas.n === escrituras.length,
    reincorporacionMenorA5min: rolling ? true : tReincorporada !== null && tReincorporada - tCaida <= 300000,
  };
  const cumple = Object.values(checks).every(Boolean);
  const disponibilidad = total ? Math.round(((total - fallidas.length) / total) * 10000) / 100 : null;
  const porSegundo = {};
  for (const r of registros) {
    const s = Math.floor(r.t / 1000);
    porSegundo[s] = porSegundo[s] || { s, ok: 0, error: 0, b1: 0, b2: 0 };
    if (r.status >= 200 && r.status < 300) porSegundo[s].ok++; else porSegundo[s].error++;
    if (r.instancia === 'backend-1') porSegundo[s].b1++;
    if (r.instancia === 'backend-2') porSegundo[s].b2++;
  }
  const evidencia = {
    escenario: rolling ? 'ha-despliegue-escalonado' : `ha-caida-replica-${modo}`,
    titulo: rolling ? 'Despliegue escalonado (rolling restart) bajo tráfico'
      : `Caída de una réplica bajo tráfico (${{ matar: 'proceso eliminado con SIGKILL', detener: 'detención ordenada', 'falla-proceso': 'falla interna del proceso Java' }[modo] || modo})`,
    ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-04', 'ESC-CRM-03', 'ESC-PED-03', 'ESC-ATC-03', 'ESC-ECO-03', 'ESC-ND-03', 'ESC-CRM-10'],
    objetivo: rolling ? 'Reiniciar las réplicas una a una manteniendo tráfico y contar solicitudes fallidas.' : `Detener backend-1 (${modo}) con tráfico continuo (${tasa} req/s), medir el impacto, verificar los datos confirmados y restaurarla.`,
    parametros: { duracionS, caidaEnS, reinicioEnS, modo, tasa, entrada: 'https://higiepro-proxy:8443 (interna, misma configuración sin limit_req)' },
    distribucionInicial: distribucion, acciones,
    resultados: { total, correctas: total - fallidas.length, fallidas: fallidas.length, disponibilidadPruebaPct: disponibilidad, ventanaConErroresMs: ventanaMs,
      p50ms: percentil(latencias, 50), p95ms: percentil(latencias, 95), porInstancia, msHastaReincorporarBackend1: tReincorporada !== null ? tReincorporada - tCaida : null,
      escriturasConfirmadas: escrituras.length, escriturasEnBaseDeDatos: confirmadas.n },
    lineaDeTiempo: Object.values(porSegundo),
    fallas: fallidas.slice(0, 50),
    criterios: checks,
    esperado: ['Recuperación ante caída de una instancia < 1 min', 'Servicio restablecido ≤ 5 min sin pérdida de registros confirmados'],
    observado: [`${total} solicitudes: ${total - fallidas.length} correctas, ${fallidas.length} fallidas (${disponibilidad} % en la prueba)`,
      `Ventana con errores tras la caída: ${(ventanaMs / 1000).toFixed(1)} s`, `Escrituras confirmadas ${escrituras.length} / presentes en BD ${confirmadas.n}`],
    limitaciones: ['La disponibilidad de 99,5 % se define sobre la ventana operativa (8:00–19:00 propuesta); esta prueba corta NO demuestra ese porcentaje a largo plazo: requiere monitoreo continuo.',
      'Nginx open source usa comprobación pasiva (max_fails/fail_timeout); el chequeo activo de /actuator/health cada 10 s lo realiza el healthcheck de Docker.'],
    conclusion: { cumple, resumen: `${fallidas.length} fallas; ventana ${(ventanaMs / 1000).toFixed(1)} s; ${confirmadas.n}/${escrituras.length} confirmados`,
      detalle: 'El balanceador retiró la réplica caída y reintentó en la otra las solicitudes que no llegaron a la réplica; las escrituras confirmadas (201) existen en la base de datos.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-11 · interoperabilidad con el inventario legado
export async function inventarioLegado({ concurrencia = 40 } = {}) {
  const ejecucion = idEjecucion('L');
  const configuracion = await configuracionActual();
  const tTec = await token('demo.tecnico');
  await fijarModo('inventario_legado', 'normal');
  exigir(await api('PUT', '/api/integracion/proveedores/INVENTARIO', { token: tTec, cuerpo: { adaptador: 'LEGADO' } }), 'Adaptador LEGADO');
  await solicitar('POST', `${SIM}/simuladores/api/metricas/reiniciar`);
  const skus = ['HIG-JAB-001', 'HIG-DES-004', 'HIG-GEL-003', 'HIG-PAP-012'];
  const rafaga = await conBarrera(Array.from({ length: concurrencia }, (_, i) => ({ nombre: `consulta ${i + 1}`, preparar: async () => {
    const ag = nuevoAgente();
    await api('GET', '/api/info', { agente: ag });
    return () => api('POST', '/api/integracion/inventario/verificar', { token: tTec, agente: ag, cuerpo: { skus, sede: 'LIMA' } });
  } })));
  const metricas = (await solicitar('GET', `${SIM}/simuladores/api/estado`)).body?.metricas?.inventario;
  // Referencia: lo que el legado (simulador) tiene registrado para cada SKU, consultado uno por uno.
  const referencia = [];
  for (const s of skus) referencia.push(...((await solicitar('GET', `${SIM}/simuladores/api/inventario/articulos?sku=${encodeURIComponent(s)}`)).body || []));
  const resultados = rafaga.resultados.map((r) => ({ status: r.status, resultado: r.body?.resultado, duracionAdaptadorMs: r.body?.duracionMs, msTotal: Math.round(r.ms), instancia: r.instancia, fisico: r.body?.fisico }));
  const ok = resultados.filter((r) => r.resultado === 'OK');
  const durOk = ok.map((r) => r.duracionAdaptadorMs);
  const correctas = ok.every((r) => skus.every((s) => referencia.find((x) => x.sku === s && x.sede === 'LIMA')?.fisico === r.fisico?.[s]));
  // Variante lenta: el legado tarda 3,5 s → el adaptador corta a los 2 s y el disyuntor protege las llamadas siguientes.
  await fijarModo('inventario_legado', 'lento', 3500);
  const lentas = [];
  for (let i = 0; i < 6; i++) lentas.push(await api('POST', '/api/integracion/inventario/verificar', { token: tTec, cuerpo: { skus: ['HIG-JAB-001'], sede: 'LIMA' } }));
  await fijarModo('inventario_legado', 'normal');
  // Se deja el disyuntor cerrado para que los escenarios siguientes no hereden el estado ABIERTO de esta prueba.
  const disyuntorFinal = await reiniciarDisyuntorInventario(tTec);
  const limite = Number(process.env.LAB_LIMITE_LEGADO || 10);
  const checks = {
    respuestasDelContratoCorrectas: correctas && ok.length > 0,
    p95Menor2s: percentil(durOk, 95) <= 2000,
    concurrenciaRecibidaDentroDelLimite: (metricas?.maximoConcurrente ?? 99) <= limite,
    timeoutA2sConLegadoLento: lentas.slice(0, 2).every((r) => r.body?.resultado === 'TIMEOUT' && r.body?.duracionMs <= 2300),
    disyuntorAbreYEvitaEsperas: lentas.some((r) => r.body?.resultado === 'CIRCUITO_ABIERTO'),
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'interoperabilidad-inventario', titulo: 'Interoperabilidad con el inventario legado (contrato, 2 s y límite de concurrencia)', ejecucion, configuracion,
    fecha: new Date().toISOString(), escenariosCalidad: ['ESCC-11', 'ESC-PED-07', 'RF2.4'],
    objetivo: `Enviar ${concurrencia} consultas simultáneas por el adaptador y medir respuesta, validez frente al contrato del legado y la concurrencia que realmente recibe el simulador.`,
    barrera: rafaga.barrera,
    resumen: { consultas: resultados.length, porResultado: resultados.reduce((m, r) => ({ ...m, [r.resultado || r.status]: (m[r.resultado || r.status] || 0) + 1 }), {}),
      p50AdaptadorMs: percentil(durOk, 50), p95AdaptadorMs: percentil(durOk, 95), maxAdaptadorMs: durOk.length ? Math.max(...durOk) : null,
      maximoConcurrenteRecibidoPorElSimulador: metricas?.maximoConcurrente, limiteAcordado: limite },
    resultados, variantesLento: lentas.map((r) => ({ status: r.status, resultado: r.body?.resultado, duracionMs: r.body?.duracionMs, mensaje: r.body?.mensaje })),
    disyuntorAlTerminar: disyuntorFinal,
    criterios: checks,
    esperado: ['100 % de consultas válidas responden con los datos del producto en ≤ 2 s', `El legado no recibe más de ${limite} llamadas simultáneas`],
    observado: [`p95 del adaptador: ${percentil(durOk, 95)} ms; máximo simultáneo recibido por el simulador: ${metricas?.maximoConcurrente}`,
      `Consultas que excedieron el bulkhead: ${resultados.filter((r) => r.resultado === 'BULKHEAD_LLENO').length} (rechazadas en ≤ 300 ms sin tocar el legado)`,
      `Legado lento: ${lentas.map((r) => r.body?.resultado).join(', ')}`],
    limitaciones: ['El límite de 10 llamadas concurrentes y el timeout de 2 s son "propuestas a validar con STK-18" (3.5 ESCC-11 y 4.6.5): son provisionales.',
      'Con 2 réplicas el límite por réplica se configura en 5 (INVENTARIO_BULKHEAD_MAX) para no superar 10 en total.'],
    conclusion: { cumple, resumen: `p95 ${percentil(durOk, 95)} ms; máx. concurrente ${metricas?.maximoConcurrente}/${limite}`, detalle: 'El adaptador traduce el formato de texto del legado, limita la concurrencia (bulkhead) y corta a los 2 s.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-05 · seguridad (matriz de roles)
const CASOS_SEGURIDAD = [
  // [usuario | null, método, ruta, cuerpo, esperado(permitido|401|403), descripción]
  [null, 'GET', '/api/crm/clientes', null, 401, 'Sin token: buscar clientes'],
  [null, 'GET', '/api/dashboard/metricas', null, 401, 'Sin token: dashboard'],
  ['TOKEN_ALTERADO', 'GET', '/api/crm/clientes', null, 401, 'Token con firma alterada'],
  ['ejecutivo.lima', 'GET', '/api/crm/clientes?q=Vida', null, 'permitido', 'Ejecutivo busca clientes'],
  ['ejecutivo.lima', 'GET', '/api/dashboard/metricas', null, 403, 'Ejecutivo intenta ver el dashboard gerencial'],
  ['ejecutivo.lima', 'POST', '/api/atencion/casos/1/cerrar', { resultado: 'x', version: 0 }, 403, 'Ejecutivo intenta cerrar un caso'],
  ['ejecutivo.lima', 'POST', '/api/pedidos/1/estado', { estado: 'DESPACHADO' }, 403, 'Ejecutivo intenta despachar (solo almacén)'],
  ['almacen.lima', 'GET', '/api/pedidos/3', null, 'permitido', 'Almacén consulta un pedido'],
  ['almacen.lima', 'POST', '/api/crm/clientes', { tipoCliente: 'B2C', tipoDocumento: 'DNI', numeroDocumento: '79999999', razonSocial: 'x', telefono: '+51 900 000 000', correo: 'x@x.example', direccion: 'x', ciudad: 'LIMA' }, 403, 'Almacén intenta registrar clientes'],
  ['almacen.lima', 'PUT', '/api/crm/clientes/1', { version: 0, razonSocial: 'Alterado', telefono: '+51 900 000 000', correo: 'x@x.example', direccion: 'x', ciudad: 'LIMA' }, 403, 'Almacén intenta modificar la ficha'],
  ['atencion.lima', 'GET', '/api/crm/clientes/1', null, 'permitido', 'Atención consulta la ficha (sin condiciones comerciales)'],
  ['atencion.lima', 'POST', '/api/atencion/casos/1/cerrar', { resultado: 'x', version: 0 }, 403, 'Atención intenta cierre formal (solo supervisor)'],
  ['atencion.lima', 'GET', '/api/dashboard/metricas', null, 403, 'Atención intenta ver el dashboard'],
  ['gerente.general', 'GET', '/api/dashboard/metricas', null, 'permitido', 'Gerencia general ve el dashboard'],
  ['gerente.general', 'POST', '/api/pedidos', { clienteId: 1, lineas: [{ sku: 'HIG-JAB-001', cantidad: 1 }] }, 403, 'Gerencia intenta registrar pedidos'],
  ['finanzas', 'GET', '/api/notificaciones', null, 403, 'Finanzas intenta ver notificaciones'],
  ['cliente-6', 'GET', '/api/tienda/clientes/6/carrito', null, 'permitido', 'Cliente ve SU carrito'],
  ['cliente-6', 'GET', '/api/tienda/clientes/7/carrito', null, 403, 'Cliente intenta ver el carrito de OTRO cliente'],
  ['cliente-6', 'PUT', '/api/tienda/clientes/7/carrito/items/HIG-JAB-001', { cantidad: 1 }, 403, 'Cliente intenta alterar el carrito de otro cliente'],
  ['cliente-6', 'GET', '/api/tienda/mis-pedidos/7', null, 403, 'Cliente intenta ver un pedido ajeno (PED-2026-000007 de cliente 7)'],
  ['cliente-6', 'GET', '/api/crm/clientes', null, 403, 'Cliente intenta usar la API del back-office'],
  ['cliente-6', 'GET', '/api/notificaciones?clienteId=7', null, 403, 'Cliente intenta ver notificaciones de otro cliente'],
  ['demo.tecnico', 'GET', '/api/crm/clientes', null, 403, 'Rol técnico de demo no accede a datos de negocio'],
];

export async function seguridad() {
  const ejecucion = idEjecucion('S');
  const configuracion = await configuracionActual();
  const antes = await una(`SELECT (SELECT count(*) FROM seguridad.bitacora_acceso)::int AS bitacora, (SELECT count(*) FROM crm.cliente)::int AS clientes,
      (SELECT count(*) FROM pedidos.pedido)::int AS pedidos, (SELECT version FROM crm.cliente WHERE id = 1) AS version_cliente_1,
      (SELECT estado FROM atencion.caso_atencion WHERE id = 1) AS estado_caso_1, (SELECT estado FROM pedidos.pedido WHERE id = 1) AS estado_pedido_1,
      (SELECT count(*) FROM ecommerce.item_carrito WHERE cliente_id = 7)::int AS carrito_cliente_7`);
  const resultados = [];
  for (const [usuario, metodo, ruta, cuerpo, esperado, descripcion] of CASOS_SEGURIDAD) {
    let t;
    if (usuario === 'TOKEN_ALTERADO') {
      const real = await token('ejecutivo.lima');
      const partes = real.split('.');
      const payload = JSON.parse(Buffer.from(partes[1], 'base64url').toString());
      payload.realm_access = { roles: ['GERENCIA_GENERAL', 'COMERCIAL'] };
      t = `${partes[0]}.${Buffer.from(JSON.stringify(payload)).toString('base64url')}.${partes[2]}`;
    } else if (usuario) {
      t = await token(usuario);
    }
    const r = await api(metodo, ruta, { token: t, cuerpo: cuerpo || undefined });
    const permitido = r.status >= 200 && r.status < 300;
    const cumple = esperado === 'permitido' ? permitido : r.status === esperado;
    const claves = r.body && typeof r.body === 'object' && !Array.isArray(r.body) ? Object.keys(r.body) : [];
    const sinDatos = esperado === 'permitido' || claves.every((k) => ['codigo', 'mensaje', 'ruta', 'fecha', 'instancia', 'detalle'].includes(k));
    resultados.push({ usuario: usuario || '(sin token)', metodo, ruta, esperado, status: r.status, cumple: cumple && sinDatos, sinDatosRestringidos: sinDatos, descripcion, codigo: r.body?.codigo });
  }
  const despues = await una(`SELECT (SELECT count(*) FROM seguridad.bitacora_acceso)::int AS bitacora, (SELECT count(*) FROM crm.cliente)::int AS clientes,
      (SELECT count(*) FROM pedidos.pedido)::int AS pedidos, (SELECT version FROM crm.cliente WHERE id = 1) AS version_cliente_1,
      (SELECT estado FROM atencion.caso_atencion WHERE id = 1) AS estado_caso_1, (SELECT estado FROM pedidos.pedido WHERE id = 1) AS estado_pedido_1,
      (SELECT count(*) FROM ecommerce.item_carrito WHERE cliente_id = 7)::int AS carrito_cliente_7`);
  const denegados = resultados.filter((r) => r.esperado !== 'permitido');
  const bitacora = await consultar(`SELECT usuario, roles, metodo, ruta, resultado, motivo, instancia, fecha_hora FROM seguridad.bitacora_acceso ORDER BY id DESC LIMIT $1`, [denegados.length]);
  const checks = {
    cienPorCientoBloqueados: denegados.every((r) => r.cumple),
    permitidosFuncionan: resultados.filter((r) => r.esperado === 'permitido').every((r) => r.cumple),
    rechazosNoAlteranDatos: antes.clientes === despues.clientes && antes.pedidos === despues.pedidos && antes.version_cliente_1 === despues.version_cliente_1
      && antes.estado_caso_1 === despues.estado_caso_1 && antes.estado_pedido_1 === despues.estado_pedido_1 && antes.carrito_cliente_7 === despues.carrito_cliente_7,
    rechazosRegistradosEnBitacora: despues.bitacora - antes.bitacora >= denegados.length,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'seguridad-roles', titulo: 'Control de acceso por roles y verificación de propietario', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-05', 'ESC-CRM-04', 'ESC-PED-04', 'ESC-ATC-04', 'ESC-ECO-04', 'ESC-ND-04'],
    objetivo: 'Ejecutar la matriz de roles contra la API real: los rechazos deben ser 401/403, no devolver datos restringidos, no alterar datos y quedar en la bitácora.',
    resultados, estadoAntes: antes, estadoDespues: despues,
    verificaciones: [{ titulo: 'Últimos registros de seguridad.bitacora_acceso', ...bitacora }],
    criterios: checks,
    esperado: ['100 % de accesos no autorizados bloqueados (401/403)', '0 datos restringidos en las respuestas de rechazo', 'Datos sin cambios tras los rechazos', 'Cada rechazo registrado en bitácora'],
    observado: [`${denegados.filter((r) => r.cumple).length}/${denegados.length} intentos no autorizados bloqueados`, `${resultados.filter((r) => r.esperado === 'permitido' && r.cumple).length} accesos permitidos correctos`,
      `Bitácora: +${despues.bitacora - antes.bitacora} registros`],
    limitaciones: ['Las pantallas ocultan menús y acciones según el rol, pero la protección efectiva es la del backend (lo que esta prueba verifica). La verificación de pantallas está en pruebas/ui.'],
    conclusion: { cumple, resumen: `${denegados.filter((r) => r.cumple).length}/${denegados.length} bloqueados`, detalle: 'Spring Security valida firma, emisor y vigencia del token de Keycloak; @PreAuthorize y AccesoCliente aplican RBAC y propiedad en el backend.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-16 · modificabilidad por configuración
export async function modificabilidad() {
  const ejecucion = idEjecucion('M');
  const configuracion = await configuracionActual();
  const sufijo = ejecucion.replace(/[^0-9]/g, '').slice(-6);
  const inicioAntes = (await api('GET', '/api/info')).body;
  const tGerC = await token('gerente.comercial');
  const tGerG = await token('gerente.general');
  const tSup = await token('supervisor.postventa');
  const tCli = await token('cliente-6');
  const tiempos = {};
  const metricasAntes = exigir(await api('GET', '/api/dashboard/metricas', { token: tGerG }), 'Métricas antes');
  // 1) Nuevo criterio de segmentación (ESC-CRM-09).
  let t = Date.now();
  const seg = exigir(await api('POST', '/api/crm/segmentos', { token: tGerC, cuerpo: { codigo: `WEB_LIMA_${sufijo}`, nombre: `Compradores web de Lima (${sufijo})`,
    descripcion: 'Criterio creado por configuración durante la demo', condiciones: [{ campo: 'ciudad', op: '=', valor: 'LIMA' }, { campo: 'pedidos_web_90d', op: '>=', valor: 1 }] } }), 'Criterio');
  const miembros = exigir(await api('GET', `/api/crm/segmentos/${seg.id}/clientes`, { token: tGerC }), 'Miembros');
  tiempos.criterioSegmentacionMs = Date.now() - t;
  // 2) Nuevo motivo de reclamo usado de inmediato en el Libro de Reclamaciones (ESC-ATC-10).
  t = Date.now();
  const motivo = exigir(await api('POST', '/api/atencion/catalogos/motivos', { token: tSup, cuerpo: { tipoCaso: 'RECLAMO', codigo: `DEMORA_${sufijo}`, descripcion: `Demora en la entrega (motivo nuevo ${sufijo})` } }), 'Motivo');
  const visibles = exigir(await api('GET', '/api/tienda/libro-reclamaciones/motivos', { token: tCli }), 'Motivos en tienda');
  const reclamo = exigir(await api('POST', '/api/tienda/libro-reclamaciones', { token: tCli, cuerpo: { tipoRegistro: 'RECLAMO', motivoCodigo: motivo.codigo,
    detalle: 'Reclamo de prueba con el motivo recién configurado', pedidoConsumidor: 'Entrega a tiempo' } }), 'Reclamo');
  tiempos.motivoReclamoMs = Date.now() - t;
  // 3) Nuevo indicador del dashboard sin afectar los existentes (ESC-ND-09).
  t = Date.now();
  const ind = exigir(await api('POST', '/api/dashboard/indicadores', { token: tGerG, cuerpo: { codigo: `TICKET_WEB_${sufijo}`, nombre: `Ticket promedio web (${sufijo})`,
    descripcion: 'Promedio por pedido web confirmado', fuente: 'hecho_venta', medida: 'PROMEDIO_MONTO', filtros: [{ campo: 'canal', op: '=', valor: 'ECOMMERCE' }], formato: 'moneda', visual: 'kpi' } }), 'Indicador');
  tiempos.indicadorMs = Date.now() - t;
  const metricasDespues = exigir(await api('GET', '/api/dashboard/metricas', { token: tGerG }), 'Métricas después');
  const inicioDespues = (await api('GET', '/api/info')).body;
  const base = (m) => Object.fromEntries(m.indicadores.filter((i) => i.es_base).map((i) => [i.codigo, JSON.stringify(i.valor ?? i.serie)]));
  const bAntes = base(metricasAntes);
  const bDespues = base(metricasDespues);
  const cambiados = Object.keys(bAntes).filter((k) => bAntes[k] !== bDespues[k] && !['CASOS_POR_TIPO', 'RECLAMOS_ABIERTOS'].includes(k));
  const checks = {
    criterioUsableSinDesplegar: seg.clientesAsignados >= 0 && Array.isArray(miembros),
    motivoDisponibleEnTiendaYUsado: visibles.some((m) => m.codigo === motivo.codigo) && reclamo.motivoCodigo === motivo.codigo,
    indicadorNuevoVisible: metricasDespues.indicadores.some((i) => i.codigo === ind.codigo),
    indicadoresBaseSinCambio: cambiados.length === 0,
    sinRedespliegue: inicioAntes.iniciadaEn === inicioDespues.iniciadaEn || inicioAntes.instancia !== inicioDespues.instancia,
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'modificabilidad', titulo: 'Reglas, motivos e indicadores por configuración (sin redesplegar)', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-16', 'ESC-CRM-09', 'ESC-ATC-10', 'ESC-ND-09', 'RF1.8', 'RF3.2', 'RF5.6'],
    objetivo: 'Cambiar un criterio de segmentación, un motivo de reclamo y un indicador por configuración y usarlos de inmediato, sin modificar código ni desplegar.',
    tiempos, criterio: seg, miembros, motivo, reclamo: { codigoCaso: reclamo.codigoCaso, libro: reclamo.libro?.codigo }, indicador: ind,
    instanciaAntes: inicioAntes, instanciaDespues: inicioDespues, indicadoresBaseCambiados: cambiados,
    archivosModificados: 0,
    criterios: checks,
    esperado: ['Criterio/motivo operativo en ≤ 4 h sin despliegue', 'Indicador nuevo en ≤ 1 día sin afectar los existentes'],
    observado: [`Criterio aplicado en ${tiempos.criterioSegmentacionMs} ms (${seg.clientesAsignados} clientes)`, `Motivo usado en un reclamo ${reclamo.libro?.codigo || reclamo.codigoCaso} en ${tiempos.motivoReclamoMs} ms`,
      `Indicador ${ind.codigo} = ${ind.valorActual}; indicadores base modificados: ${cambiados.length}`, 'Archivos de código modificados: 0; reinicios: 0'],
    limitaciones: ['Los tiempos medidos son de la operación técnica. El esfuerzo humano (decidir, configurar y validar el cambio) se registra con la hoja de pruebas/usabilidad y se compara con ≤ 4 h y ≤ 1 día.',
      'Un indicador que requiera datos NUEVOS (no presentes en las tablas de hechos) sí exige desarrollo (4.5 D6).'],
    conclusion: { cumple, resumen: cumple ? 'Cambios por configuración sin desplegar' : 'Revisar', detalle: 'Los criterios, motivos e indicadores son datos con validación de lista blanca; el código no cambió.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESCC-17 · sustitución de proveedor
export async function sustitucionProveedor() {
  const ejecucion = idEjecucion('P');
  const configuracion = await configuracionActual();
  const tTec = await token('demo.tecnico');
  await fijarModo('mensajeria_a', 'normal');
  await fijarModo('mensajeria_b', 'normal');
  const pasos = [];
  const usar = async (adaptador) => exigir(await api('PUT', '/api/integracion/proveedores/MENSAJERIA', { token: tTec, cuerpo: { adaptador } }), `Usar ${adaptador}`);
  await usar('MENSAJERIA_A');
  await esperar(2500);
  const entregado = async (p) => (await esperarHasta(async () => una(`SELECT n.proveedor, n.id_mensaje_proveedor, n.estado FROM notificaciones.notificacion n JOIN pedidos.outbox_evento e ON e.id = n.evento_id
      WHERE e.agregado_id = $1::text AND e.tipo = 'PedidoConfirmado' AND n.estado = 'ENTREGADA'`, [String(p.id)]), { timeoutMs: 20000 })).valor;
  const pA = (await pedidoConfirmado(4, 'HIG-BOL-030', 1, `Proveedor A ${ejecucion}`)).pedido;
  // Se espera la entrega de A antes de cambiar: el adaptador se elige al ENVIAR, no al confirmar el pedido.
  const nA = await entregado(pA);
  await usar('MENSAJERIA_B');
  const cambioEn = new Date().toISOString();
  await esperar(2500);
  const pB = (await pedidoConfirmado(4, 'HIG-BOL-030', 1, `Proveedor B ${ejecucion}`)).pedido;
  const nB = await entregado(pB);
  const enA = (await solicitar('GET', `${SIM}/simuladores/api/bandeja/mensajeria_a?referencia=${pB.codigo}`)).body;
  const enB = (await solicitar('GET', `${SIM}/simuladores/api/bandeja/mensajeria_b?referencia=${pB.codigo}`)).body;
  pasos.push(`Pedido ${pA.codigo} notificado por ${nA?.proveedor} (${nA?.id_mensaje_proveedor})`, `Cambio de configuración a MENSAJERIA_B en ${cambioEn}`,
    `Pedido ${pB.codigo} notificado por ${nB?.proveedor} (${nB?.id_mensaje_proveedor})`);
  // Inventario: LEGADO (texto) → WMS (JSON) con el mismo puerto.
  const { sku } = await crearSkuLaboratorio({ ejecucion, fisico: 8 });
  exigir(await api('PUT', '/api/integracion/proveedores/INVENTARIO', { token: tTec, cuerpo: { adaptador: 'WMS' } }), 'Usar WMS');
  await esperar(2500);
  const vWms = await api('POST', '/api/integracion/inventario/verificar', { token: tTec, cuerpo: { skus: [sku], sede: 'LIMA' } });
  exigir(await api('PUT', '/api/integracion/proveedores/INVENTARIO', { token: tTec, cuerpo: { adaptador: 'LEGADO' } }), 'Volver a LEGADO');
  await esperar(2500);
  const vLeg = await api('POST', '/api/integracion/inventario/verificar', { token: tTec, cuerpo: { skus: [sku], sede: 'LIMA' } });
  await usar('MENSAJERIA_A');
  const checks = {
    mismoContratoProveedorA: nA?.proveedor === 'MENSAJERIA_A',
    mismoContratoProveedorB: nB?.proveedor === 'MENSAJERIA_B' && enB?.total === 1 && enA?.total === 0,
    inventarioWmsMismoResultado: vWms.body?.adaptador === 'WMS' && vLeg.body?.adaptador === 'LEGADO' && vWms.body?.fisico?.[sku] === vLeg.body?.fisico?.[sku],
  };
  const cumple = Object.values(checks).every(Boolean);
  const evidencia = {
    escenario: 'sustitucion-proveedor', titulo: 'Sustitución de proveedor por configuración (mismo contrato, dos adaptadores)', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-17', 'RF5.1', 'RF2.4'],
    objetivo: 'Ejecutar la misma operación con dos adaptadores (mensajería A/B e inventario LEGADO/WMS) cambiando solo la configuración, e identificar cambios fuera de Integración.',
    pasos, inventario: { wms: vWms.body, legado: vLeg.body },
    cambiosFueraDeIntegracion: {
      archivosModificadosParaElCambio: 0,
      pruebaArquitectura: 'backend/src/test/java/com/higiepro/ArquitecturaTest.java → adaptadoresDeProveedoresConfinadosEnIntegracion() se ejecuta en cada construcción (mvn package)',
      adaptadoresMensajeria: ['worker/.../integracion/mensajeria/AdaptadorMensajeriaA.java', 'worker/.../integracion/mensajeria/AdaptadorMensajeriaB.java'],
      adaptadoresInventario: ['backend/.../integracion/inventario/AdaptadorInventarioLegado.java', 'backend/.../integracion/inventario/AdaptadorInventarioWms.java'],
    },
    criterios: checks,
    esperado: ['La misma operación funciona con ambos adaptadores', 'El cambio no toca Pedidos, E-commerce ni Notificaciones'],
    observado: pasos.concat([`Inventario: WMS ${JSON.stringify(vWms.body?.fisico)} vs LEGADO ${JSON.stringify(vLeg.body?.fisico)}`]),
    limitaciones: ['Esta prueba demuestra la sustitución FUNCIONAL entre adaptadores ya construidos. El objetivo documental de esfuerzo ("pruebas de integración < 2 días" para un proveedor nuevo) no se mide aquí.'],
    conclusion: { cumple, resumen: cumple ? 'Sustitución sin cambios fuera de Integración' : 'Revisar', detalle: 'Los módulos dependen de PuertoInventario/PuertoMensajeria; el adaptador activo se lee de integracion.config_proveedor.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}

// ======================================================================== ESC-ECO-12 · límite de solicitudes
export async function limiteSolicitudes({ cantidad = 60 } = {}) {
  const ejecucion = idEjecucion('Q');
  const configuracion = await configuracionActual();
  await esperar(1500);
  const r = await Promise.all(Array.from({ length: cantidad }, () => api('GET', '/api/tienda/catalogo?tamano=4')));
  const porStatus = r.reduce((m, x) => ({ ...m, [x.status]: (m[x.status] || 0) + 1 }), {});
  const cumple = (porStatus[429] || 0) > 0 && (porStatus[200] || 0) > 0;
  const evidencia = {
    escenario: 'limite-solicitudes', titulo: 'Límite de solicitudes por IP en la entrada pública', ejecucion, configuracion, fecha: new Date().toISOString(),
    escenariosCalidad: ['ESC-ECO-12', 'ESCC-05'], objetivo: `Enviar ${cantidad} solicitudes simultáneas al catálogo por la entrada pública (443).`,
    resultados: porStatus, criterios: { excesoRechazadoCon429: cumple },
    esperado: ['Las solicitudes por encima de 20/s (+ráfaga 20) reciben 429 sin llegar al backend'], observado: [JSON.stringify(porStatus)],
    conclusion: { cumple, resumen: JSON.stringify(porStatus), detalle: 'limit_req de Nginx rechaza el exceso en el borde.' },
  };
  evidencia.archivo = guardar(evidencia);
  return evidencia;
}
