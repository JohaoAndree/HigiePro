// Cliente HTTPS con medición de tiempos para el laboratorio. Las solicitudes van por la MISMA entrada (Nginx) y
// las MISMAS rutas de negocio que usan las interfaces; el laboratorio solo las orquesta y mide.
import https from 'node:https';
import http from 'node:http';
import { readFileSync, existsSync } from 'node:fs';
import { randomUUID } from 'node:crypto';

export const PROXY = process.env.LAB_PROXY_URL || 'https://higiepro-proxy';
export const PROXY_INTERNO = process.env.LAB_PROXY_URL_INTERNA || 'https://higiepro-proxy:8443';
const TOKEN_URL = process.env.LAB_KEYCLOAK_TOKEN_URL || `${PROXY}/auth/realms/higiepro/protocol/openid-connect/token`;
const CLIENT_SECRET = process.env.LAB_CLIENT_SECRET || 'pruebas-local-no-usar-en-produccion';
export const CLAVE_DEMO = 'Demo2026!';

let ca;
function leerCa() {
  if (ca === undefined) ca = existsSync('/certs/higiepro-ca.crt') ? readFileSync('/certs/higiepro-ca.crt') : null;
  return ca || undefined;
}

export function nuevoAgente() {
  return new https.Agent({ keepAlive: true, maxSockets: 64, ca: leerCa() });
}
const agentePorDefecto = nuevoAgente();

/** Solicitud HTTP(S) con tiempos en alta resolución. Nunca lanza: devuelve status 0 ante error de red. */
export function solicitar(metodo, url, { token, cuerpo, cabeceras = {}, agente, timeoutMs = 30000 } = {}) {
  const u = new URL(url);
  const esHttps = u.protocol === 'https:';
  const datos = cuerpo === undefined ? undefined : (typeof cuerpo === 'string' ? cuerpo : JSON.stringify(cuerpo));
  const headers = { Accept: 'application/json', 'X-Solicitud-Id': cabeceras['X-Solicitud-Id'] || `lab-${randomUUID()}`, ...cabeceras };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (datos !== undefined) {
    headers['Content-Type'] = headers['Content-Type'] || 'application/json';
    headers['Content-Length'] = Buffer.byteLength(datos);
  }
  const mod = esHttps ? https : http;
  return new Promise((resolve) => {
    const enviadoEnNs = process.hrtime.bigint();
    const enviadoEn = new Date().toISOString();
    const req = mod.request({ hostname: u.hostname, port: u.port || (esHttps ? 443 : 80), path: u.pathname + u.search, method: metodo, headers,
      agent: agente || (esHttps ? agentePorDefecto : undefined), timeout: timeoutMs, servername: esHttps ? 'localhost' : undefined }, (res) => {
      let texto = '';
      res.setEncoding('utf8');
      res.on('data', (c) => { texto += c; });
      res.on('end', () => {
        const fin = process.hrtime.bigint();
        let body = texto;
        try { body = texto ? JSON.parse(texto) : null; } catch { /* no es JSON */ }
        resolve({ metodo, url: u.pathname + u.search, status: res.statusCode, body, ms: Number(fin - enviadoEnNs) / 1e6, enviadoEn, enviadoEnNs,
          instancia: res.headers['x-instancia'] || null, upstream: res.headers['x-upstream'] || null,
          recibidoEnMicros: res.headers['x-recibido-en'] ? Number(res.headers['x-recibido-en']) : null, solicitudId: headers['X-Solicitud-Id'] });
      });
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', (e) => resolve({ metodo, url: u.pathname + u.search, status: 0, error: e.message, ms: Number(process.hrtime.bigint() - enviadoEnNs) / 1e6,
      enviadoEn, enviadoEnNs, instancia: null, solicitudId: headers['X-Solicitud-Id'] }));
    if (datos !== undefined) req.write(datos);
    req.end();
  });
}

export const api = (metodo, ruta, opciones) => solicitar(metodo, `${PROXY}${ruta}`, opciones);
export const apiInterna = (metodo, ruta, opciones) => solicitar(metodo, `${PROXY_INTERNO}${ruta}`, opciones);

// ------------------------------------------------------------------ tokens de las cuentas de demostración
const tokens = new Map();
export async function token(usuario) {
  const t = tokens.get(usuario);
  if (t && t.expira > Date.now() + 60_000) return t.valor;
  const form = new URLSearchParams({ grant_type: 'password', client_id: 'higiepro-pruebas', client_secret: CLIENT_SECRET, username: usuario, password: CLAVE_DEMO, scope: 'openid' });
  const r = await solicitar('POST', TOKEN_URL, { cuerpo: form.toString(), cabeceras: { 'Content-Type': 'application/x-www-form-urlencoded' } });
  if (r.status !== 200) throw new Error(`No se obtuvo token para ${usuario}: HTTP ${r.status} ${JSON.stringify(r.body).slice(0, 200)}`);
  tokens.set(usuario, { valor: r.body.access_token, expira: Date.now() + r.body.expires_in * 1000 });
  return r.body.access_token;
}

/** Exige un 2xx; si no, lanza un error legible con el código de negocio devuelto. */
export function exigir(r, paso) {
  if (r.status >= 200 && r.status < 300) return r.body;
  const det = r.body && typeof r.body === 'object' ? `${r.body.codigo || ''} ${r.body.mensaje || ''}` : String(r.body || r.error || '');
  throw new Error(`${paso}: HTTP ${r.status} ${det}`.trim());
}

/** Barrera de inicio común: todos los participantes preparan su solicitud y salen en el mismo instante. */
export async function conBarrera(participantes) {
  let liberar;
  const barrera = new Promise((r) => { liberar = r; });
  let listos = 0;
  const todosListos = new Promise((r) => {
    participantes.forEach((p) => {
      p._listo = () => { listos++; if (listos === participantes.length) r(); };
    });
  });
  const ejecuciones = participantes.map(async (p) => {
    const preparado = await p.preparar();
    p._listo();
    await barrera;
    const salidaNs = process.hrtime.bigint();
    const r = await preparado();
    return { nombre: p.nombre, salidaNs, ...r };
  });
  await todosListos;
  const liberadoNs = process.hrtime.bigint();
  liberar();
  const resultados = await Promise.all(ejecuciones);
  const salidas = resultados.map((r) => r.salidaNs);
  const min = salidas.reduce((a, b) => (a < b ? a : b));
  const max = salidas.reduce((a, b) => (a > b ? a : b));
  const recibidos = resultados.map((r) => r.recibidoEnMicros).filter(Boolean);
  return {
    resultados: resultados.map((r) => ({ ...r, salidaNs: undefined, enviadoEnNs: undefined, desfaseSalidaMicros: Number(r.salidaNs - min) / 1000 })),
    barrera: {
      participantes: participantes.length,
      liberadaEn: new Date().toISOString(),
      dispersionSalidaMicros: Number(max - min) / 1000,
      dispersionRecepcionServidorMicros: recibidos.length > 1 ? Math.max(...recibidos) - Math.min(...recibidos) : null,
      esperaTrasLiberarMicros: Number(min - liberadoNs) / 1000,
    },
  };
}

export const esperar = (ms) => new Promise((r) => setTimeout(r, ms));

export async function esperarHasta(condicion, { timeoutMs = 20000, intervaloMs = 500 } = {}) {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    const v = await condicion();
    if (v) return { valor: v, ms: Date.now() - t0 };
    await esperar(intervaloMs);
  }
  return { valor: null, ms: Date.now() - t0, agotado: true };
}

export function percentil(valores, p) {
  if (!valores.length) return null;
  const v = [...valores].sort((a, b) => a - b);
  const i = Math.min(v.length - 1, Math.ceil((p / 100) * v.length) - 1);
  return Math.round(v[Math.max(0, i)] * 10) / 10;
}

export function resumenSolicitud(r) {
  return { metodo: r.metodo, ruta: r.url, status: r.status, ms: Math.round(r.ms * 10) / 10, instancia: r.instancia, solicitudId: r.solicitudId,
    codigo: r.body && typeof r.body === 'object' ? r.body.codigo || r.body.resultado : undefined };
}
