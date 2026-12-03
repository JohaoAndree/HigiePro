// SIMULADORES LOCALES de sistemas externos para la demo HigiePro (NO son sistemas reales).
// Cada proveedor escucha en su propio puerto y admite los modos: normal | lento | caido.
//   caido  → el puerto se CIERRA (conexión rechazada, como un servicio detenido).
//   lento  → responde tras un retardo configurable (por defecto 3,5 s > timeout de 2–3 s del cliente).
import http from 'node:http';
import https from 'node:https';
import crypto from 'node:crypto';
import { readFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const aqui = dirname(fileURLToPath(import.meta.url));
const ahora = () => new Date().toISOString();
const SECRETO = process.env.PASARELA_SECRETO || 'secreto-pasarela-ficticia-local';
const CALLBACK_URL = process.env.PASARELA_CALLBACK_URL || 'https://higiepro-proxy/api/pagos/callback';

// ------------------------------------------------------------------ estado en memoria
const estado = {
  iniciadoEn: ahora(),
  stock: new Map(),
  bandejas: { mensajeria_a: [], mensajeria_b: [] },
  comprobantes: [],
  pagos: new Map(),
  eventos: [],
  metricas: {},
};

const inicial = JSON.parse(readFileSync(join(aqui, '..', 'datos', 'inventario-inicial.json'), 'utf8'));
for (const sede of ['LIMA', 'AREQUIPA']) {
  for (const [sku, cant] of Object.entries(inicial[sede])) estado.stock.set(`${sku}|${sede}`, cant);
}
const SEDE_ALMACEN = { LIM: 'LIMA', AQP: 'AREQUIPA' };

function stockDe(sku, sede) {
  const k = `${sku}|${sede}`;
  if (estado.stock.has(k)) return estado.stock.get(k);
  if (sku.startsWith('CARGA-')) { // semilla de carga reproducible: stock determinista
    const n = parseInt(sku.replace(/\D/g, ''), 10) || 1;
    const v = 40 + ((n * 37) % 160);
    estado.stock.set(k, v);
    return v;
  }
  return undefined;
}

function metrica(nombre) {
  if (!estado.metricas[nombre]) estado.metricas[nombre] = { enCurso: 0, maximoConcurrente: 0, total: 0, desde: ahora() };
  return estado.metricas[nombre];
}

// ------------------------------------------------------------------ utilidades HTTP
function leerCuerpo(req) {
  return new Promise((resolve) => {
    let datos = '';
    req.on('data', (c) => { datos += c; });
    req.on('end', () => resolve(datos));
  });
}
function json(res, status, obj, extra = {}) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'X-Simulador': 'true', ...extra });
  res.end(JSON.stringify(obj));
}
function texto(res, status, s, tipo = 'text/plain; charset=utf-8') {
  res.writeHead(status, { 'Content-Type': tipo, 'X-Simulador': 'true' });
  res.end(s);
}
const esperar = (ms) => new Promise((r) => setTimeout(r, ms));

// ------------------------------------------------------------------ proveedores con modo
class Proveedor {
  constructor(clave, nombre, puerto, manejador) {
    this.clave = clave;
    this.nombre = nombre;
    this.puerto = puerto;
    this.manejador = manejador;
    this.modo = 'normal';
    this.retardoMs = 3500;
    this.servidor = null;
    this.sockets = new Set();
  }
  escuchar() {
    if (this.servidor) return;
    this.servidor = http.createServer(async (req, res) => {
      if (this.modo === 'lento') await esperar(this.retardoMs);
      try {
        await this.manejador(req, res);
      } catch (e) {
        json(res, 500, { error: String(e.message || e) });
      }
    });
    this.servidor.keepAliveTimeout = 5000;
    this.servidor.on('connection', (s) => { this.sockets.add(s); s.on('close', () => this.sockets.delete(s)); });
    this.servidor.listen(this.puerto, '0.0.0.0');
  }
  detener() {
    if (!this.servidor) return;
    const s = this.servidor;
    this.servidor = null;
    s.close();
    for (const sock of this.sockets) sock.destroy();
    this.sockets.clear();
  }
  fijarModo(modo, retardoMs) {
    if (!['normal', 'lento', 'caido'].includes(modo)) throw new Error('Modo inválido: ' + modo);
    this.modo = modo;
    if (retardoMs) this.retardoMs = Number(retardoMs);
    if (modo === 'caido') this.detener(); else this.escuchar();
    const ev = { fecha: ahora(), proveedor: this.clave, modo, retardoMs: this.retardoMs };
    estado.eventos.push(ev);
    console.log(`[simuladores] ${this.nombre} → ${modo}`);
    return ev;
  }
  resumen() {
    return { clave: this.clave, nombre: this.nombre, puerto: this.puerto, modo: this.modo, retardoMs: this.retardoMs, escuchando: !!this.servidor };
  }
}

async function contarConcurrencia(nombre, fn) {
  const m = metrica(nombre);
  m.enCurso++;
  m.total++;
  m.maximoConcurrente = Math.max(m.maximoConcurrente, m.enCurso);
  try { return await fn(); } finally { m.enCurso--; }
}

// --- Inventario LEGADO (formato nativo de texto "CODIGO|ALMACEN|CANTIDAD")
const legado = new Proveedor('inventario_legado', 'Inventario legado (simulado)', 7001, async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/salud') return texto(res, 200, 'OK');
  if (url.pathname === '/legado/existencias' && req.method === 'GET') {
    return contarConcurrencia('inventario', async () => {
      await esperar(15 + Math.floor(Math.random() * 20)); // latencia típica del legado
      const almacen = url.searchParams.get('almacen') || 'LIM';
      const sede = SEDE_ALMACEN[almacen] || 'LIMA';
      const codigos = (url.searchParams.get('codigos') || '').split(',').map((s) => s.trim()).filter(Boolean);
      const lineas = [];
      for (const c of codigos) {
        const v = stockDe(c, sede);
        if (v !== undefined) lineas.push(`${c}|${almacen}|${String(v).padStart(5, '0')}`);
      }
      texto(res, 200, lineas.join('\n'));
    });
  }
  if (url.pathname === '/legado/salidas' && req.method === 'POST') {
    const [sku, almacen, cantidad, ref] = (await leerCuerpo(req)).trim().split('|');
    const sede = SEDE_ALMACEN[almacen] || 'LIMA';
    const actual = stockDe(sku, sede) ?? 0;
    estado.stock.set(`${sku}|${sede}`, Math.max(0, actual - parseInt(cantidad, 10)));
    estado.eventos.push({ fecha: ahora(), proveedor: 'inventario_legado', salida: { sku, sede, cantidad: Number(cantidad), ref } });
    return texto(res, 200, 'OK');
  }
  texto(res, 404, 'NO ENCONTRADO');
});

// --- WMS nuevo (API REST/JSON distinta, mismo stock físico)
const wms = new Proveedor('inventario_wms', 'WMS nuevo (simulado)', 7002, async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/salud') return json(res, 200, { status: 'UP' });
  if (url.pathname === '/wms/v2/stock' && req.method === 'GET') {
    return contarConcurrencia('inventario', async () => {
      await esperar(10 + Math.floor(Math.random() * 15));
      const site = url.searchParams.get('site') || 'LIMA';
      const items = [];
      const notFound = [];
      for (const sku of url.searchParams.getAll('sku')) {
        const v = stockDe(sku, site);
        if (v === undefined) notFound.push(sku); else items.push({ sku, site, onHand: v, uom: 'UN' });
      }
      json(res, 200, { items, notFound, source: 'WMS-SIMULADO' });
    });
  }
  if (url.pathname === '/wms/v2/movements' && req.method === 'POST') {
    const m = JSON.parse(await leerCuerpo(req));
    const actual = stockDe(m.sku, m.site) ?? 0;
    estado.stock.set(`${m.sku}|${m.site}`, Math.max(0, actual + Number(m.qty)));
    return json(res, 201, { ok: true });
  }
  json(res, 404, { error: 'not found' });
});

// --- Mensajería A "MensajeRápido" (JSON, Idempotency-Key)
function recibirMensaje(bandeja, clave, datos) {
  const lista = estado.bandejas[bandeja];
  const previo = lista.find((m) => m.claveIdempotencia === clave);
  if (previo) {
    previo.duplicadosDescartados++;
    return { mensaje: previo, duplicado: true };
  }
  const mensaje = { id: (bandeja === 'mensajeria_a' ? 'MR-' : 'NX-') + crypto.randomUUID().slice(0, 8).toUpperCase(), claveIdempotencia: clave,
    recibidoEn: ahora(), duplicadosDescartados: 0, ...datos };
  lista.unshift(mensaje);
  if (lista.length > 2000) lista.pop();
  return { mensaje, duplicado: false };
}

const mensajeriaA = new Proveedor('mensajeria_a', 'Mensajería A "MensajeRápido" (simulada)', 7101, async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/salud') return json(res, 200, { estado: 'ok' });
  if (url.pathname === '/v1/mensajes' && req.method === 'POST') {
    const b = JSON.parse(await leerCuerpo(req));
    if (!b.to || !String(b.to).includes('.example')) return json(res, 422, { error: 'Solo se aceptan destinatarios ficticios (*.example)' });
    const r = recibirMensaje('mensajeria_a', req.headers['idempotency-key'] || crypto.randomUUID(),
      { destinatario: b.to, asunto: b.subject, cuerpo: b.body, referencia: b.reference, eventoId: b.eventId, proveedor: 'MENSAJERIA_A' });
    return json(res, 202, { id: r.mensaje.id, duplicate: r.duplicado });
  }
  json(res, 404, { error: 'not found' });
});

// --- Mensajería B "NotiExpress" (otra API: destino/titulo/contenido, X-Api-Key, respuesta {ok,ticket})
const mensajeriaB = new Proveedor('mensajeria_b', 'Mensajería B "NotiExpress" (simulada)', 7102, async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/salud') return json(res, 200, { ok: true });
  if (url.pathname === '/api/send' && req.method === 'POST') {
    if (req.headers['x-api-key'] !== 'demo-local-ficticia') return json(res, 401, { ok: false, error: 'api key' });
    const b = JSON.parse(await leerCuerpo(req));
    if (!b.destino || !String(b.destino).includes('.example')) return json(res, 422, { ok: false, error: 'destino no ficticio' });
    const r = recibirMensaje('mensajeria_b', req.headers['x-request-id'] || crypto.randomUUID(),
      { destinatario: b.destino, asunto: b.titulo, cuerpo: b.contenido, referencia: b.ref, eventoId: b.evento, proveedor: 'MENSAJERIA_B' });
    return json(res, 200, { ok: true, ticket: r.mensaje.id, repetido: r.duplicado });
  }
  json(res, 404, { ok: false });
});

// --- Facturación electrónica homologada (simulada, RES-04)
let correlativoFactura = 1200;
const facturacion = new Proveedor('facturacion', 'Facturación SUNAT (simulada)', 7201, async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/salud') return json(res, 200, { estado: 'ok' });
  if (url.pathname === '/sunat/comprobantes' && req.method === 'POST') {
    const b = JSON.parse(await leerCuerpo(req));
    const clave = req.headers['idempotency-key'] || b.referencia;
    const previo = estado.comprobantes.find((c) => c.clave === clave);
    if (previo) return json(res, 200, { ...previo, duplicado: true });
    const c = { clave, serie: 'F001', numero: String(++correlativoFactura).padStart(6, '0'), pedido: b.pedido, monto: b.monto, estado: 'ACEPTADO', emitidoEn: ahora() };
    estado.comprobantes.unshift(c);
    return json(res, 201, c);
  }
  json(res, 404, { error: 'not found' });
});

// --- Pasarela de pago FICTICIA (RES-03: no hay campos de tarjeta; solo Aprobar/Rechazar)
function firmar(cuerpo) {
  return crypto.createHmac('sha256', SECRETO).update(cuerpo).digest('hex');
}
let agenteTls = null;
function agente() {
  if (agenteTls) return agenteTls;
  const ca = existsSync('/certs/higiepro-ca.crt') ? readFileSync('/certs/higiepro-ca.crt') : undefined;
  agenteTls = new https.Agent({ ca, keepAlive: true });
  return agenteTls;
}
function enviarCallback(pago) {
  const cuerpo = JSON.stringify({ referencia: pago.referencia, resultado: pago.resultado, idPasarela: pago.idPasarela, monto: pago.monto });
  return new Promise((resolve) => {
    const u = new URL(CALLBACK_URL);
    const t0 = Date.now();
    const req = https.request({ hostname: u.hostname, port: u.port || 443, path: u.pathname, method: 'POST', agent: agente(), servername: 'localhost',
      headers: { 'Content-Type': 'application/json', 'X-Firma': firmar(cuerpo), 'Content-Length': Buffer.byteLength(cuerpo) } }, (res) => {
      let d = '';
      res.on('data', (c) => { d += c; });
      res.on('end', () => {
        let respuesta = d;
        try { respuesta = JSON.parse(d); } catch { /* texto */ }
        const reg = { fecha: ahora(), status: res.statusCode, ms: Date.now() - t0, respuesta };
        pago.callbacks.push(reg);
        resolve(reg);
      });
    });
    req.on('error', (e) => { const reg = { fecha: ahora(), status: 0, error: e.message }; pago.callbacks.push(reg); resolve(reg); });
    req.end(cuerpo);
  });
}
async function decidir(ref, resultado) {
  const pago = estado.pagos.get(ref) || { referencia: ref, callbacks: [] };
  if (!pago.resultado) {
    pago.resultado = resultado === 'RECHAZADO' ? 'RECHAZADO' : 'APROBADO';
    pago.idPasarela = 'PSF-' + crypto.randomUUID().slice(0, 10).toUpperCase();
    pago.decididoEn = ahora();
  }
  estado.pagos.set(ref, pago);
  return { pago, callback: await enviarCallback(pago) };
}
const escapar = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

const pasarela = new Proveedor('pasarela', 'Pasarela de pago FICTICIA', 7301, async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/salud' || url.pathname === '/pasarela/salud') return json(res, 200, { ok: true });
  if (url.pathname === '/pasarela/pagar' && req.method === 'GET') {
    const ref = url.searchParams.get('ref');
    const monto = url.searchParams.get('monto');
    const pedido = url.searchParams.get('pedido');
    const retorno = url.searchParams.get('retorno') || '/tienda/';
    if (!estado.pagos.has(ref)) estado.pagos.set(ref, { referencia: ref, pedido, monto, creadoEn: ahora(), callbacks: [] });
    return texto(res, 200, `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Pasarela de pago FICTICIA</title><style>body{font-family:system-ui,sans-serif;background:#f4f1ea;margin:0;padding:24px;color:#222}
.c{max-width:440px;margin:auto;background:#fff;border:3px dashed #b45309;border-radius:12px;padding:24px}
.b{display:block;width:100%;padding:14px;margin:10px 0;border:0;border-radius:8px;font-size:16px;cursor:pointer}
.ok{background:#15803d;color:#fff}.no{background:#b91c1c;color:#fff}.aviso{background:#fef3c7;padding:10px;border-radius:8px;font-size:14px}</style></head>
<body><div class="c"><p class="aviso"><strong>SIMULADOR LOCAL — PASARELA FICTICIA.</strong> No ingrese datos de tarjeta: esta página no los solicita ni los procesa (RES-03).</p>
<h2>Pago del pedido ${escapar(pedido)}</h2><p>Monto: <strong>S/ ${escapar(monto)}</strong><br>Referencia: <code>${escapar(ref)}</code></p>
<form method="post" action="/pasarela/decidir"><input type="hidden" name="ref" value="${escapar(ref)}"><input type="hidden" name="retorno" value="${escapar(retorno)}">
<button class="b ok" name="resultado" value="APROBADO" data-testid="pasarela-aprobar">Aprobar pago ficticio</button>
<button class="b no" name="resultado" value="RECHAZADO" data-testid="pasarela-rechazar">Rechazar pago ficticio</button></form></div></body></html>`, 'text/html; charset=utf-8');
  }
  if (url.pathname === '/pasarela/decidir' && req.method === 'POST') {
    const form = new URLSearchParams(await leerCuerpo(req));
    const ref = form.get('ref');
    const { pago } = await decidir(ref, form.get('resultado'));
    const retorno = (form.get('retorno') || '/tienda/').startsWith('/') ? form.get('retorno') : '/tienda/';
    res.writeHead(303, { Location: `${retorno}?pago=${pago.resultado}&ref=${encodeURIComponent(ref)}`, 'X-Simulador': 'true' });
    return res.end();
  }
  let m = url.pathname.match(/^\/pasarela\/api\/pagos\/([A-Z0-9-]+)\/decidir$/);
  if (m && req.method === 'POST') {
    const b = JSON.parse((await leerCuerpo(req)) || '{}');
    return json(res, 200, await decidir(m[1], b.resultado || 'APROBADO'));
  }
  m = url.pathname.match(/^\/pasarela\/api\/pagos\/([A-Z0-9-]+)\/reenviar-callback$/);
  if (m && req.method === 'POST') {
    const pago = estado.pagos.get(m[1]);
    if (!pago || !pago.resultado) return json(res, 404, { error: 'Pago sin decisión' });
    return json(res, 200, { pago, callback: await enviarCallback(pago) });
  }
  if (url.pathname === '/pasarela/api/pagos') return json(res, 200, [...estado.pagos.values()].slice(-100).reverse());
  json(res, 404, { error: 'not found' });
});

const proveedores = { inventario_legado: legado, inventario_wms: wms, mensajeria_a: mensajeriaA, mensajeria_b: mensajeriaB, facturacion, pasarela };
Object.values(proveedores).forEach((p) => p.escuchar());

// ------------------------------------------------------------------ control y receptores (puerto 7000, /simuladores/)
const control = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://x');
  const p = url.pathname.replace(/^\/simuladores/, '') || '/';
  try {
    if (p === '/api/salud') return json(res, 200, { ok: true, iniciadoEn: estado.iniciadoEn });
    if (p === '/api/estado') {
      return json(res, 200, {
        aviso: 'SIMULADORES LOCALES — no son sistemas reales',
        proveedores: Object.values(proveedores).map((x) => x.resumen()),
        metricas: estado.metricas,
        bandejas: { mensajeria_a: estado.bandejas.mensajeria_a.length, mensajeria_b: estado.bandejas.mensajeria_b.length },
        comprobantes: estado.comprobantes.length,
        pagos: estado.pagos.size,
        eventos: estado.eventos.slice(-30),
      });
    }
    if (p === '/api/modo' && req.method === 'POST') {
      const b = JSON.parse(await leerCuerpo(req));
      const prov = proveedores[b.proveedor];
      if (!prov) return json(res, 404, { error: 'Proveedor desconocido', disponibles: Object.keys(proveedores) });
      return json(res, 200, prov.fijarModo(b.modo, b.retardoMs));
    }
    if (p === '/api/recuperar' && req.method === 'POST') {
      return json(res, 200, Object.values(proveedores).map((x) => x.fijarModo('normal')));
    }
    let m = p.match(/^\/api\/bandeja\/(mensajeria_a|mensajeria_b)$/);
    if (m) {
      let lista = estado.bandejas[m[1]];
      const ev = url.searchParams.get('evento');
      const ref = url.searchParams.get('referencia');
      if (ev) lista = lista.filter((x) => x.eventoId === ev);
      if (ref) lista = lista.filter((x) => x.referencia === ref);
      return json(res, 200, { proveedor: m[1], total: lista.length, mensajes: lista.slice(0, 200) });
    }
    if (p === '/api/comprobantes') return json(res, 200, estado.comprobantes.slice(0, 200));
    if (p === '/api/inventario/articulos' && req.method === 'POST') {
      const b = JSON.parse(await leerCuerpo(req));
      estado.stock.set(`${b.sku}|${b.sede || 'LIMA'}`, Number(b.cantidad));
      estado.eventos.push({ fecha: ahora(), proveedor: 'inventario_legado', alta: b });
      return json(res, 201, { sku: b.sku, sede: b.sede || 'LIMA', fisico: Number(b.cantidad) });
    }
    if (p === '/api/inventario/articulos') {
      const sku = url.searchParams.get('sku');
      const filas = [...estado.stock.entries()].filter(([k]) => !sku || k.startsWith(sku + '|')).slice(0, 300)
        .map(([k, v]) => ({ sku: k.split('|')[0], sede: k.split('|')[1], fisico: v }));
      return json(res, 200, filas);
    }
    if (p === '/api/metricas/reiniciar' && req.method === 'POST') {
      estado.metricas = {};
      return json(res, 200, { reiniciadoEn: ahora() });
    }
    if (p === '/' || p === '/index.html') return texto(res, 200, paginaReceptores(), 'text/html; charset=utf-8');
    json(res, 404, { error: 'not found' });
  } catch (e) {
    json(res, 400, { error: String(e.message || e) });
  }
});
control.listen(7000, '0.0.0.0', () => console.log('[simuladores] control en :7000; proveedores en 7001, 7002, 7101, 7102, 7201, 7301'));

function paginaReceptores() {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Simuladores locales · HigiePro</title><style>
body{font-family:system-ui,Segoe UI,sans-serif;margin:0;background:#f6f5f2;color:#1f2933}header{background:#7c2d12;color:#fff;padding:14px 20px}
main{padding:16px 20px;display:grid;gap:16px;grid-template-columns:repeat(auto-fit,minmax(420px,1fr))}section{background:#fff;border-radius:10px;padding:14px;border:1px solid #e5e2da}
table{width:100%;border-collapse:collapse;font-size:13px}td,th{border-bottom:1px solid #eee;padding:5px;text-align:left;vertical-align:top}
.modo{font-weight:700}.normal{color:#15803d}.lento{color:#b45309}.caido{color:#b91c1c}code{font-size:12px}</style></head><body>
<header><strong>SIMULADORES LOCALES</strong> — sistemas externos ficticios de la demo HigiePro (no son sistemas reales; ningún mensaje sale de esta PC)</header>
<main><section><h3>Proveedores y modo</h3><table id="prov"></table></section>
<section><h3>Concurrencia recibida por el inventario</h3><div id="met"></div></section>
<section><h3>Receptor Mensajería A (MensajeRápido)</h3><table id="ma"></table></section>
<section><h3>Receptor Mensajería B (NotiExpress)</h3><table id="mb"></table></section>
<section><h3>Comprobantes emitidos (facturación simulada)</h3><table id="fa"></table></section>
<section><h3>Pagos ficticios y callbacks</h3><table id="pa"></table></section></main>
<script>
const esc=s=>String(s??'').replace(/[&<>]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;'}[c]));
async function cargar(){
 const e=await (await fetch('api/estado')).json();
 document.getElementById('prov').innerHTML='<tr><th>Proveedor</th><th>Puerto</th><th>Modo</th></tr>'+e.proveedores.map(p=>'<tr><td>'+esc(p.nombre)+'</td><td>'+p.puerto+'</td><td class="modo '+p.modo+'">'+p.modo.toUpperCase()+'</td></tr>').join('');
 const m=e.metricas.inventario; document.getElementById('met').innerHTML=m?('Máximo de llamadas simultáneas observado: <strong>'+m.maximoConcurrente+'</strong> · total '+m.total+' · en curso '+m.enCurso+' · desde '+esc(m.desde)):'Sin llamadas desde el último reinicio';
 for (const [id,b] of [['ma','mensajeria_a'],['mb','mensajeria_b']]){const r=await (await fetch('api/bandeja/'+b)).json();
  document.getElementById(id).innerHTML='<tr><th>Recibido</th><th>Destinatario</th><th>Asunto</th><th>Ref.</th><th>Dup. descartados</th></tr>'+r.mensajes.slice(0,15).map(x=>'<tr><td>'+esc(x.recibidoEn)+'</td><td>'+esc(x.destinatario)+'</td><td>'+esc(x.asunto)+'</td><td><code>'+esc(x.referencia)+'</code></td><td>'+x.duplicadosDescartados+'</td></tr>').join('');}
 const f=await (await fetch('api/comprobantes')).json(); document.getElementById('fa').innerHTML='<tr><th>Comprobante</th><th>Pedido</th><th>Monto</th><th>Emitido</th></tr>'+f.slice(0,10).map(x=>'<tr><td>'+x.serie+'-'+x.numero+'</td><td>'+esc(x.pedido)+'</td><td>'+esc(x.monto)+'</td><td>'+esc(x.emitidoEn)+'</td></tr>').join('');
 const p=await (await fetch('../pasarela/api/pagos')).json().catch(()=>[]); document.getElementById('pa').innerHTML='<tr><th>Referencia</th><th>Pedido</th><th>Resultado</th><th>Callbacks</th></tr>'+(Array.isArray(p)?p:[]).slice(0,10).map(x=>'<tr><td><code>'+esc(x.referencia)+'</code></td><td>'+esc(x.pedido)+'</td><td>'+esc(x.resultado||'pendiente')+'</td><td>'+(x.callbacks||[]).length+'</td></tr>').join('');
}
cargar(); setInterval(cargar,3000);
</script></body></html>`;
}
