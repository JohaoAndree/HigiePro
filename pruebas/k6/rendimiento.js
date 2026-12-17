// HigiePro · prueba de carga con k6 (configuración CONCURRENCIA Y CARGA).
// Se ejecuta desde la raíz del repositorio con:  .\demo.ps1 carga -Vus 20 -Duracion 60s
// Puertos Nginx: :8443 es el listener interno para k6/laboratorio (mismas rutas y réplicas, sin limit_req);
// :443 es la entrada pública HTTPS (con limit_req 20 r/s, V-03). Las escrituras (checkout /api/tienda/checkout y pedidos) usan Idempotency-Key.
// Umbrales = medidas de 3.5 (ESCC-01 y ESCC-02): catálogo/búsquedas ≤ 2 s p95; ficha, historial y dashboard ≤ 3 s p95; registros ≤ 3 s p95.
// La carga (usuarios virtuales, pausas y duración) es un SUPUESTO de implementación: el documento no cuantifica el "horario pico".
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'https://higiepro-proxy:8443';
const TOKEN_URL = __ENV.TOKEN_URL || `${BASE}/auth/realms/higiepro/protocol/openid-connect/token`;
const SECRETO = __ENV.CLIENT_SECRET || 'pruebas-local-no-usar-en-produccion';
const VUS = Number(__ENV.VUS || 20);
const DURACION = __ENV.DURACION || '60s';
const CONFIGURACION = __ENV.CONFIGURACION || 'NORMAL';
const SALIDA = __ENV.EVIDENCIA_BASE || '/evidencias/k6';
const REGISTROS_POR_SEGUNDO = Number(__ENV.REGISTROS_POR_SEGUNDO || 2);

const VUS_TIENDA = Math.max(1, Math.round(VUS / 2));
const VUS_BACKOFFICE = Math.max(1, VUS - VUS_TIENDA);

// Operación medida → escenario de calidad y umbral (ms) del p95.
const OPERACIONES = [
  { op: 'catalogo', esc: 'ESC-ECO-01', escc: 'ESCC-01', umbral: 2000, texto: 'Catálogo de la tienda (página y categoría)' },
  { op: 'busqueda_catalogo', esc: 'ESC-ECO-02', escc: 'ESCC-01', umbral: 2000, texto: 'Búsqueda en el catálogo' },
  { op: 'producto', esc: 'ESC-ECO-01', escc: 'ESCC-01', umbral: 2000, texto: 'Detalle de producto (precio y stock sin caché)' },
  { op: 'busqueda_clientes', esc: 'ESC-CRM-01', escc: 'ESCC-01', umbral: 2000, texto: 'Búsqueda de clientes (CRM)' },
  { op: 'ficha_cliente', esc: 'ESC-CRM-02', escc: 'ESCC-01', umbral: 3000, texto: 'Ficha consolidada del cliente' },
  { op: 'detalle_pedido', esc: 'ESC-PED-02', escc: 'ESCC-01', umbral: 2000, texto: 'Detalle de pedido' },
  { op: 'historial_atencion', esc: 'ESC-ATC-02', escc: 'ESCC-01', umbral: 3000, texto: 'Historial de atención del cliente' },
  { op: 'dashboard', esc: 'ESC-ND-02', escc: 'ESCC-01', umbral: 3000, texto: 'Dashboard general (indicadores)' },
  { op: 'registro_pedido', esc: 'ESC-PED-01', escc: 'ESCC-02', umbral: 3000, texto: 'Registro de pedido B2B' },
  { op: 'registro_caso', esc: 'ESC-ATC-01', escc: 'ESCC-02', umbral: 3000, texto: 'Registro de caso de atención' },
];

const umbrales = { http_req_failed: ['rate<0.01'], checks: ['rate>0.99'] };
for (const o of OPERACIONES) {
  umbrales[`http_req_duration{op:${o.op}}`] = [`p(95)<${o.umbral}`];
  umbrales[`http_req_failed{op:${o.op}}`] = ['rate<0.01'];
}

export const options = {
  insecureSkipTLSVerify: true,
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)', 'count'],
  setupTimeout: '120s',
  scenarios: {
    tienda: { executor: 'constant-vus', vus: VUS_TIENDA, duration: DURACION, exec: 'tienda', gracefulStop: '10s' },
    backoffice: { executor: 'constant-vus', vus: VUS_BACKOFFICE, duration: DURACION, exec: 'backoffice', gracefulStop: '10s' },
    registro: { executor: 'constant-arrival-rate', rate: REGISTROS_POR_SEGUNDO, timeUnit: '1s', duration: DURACION,
      preAllocatedVUs: 4, maxVUs: 12, exec: 'registro', gracefulStop: '10s' },
  },
  thresholds: umbrales,
};

const elegir = (lista) => lista[Math.floor(Math.random() * lista.length)];
const pausa = () => sleep(0.5 + Math.random()); // 0,5–1,5 s de "tiempo de lectura" por acción

function token(usuario) {
  const r = http.post(TOKEN_URL, { grant_type: 'password', client_id: 'higiepro-pruebas', client_secret: SECRETO, username: usuario, password: 'Demo2026!' },
    { tags: { op: 'token' } });
  if (r.status !== 200) throw new Error(`Token de ${usuario}: HTTP ${r.status}`);
  return r.json('access_token');
}
// Sintaxis conservadora: el motor JS de k6 0.50 no acepta spread de objetos, ?? ni ?.
const conCab = (t, op) => ({ headers: { Authorization: 'Bearer ' + t, 'Content-Type': 'application/json' }, tags: { op: op } });
const conCabIdem = (t, op, clave) => ({ headers: { Authorization: 'Bearer ' + t, 'Content-Type': 'application/json', 'Idempotency-Key': clave }, tags: { op: op } });
const rellenar = (s, n) => (String(s).length >= n ? String(s) : (new Array(n + 1).join(' ') + s).slice(-n));
const ajustar = (s, n) => (String(s).length >= n ? String(s) : (s + new Array(n + 1).join(' ')).slice(0, n));
const unicos = (lista) => lista.filter((x, i) => lista.indexOf(x) === i);

export function setup() {
  const t = { comercial: token('ejecutivo.lima'), atencion: token('atencion.lima'), gerencia: token('gerente.general') };
  const cat = http.get(`${BASE}/api/tienda/catalogo?tamano=100`, { tags: { op: 'preparacion' } }).json();
  const categorias = http.get(`${BASE}/api/tienda/categorias`, { tags: { op: 'preparacion' } }).json().map((c) => c.categoria);
  const carga = http.get(`${BASE}/api/crm/clientes?q=de%20carga&tamano=100`, conCab(t.comercial, 'preparacion')).json();
  const historia = http.get(`${BASE}/api/crm/clientes?tamano=50`, conCab(t.comercial, 'preparacion')).json();
  const pedidos = http.get(`${BASE}/api/pedidos?tamano=100`, conCab(t.comercial, 'preparacion')).json();
  const clientesCarga = (carga.items || []).filter((c) => c.estado === 'ACTIVO' && String(c.codigo).startsWith('CARGA-')).map((c) => c.id);
  return {
    t,
    categorias,
    skus: (cat.items || []).map((p) => p.sku),
    clientes: (historia.items || []).map((c) => c.id).concat(clientesCarga),
    clientesCarga,
    pedidos: (pedidos.items || []).map((p) => p.id),
    semillaDeCarga: clientesCarga.length > 0,
    totalesBase: { productosPublicados: cat.total, clientes: historia.total, pedidos: pedidos.total },
  };
}

const TERMINOS_CATALOGO = ['jabón', 'gel', 'papel', 'desinfectante', 'lejía', 'guantes', 'surtido 01', 'detergente', 'cera', 'bolsas'];
const TERMINOS_CLIENTES = ['clínica', 'hotel', 'colegio', 'brillo', 'ramos', 'huamán', 'de carga 01', 'distribuidora', 'persona de carga', 'servicios'];

export function tienda(d) {
  const sede = Math.random() < 0.75 ? 'LIMA' : 'AREQUIPA';
  const r = Math.random();
  if (r < 0.45) {
    const categoria = Math.random() < 0.5 ? `&categoria=${encodeURIComponent(elegir(d.categorias))}` : '';
    const res = http.get(`${BASE}/api/tienda/catalogo?sede=${sede}&pagina=${Math.floor(Math.random() * 5)}&tamano=12${categoria}`, { tags: { op: 'catalogo' } });
    check(res, { 'catálogo 200': (x) => x.status === 200 });
  } else if (r < 0.8) {
    const res = http.get(`${BASE}/api/tienda/catalogo?sede=${sede}&q=${encodeURIComponent(elegir(TERMINOS_CATALOGO))}&tamano=12`, { tags: { op: 'busqueda_catalogo' } });
    check(res, { 'búsqueda 200': (x) => x.status === 200 });
  } else {
    const res = http.get(`${BASE}/api/tienda/productos/${elegir(d.skus)}?sede=${sede}`, { tags: { op: 'producto' } });
    check(res, { 'producto 200': (x) => x.status === 200 });
  }
  pausa();
}

export function backoffice(d) {
  const r = Math.random();
  if (r < 0.25) {
    const res = http.get(`${BASE}/api/crm/clientes?q=${encodeURIComponent(elegir(TERMINOS_CLIENTES))}&tamano=20`, conCab(d.t.comercial, 'busqueda_clientes'));
    check(res, { 'búsqueda clientes 200': (x) => x.status === 200 });
  } else if (r < 0.5) {
    const res = http.get(`${BASE}/api/crm/clientes/${elegir(d.clientes)}`, conCab(d.t.comercial, 'ficha_cliente'));
    check(res, { 'ficha 200': (x) => x.status === 200 });
  } else if (r < 0.7) {
    const res = http.get(`${BASE}/api/pedidos/${elegir(d.pedidos)}`, conCab(d.t.comercial, 'detalle_pedido'));
    check(res, { 'pedido 200': (x) => x.status === 200 });
  } else if (r < 0.88) {
    const res = http.get(`${BASE}/api/atencion/casos?clienteId=${elegir(d.clientes)}&tamano=20`, conCab(d.t.atencion, 'historial_atencion'));
    check(res, { 'historial 200': (x) => x.status === 200 });
  } else {
    const res = http.get(`${BASE}/api/dashboard/metricas?desde=2026-01-01&hasta=2026-12-31`, conCab(d.t.gerencia, 'dashboard'));
    check(res, { 'dashboard 200': (x) => x.status === 200 });
  }
  pausa();
}

// Registros de escritura SOLO sobre clientes de la semilla de carga, para no alterar la historia de la demo.
export function registro(d) {
  if (!d.semillaDeCarga) return;
  const cliente = elegir(d.clientesCarga);
  if (Math.random() < 0.5) {
    const sku = 'CARGA-' + ('0000' + (1 + Math.floor(Math.random() * 2000))).slice(-5);
    const clave = 'k6-' + __VU + '-' + __ITER + '-' + Date.now();
    const res = http.post(`${BASE}/api/pedidos`, JSON.stringify({ clienteId: cliente, sede: 'LIMA', canal: 'B2B', observacion: 'Pedido de prueba de carga (k6)',
      lineas: [{ sku, cantidad: 1 + Math.floor(Math.random() * 3) }] }), conCabIdem(d.t.comercial, 'registro_pedido', clave));
    check(res, { 'pedido registrado 200/201': (x) => x.status === 200 || x.status === 201 });
  } else {
    const res = http.post(`${BASE}/api/atencion/casos`, JSON.stringify({ tipoCaso: 'CONSULTA', clienteId: cliente, motivoCodigo: elegir(['PRECIOS', 'DISPONIBILIDAD', 'FICHA_TECNICA']),
      descripcion: 'Consulta registrada por la prueba de carga (k6)', prioridad: 'BAJA', canal: 'TELEFONO' }), conCab(d.t.atencion, 'registro_caso'));
    check(res, { 'caso registrado 200/201': (x) => x.status === 200 || x.status === 201 });
  }
}

// ------------------------------------------------------------------ informe (JSON para el laboratorio y Markdown legible)
function valor(m, clave) {
  return m && m.values && m.values[clave] !== undefined ? m.values[clave] : null;
}

export function handleSummary(data) {
  const filas = OPERACIONES.map((o) => {
    const dur = data.metrics[`http_req_duration{op:${o.op}}`];
    const fal = data.metrics[`http_req_failed{op:${o.op}}`];
    const p95 = valor(dur, 'p(95)');
    const n = valor(dur, 'count') || 0;
    const tasaFallas = valor(fal, 'rate');
    return {
      operacion: o.op, descripcion: o.texto, escenario: o.esc, escenarioCalidad: o.escc, umbralP95Ms: o.umbral, solicitudes: n,
      p50Ms: valor(dur, 'med'), p95Ms: p95, p99Ms: valor(dur, 'p(99)'), maxMs: valor(dur, 'max'), tasaFallas,
      cumple: n > 0 ? p95 !== null && p95 < o.umbral && (tasaFallas === null || tasaFallas < 0.01) : null,
    };
  });
  const medidas = filas.filter((f) => f.solicitudes > 0);
  const global = {
    solicitudes: valor(data.metrics.http_reqs, 'count'),
    porSegundo: valor(data.metrics.http_reqs, 'rate'),
    tasaFallas: valor(data.metrics.http_req_failed, 'rate'),
    checks: valor(data.metrics.checks, 'rate'),
    p95Ms: valor(data.metrics.http_req_duration, 'p(95)'),
  };
  const cumple = medidas.length > 0 && medidas.every((f) => f.cumple) && (global.tasaFallas === null ? 0 : global.tasaFallas) < 0.01;
  const ahora = new Date().toISOString();
  const informe = {
    escenario: 'carga-k6', titulo: `Prueba de carga k6 (${VUS} usuarios virtuales, ${DURACION}) · ${CONFIGURACION}`,
    configuracion: CONFIGURACION, fecha: ahora,
    escenariosCalidad: ['ESCC-01', 'ESCC-02'].concat(unicos(OPERACIONES.map((o) => o.esc))),
    objetivo: 'Medir el p95 de las consultas y registros de 3.5 (ESCC-01 y ESCC-02) con tráfico concurrente de tienda y back-office.',
    parametros: {
      usuariosVirtuales: VUS, tienda: VUS_TIENDA, backoffice: VUS_BACKOFFICE, registrosPorSegundo: REGISTROS_POR_SEGUNDO, duracion: DURACION,
      pausaEntreAccionesS: '0,5–1,5 (aleatoria)', entrada: `${BASE} (Nginx interno, sin limit_req)`,
      semillaDeCarga: data.setup_data ? data.setup_data.semillaDeCarga : null, volumenBase: data.setup_data ? data.setup_data.totalesBase : null,
    },
    resultados: filas, global,
    esperado: OPERACIONES.map((o) => `${o.esc} · ${o.texto}: p95 < ${o.umbral / 1000} s`),
    observado: medidas.map((f) => `${f.escenario} ${f.descripcion}: p95 ${Math.round(f.p95Ms)} ms (n=${f.solicitudes}, fallas ${((f.tasaFallas || 0) * 100).toFixed(2)} %)`),
    limitaciones: [
      'Mide el tiempo del servidor y la red local (http_req_duration), no el tiempo de visualización en el navegador: ese se mide aparte con Playwright.',
      'La carga es un supuesto de implementación (el documento no fija usuarios concurrentes del horario pico); repita con otros valores de -Vus para ver la tendencia.',
      'Resultados de una sola PC (ver README: CPU, RAM y recursos de Docker Desktop); no equivalen a un entorno productivo.',
    ],
    conclusion: { cumple, resumen: `${medidas.filter((f) => f.cumple).length}/${medidas.length} operaciones dentro del umbral; fallas ${((global.tasaFallas || 0) * 100).toFixed(2)} %` },
  };
  const md = [
    `# ${informe.titulo}`, '', `Fecha: ${ahora} · Entrada: ${BASE} · Semilla de carga: ${informe.parametros.semillaDeCarga ? 'sí' : 'no'}`, '',
    '| Escenario | Operación | n | p50 (ms) | p95 (ms) | Umbral p95 | Fallas | Cumple |', '|---|---|---:|---:|---:|---:|---:|---|',
    ...filas.map((f) => `| ${f.escenario} | ${f.descripcion} | ${f.solicitudes} | ${f.p50Ms === null ? '—' : Math.round(f.p50Ms)} | ${f.p95Ms === null ? '—' : Math.round(f.p95Ms)} | ${f.umbralP95Ms} | ${f.tasaFallas === null ? '—' : (f.tasaFallas * 100).toFixed(2) + ' %'} | ${f.cumple === null ? 'sin datos' : f.cumple ? 'sí' : 'NO'} |`),
    '', `Total: ${global.solicitudes} solicitudes (${(global.porSegundo || 0).toFixed(1)}/s), fallas ${((global.tasaFallas || 0) * 100).toFixed(2)} %.`,
    '', '**Limitaciones:**', ...informe.limitaciones.map((l) => `- ${l}`), '',
  ].join('\n');
  const texto = [`\n${informe.titulo}`, ...filas.map((f) => `  ${f.cumple === null ? '·' : f.cumple ? '✓' : '✗'} ${ajustar(f.escenario, 11)} ${ajustar(f.descripcion, 46)} p95 ${f.p95Ms === null ? '—' : rellenar(Math.round(f.p95Ms), 5) + ' ms'}  (umbral ${f.umbralP95Ms} ms, n=${f.solicitudes})`),
    `  Total ${global.solicitudes} solicitudes · fallas ${((global.tasaFallas || 0) * 100).toFixed(2)} % · ${cumple ? 'CUMPLE' : 'NO CUMPLE'}`,
    `  Informe: ${SALIDA}_carga-k6.json y ${SALIDA}_carga-k6.md\n`].join('\n');
  return { [`${SALIDA}_carga-k6.json`]: JSON.stringify(informe, null, 2), [`${SALIDA}_carga-k6.md`]: md, stdout: texto };
}
