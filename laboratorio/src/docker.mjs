// Control de contenedores SOLO del proyecto Docker "higiepro" (etiqueta com.docker.compose.project) y solo de los
// servicios permitidos. Se usa para detener/reanudar una réplica o el worker durante las pruebas de laboratorio.
import http from 'node:http';
import { existsSync } from 'node:fs';

const SOCKET = '/var/run/docker.sock';
const PROYECTO = process.env.LAB_PROYECTO_DOCKER || 'higiepro';
const PERMITIDOS = new Set(['higiepro-backend-1', 'higiepro-backend-2', 'higiepro-worker']);

function dockerApi(metodo, ruta, cuerpo) {
  return new Promise((resolve, reject) => {
    if (!existsSync(SOCKET)) return reject(new Error('Socket de Docker no montado en el laboratorio'));
    const datos = cuerpo ? JSON.stringify(cuerpo) : undefined;
    const req = http.request({ socketPath: SOCKET, path: ruta, method: metodo, headers: datos ? { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(datos) } : {} }, (res) => {
      let t = '';
      res.on('data', (c) => { t += c; });
      res.on('end', () => {
        let b = t;
        try { b = t ? JSON.parse(t) : null; } catch { /* texto */ }
        resolve({ status: res.statusCode, body: b });
      });
    });
    req.on('error', reject);
    if (datos) req.write(datos);
    req.end();
  });
}

export async function contenedores() {
  const filtro = encodeURIComponent(JSON.stringify({ label: [`com.docker.compose.project=${PROYECTO}`] }));
  const r = await dockerApi('GET', `/containers/json?all=true&filters=${filtro}`);
  if (r.status !== 200) throw new Error('Docker API: ' + r.status);
  return r.body.map((c) => ({
    id: c.Id.slice(0, 12),
    servicio: c.Labels['com.docker.compose.service'],
    nombre: (c.Names[0] || '').replace(/^\//, ''),
    estado: c.State,
    detalle: c.Status,
  }));
}

async function buscar(servicio) {
  if (!PERMITIDOS.has(servicio)) throw new Error(`Servicio no permitido para el laboratorio: ${servicio}`);
  const c = (await contenedores()).find((x) => x.servicio === servicio);
  if (!c) throw new Error(`El servicio ${servicio} no existe en el proyecto ${PROYECTO} (¿configuración HA no iniciada?)`);
  return c;
}

/** modo: "detener" (SIGTERM, apagado ordenado) | "matar" (SIGKILL, caída abrupta). */
export async function detener(servicio, modo = 'detener') {
  const c = await buscar(servicio);
  const ruta = modo === 'matar' ? `/containers/${c.id}/kill?signal=SIGKILL` : `/containers/${c.id}/stop?t=10`;
  const r = await dockerApi('POST', ruta);
  if (r.status >= 300 && r.status !== 304) throw new Error(`No se pudo ${modo} ${servicio}: ${r.status}`);
  return { servicio, contenedor: c.nombre, accion: modo, fecha: new Date().toISOString() };
}

export async function iniciar(servicio) {
  const c = await buscar(servicio);
  const r = await dockerApi('POST', `/containers/${c.id}/start`);
  if (r.status >= 300 && r.status !== 304) throw new Error(`No se pudo iniciar ${servicio}: ${r.status}`);
  return { servicio, contenedor: c.nombre, accion: 'iniciar', fecha: new Date().toISOString() };
}

export async function salud(servicio) {
  const c = await buscar(servicio);
  const r = await dockerApi('GET', `/containers/${c.id}/json`);
  return { estado: r.body?.State?.Status, salud: r.body?.State?.Health?.Status || null };
}

export async function disponible() {
  try {
    await contenedores();
    return true;
  } catch {
    return false;
  }
}
