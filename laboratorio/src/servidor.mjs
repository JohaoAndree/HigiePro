// higiepro-laboratorio: controles técnicos de la demo. Solo rol DEMO_TECNICO (token de Keycloak) y solo entorno local.
// Ejecuta mecanismos REALES (API de negocio, simuladores, Docker del proyecto) y guarda evidencia de cada ejecución.
import http from 'node:http';
import { createRemoteJWKSet, jwtVerify } from 'jose';
import { api, token, exigir, solicitar } from './http.mjs';
import { una } from './bd.mjs';
import * as docker from './docker.mjs';
import * as evidencias from './evidencias.mjs';
import { SIM, fijarModo, configuracionActual } from './preparacion.mjs';
import * as integridad from './escenarios-integridad.mjs';
import * as operacion from './escenarios-operacion.mjs';
import * as funcionales from './escenarios-funcionales.mjs';

const JWKS = createRemoteJWKSet(new URL(process.env.LAB_JWKS_URL || 'http://higiepro-auth:8080/auth/realms/higiepro/protocol/openid-connect/certs'));
const ISSUER = process.env.LAB_JWT_ISSUER || 'https://localhost/auth/realms/higiepro';

const ESCENARIOS = {
  'carrera': (p) => integridad.carrera({ lineaExtraSinStock: false, ...p }),
  'carrera-linea-sin-stock': (p) => integridad.carrera({ ...p, lineaExtraSinStock: true }),
  'idempotencia': () => integridad.idempotencia(),
  'edicion-concurrente': () => integridad.edicionConcurrente(),
  'revalidacion-checkout': () => integridad.revalidacionCheckout(),
  'trazabilidad': () => integridad.trazabilidad(),
  'atencion-y-crm': () => integridad.atencionYCrm(),
  'recorrido-funcional': () => funcionales.recorridoFuncional(),
  'resiliencia': (p) => operacion.resiliencia(p),
  'notificaciones': (p) => operacion.notificaciones(p),
  'alta-disponibilidad': (p) => operacion.altaDisponibilidad(p),
  'inventario-legado': (p) => operacion.inventarioLegado(p),
  'seguridad': () => operacion.seguridad(),
  'modificabilidad': () => operacion.modificabilidad(),
  'sustitucion-proveedor': () => operacion.sustitucionProveedor(),
  'limite-solicitudes': (p) => operacion.limiteSolicitudes(p),
};

let enCurso = null;

async function autenticar(req) {
  const h = req.headers.authorization || '';
  if (!h.startsWith('Bearer ')) return { error: 401 };
  try {
    const { payload } = await jwtVerify(h.slice(7), JWKS, { issuer: ISSUER });
    const roles = payload.realm_access?.roles || [];
    if (!roles.includes('DEMO_TECNICO')) return { error: 403, usuario: payload.preferred_username };
    return { usuario: payload.preferred_username };
  } catch (e) {
    return { error: 401, motivo: e.message };
  }
}

function json(res, status, cuerpo) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(cuerpo));
}

function leer(req) {
  return new Promise((resolve) => {
    let d = '';
    req.on('data', (c) => { d += c; });
    req.on('end', () => {
      try { resolve(d ? JSON.parse(d) : {}); } catch { resolve({}); }
    });
  });
}

async function estado() {
  const r = { generadoEn: new Date().toISOString(), configuracion: await configuracionActual() };
  try { r.contenedores = await docker.contenedores(); } catch (e) { r.contenedores = { error: e.message }; }
  r.simuladores = (await solicitar('GET', `${SIM}/simuladores/api/estado`)).body;
  r.worker = (await solicitar('GET', 'http://higiepro-worker:8081/estado', { timeoutMs: 3000 })).body;
  r.replicas = {};
  for (const [n, ip] of [['backend-1', '172.28.0.10'], ['backend-2', '172.28.0.11']]) {
    const x = await solicitar('GET', `http://${ip}:8080/api/info`, { timeoutMs: 1500 });
    r.replicas[n] = x.status === 200 ? x.body : { estado: 'sin respuesta', error: x.error || x.status };
  }
  try {
    const tTec = await token('demo.tecnico');
    r.integracion = (await api('GET', '/api/integracion/estado', { token: tTec })).body;
  } catch (e) { r.integracion = { error: e.message }; }
  r.fuentes = await una(`SELECT json_agg(json_build_object('fuente', fuente, 'estado', estado, 'detalle', detalle, 'actualizado_en', actualizado_en) ORDER BY fuente) AS f FROM dashboard.estado_fuente`).then((x) => x.f).catch(() => null);
  r.escenarioEnCurso = enCurso;
  r.evidencias = evidencias.listar(15);
  return r;
}

async function recuperar() {
  const acciones = [];
  acciones.push({ simuladores: (await solicitar('POST', `${SIM}/simuladores/api/recuperar`)).status });
  const tTec = await token('demo.tecnico');
  for (const [servicio, adaptador] of [['MENSAJERIA', 'MENSAJERIA_A'], ['INVENTARIO', 'LEGADO']]) {
    acciones.push({ servicio, adaptador, status: (await api('PUT', `/api/integracion/proveedores/${servicio}`, { token: tTec, cuerpo: { adaptador } })).status });
  }
  acciones.push({ reloj: (await api('PUT', '/api/integracion/parametros/RELOJ_FACTOR', { token: tTec, cuerpo: { valor: '1' } })).status });
  try {
    for (const c of await docker.contenedores()) {
      if (['higiepro-backend-1', 'higiepro-backend-2', 'higiepro-worker'].includes(c.servicio) && c.estado !== 'running') {
        acciones.push(await docker.iniciar(c.servicio));
      }
    }
  } catch (e) { acciones.push({ docker: e.message }); }
  return acciones;
}

const servidor = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://x');
  const ruta = url.pathname;
  if (ruta === '/lab/salud') return json(res, 200, { ok: true });
  if (!ruta.startsWith('/lab/api/')) return json(res, 404, { error: 'no encontrado' });
  const auth = await autenticar(req);
  if (auth.error) return json(res, auth.error, { codigo: auth.error === 401 ? 'NO_AUTENTICADO' : 'ACCESO_DENEGADO', mensaje: 'El laboratorio requiere el rol DEMO_TECNICO' });
  try {
    if (ruta === '/lab/api/estado' && req.method === 'GET') return json(res, 200, await estado());
    if (ruta === '/lab/api/evidencias' && req.method === 'GET') return json(res, 200, evidencias.listar(100));
    if (ruta === '/lab/api/evidencias/archivo' && req.method === 'GET') {
      const e = evidencias.leer(url.searchParams.get('ruta') || '');
      return e ? json(res, 200, e) : json(res, 404, { error: 'no existe' });
    }
    if (ruta === '/lab/api/recuperar' && req.method === 'POST') return json(res, 200, { acciones: await recuperar() });
    if (ruta === '/lab/api/nueva-ejecucion' && req.method === 'POST') {
      const acciones = await recuperar();
      await solicitar('POST', `${SIM}/simuladores/api/metricas/reiniciar`);
      const conteos = await una(`SELECT (SELECT count(*) FROM pedidos.pedido)::int AS pedidos, (SELECT count(*) FROM crm.cliente)::int AS clientes,
          (SELECT count(*) FROM atencion.caso_atencion)::int AS casos, (SELECT count(*) FROM notificaciones.notificacion)::int AS notificaciones`);
      const ev = { escenario: 'preparacion-ejecucion', titulo: 'Preparación de una ejecución nueva (sin borrar datos previos)', ejecucion: evidencias.idEjecucion('X'),
        configuracion: await configuracionActual(), fecha: new Date().toISOString(), acciones, estadoInicial: conteos,
        conclusion: { cumple: true, resumen: 'Entorno restablecido; los datos previos se conservan', detalle: 'Cada escenario crea SKUs, claves y clientes nuevos con el id de su ejecución.' } };
      ev.archivo = evidencias.guardar(ev);
      return json(res, 200, ev);
    }
    if (ruta === '/lab/api/proveedores/modo' && req.method === 'POST') {
      const b = await leer(req);
      return json(res, 200, await fijarModo(b.proveedor, b.modo, b.retardoMs));
    }
    if (ruta === '/lab/api/proveedores/adaptador' && req.method === 'POST') {
      const b = await leer(req);
      const tTec = await token('demo.tecnico');
      return json(res, 200, exigir(await api('PUT', `/api/integracion/proveedores/${b.servicio}`, { token: tTec, cuerpo: { adaptador: b.adaptador } }), 'Adaptador'));
    }
    if (ruta === '/lab/api/reloj' && req.method === 'POST') {
      const b = await leer(req);
      const tTec = await token('demo.tecnico');
      return json(res, 200, exigir(await api('PUT', '/api/integracion/parametros/RELOJ_FACTOR', { token: tTec, cuerpo: { valor: String(b.factor || 1) } }), 'Reloj'));
    }
    const mRep = ruta.match(/^\/lab\/api\/replicas\/(higiepro-backend-1|higiepro-backend-2|higiepro-worker)\/(detener|matar|iniciar)$/);
    if (mRep && req.method === 'POST') {
      return json(res, 200, mRep[2] === 'iniciar' ? await docker.iniciar(mRep[1]) : await docker.detener(mRep[1], mRep[2]));
    }
    const mEsc = ruta.match(/^\/lab\/api\/escenarios\/([a-z-]+)$/);
    if (mEsc && req.method === 'POST') {
      const fn = ESCENARIOS[mEsc[1]];
      if (!fn) return json(res, 404, { error: 'Escenario desconocido', disponibles: Object.keys(ESCENARIOS) });
      if (enCurso) return json(res, 409, { codigo: 'ESCENARIO_EN_CURSO', mensaje: `Ya se ejecuta "${enCurso.nombre}" desde ${enCurso.desde}` });
      const params = await leer(req);
      enCurso = { nombre: mEsc[1], desde: new Date().toISOString(), por: auth.usuario };
      const t0 = Date.now();
      try {
        const resultado = await fn(params);
        return json(res, 200, { ...resultado, duracionEscenarioMs: Date.now() - t0 });
      } finally {
        enCurso = null;
      }
    }
    json(res, 404, { error: 'ruta no encontrada' });
  } catch (e) {
    console.error('[laboratorio]', e);
    json(res, 500, { codigo: 'ERROR_LABORATORIO', mensaje: e.message });
  }
});

servidor.requestTimeout = 0;
servidor.headersTimeout = 60_000;
servidor.listen(7400, '0.0.0.0', () => console.log('[laboratorio] escuchando en :7400 (/lab/api/*)'));
