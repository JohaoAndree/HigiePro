// Utilidades compartidas por las pruebas de interfaz.
import { mkdirSync, writeFileSync, readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const aqui = dirname(fileURLToPath(import.meta.url));
const d = new Date();
export const DIA = `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}`;
export const CARPETA = join(aqui, '..', '..', '..', 'evidencias', `${DIA}_UI`);
mkdirSync(CARPETA, { recursive: true });

export const CLAVE_DEMO = 'Demo2026!';
export const evidencia = (nombre) => join(CARPETA, nombre);
export const guardarJson = (nombre, obj) => writeFileSync(evidencia(nombre), JSON.stringify(obj, null, 2), 'utf8');

/** Formulario de inicio de sesión de Keycloak (realm higiepro). */
export async function loginKeycloak(page, usuario) {
  await page.locator('#username').waitFor({ timeout: 30_000 });
  await page.fill('#username', usuario);
  await page.fill('#password', CLAVE_DEMO);
  await page.click('#kc-login');
}

/** Abre el back-office en `ruta`, inicia sesión y espera a que la aplicación muestre al usuario. */
export async function ingresarBackoffice(page, usuario, ruta = '/') {
  await page.goto(ruta);
  await loginKeycloak(page, usuario);
  await page.getByTestId('usuario-actual').waitFor({ timeout: 30_000 });
}

/** Mediana, p95 (rango más cercano) y máximo de una lista de milisegundos. */
export function resumen(muestras) {
  const s = [...muestras].sort((a, b) => a - b);
  const pct = (p) => s[Math.max(0, Math.ceil((p / 100) * s.length) - 1)];
  return { n: s.length, medianaMs: pct(50), p95Ms: pct(95), maxMs: s[s.length - 1], muestrasMs: muestras };
}

/** Token de una cuenta de demostración (cliente de pruebas confidencial, solo entorno local). */
export async function tokenApi(request, usuario) {
  const env = readFileSync(join(aqui, '..', '..', '..', '.env'), 'utf8');
  const secreto = (env.match(/^PRUEBAS_CLIENT_SECRET=(.*)$/m) || [])[1]?.trim();
  const r = await request.post('/auth/realms/higiepro/protocol/openid-connect/token', {
    form: { grant_type: 'password', client_id: 'higiepro-pruebas', client_secret: secreto, username: usuario, password: CLAVE_DEMO },
  });
  if (!r.ok()) throw new Error(`Token de ${usuario}: HTTP ${r.status()}`);
  return (await r.json()).access_token;
}
