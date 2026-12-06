// Navegación por rol (ESCC-05 en la interfaz): cada cuenta ve solo sus módulos y las vistas ajenas muestran "sin permiso".
// La autorización real la aplica el backend (escenario de laboratorio "seguridad"); aquí se verifica la experiencia en el navegador.
import { test, expect } from '@playwright/test';
import { ingresarBackoffice, evidencia, tokenApi } from './comun.mjs';

const DEMO_HABILITADA = process.env.DEMO_HABILITADA === 'true';

const CASOS = [
  { usuario: 'ejecutivo.lima', ve: ['nav-clientes', 'nav-pedidos', 'nav-atencion'], noVe: ['nav-dashboard', 'nav-laboratorio'], vedada: '/dashboard' },
  { usuario: 'atencion.lima', ve: ['nav-atencion', 'nav-clientes'], noVe: ['nav-segmentacion', 'nav-dashboard', 'nav-laboratorio'], vedada: '/segmentacion' },
  { usuario: 'almacen.lima', ve: ['nav-pedidos', 'nav-productos'], noVe: ['nav-clientes', 'nav-atencion', 'nav-laboratorio'], vedada: '/clientes' },
  { usuario: 'gerente.general', ve: ['nav-dashboard', 'nav-clientes', 'nav-pedidos'], noVe: ['nav-laboratorio'], vedada: '/clientes/nuevo' },
  ...(DEMO_HABILITADA ? [{ usuario: 'demo.tecnico', ve: ['nav-laboratorio'], noVe: ['nav-clientes', 'nav-pedidos', 'nav-dashboard'], vedada: '/clientes' }] : []),
];

for (const c of CASOS) {
  test(`${c.usuario}: menú según su rol y vista ajena bloqueada`, async ({ page }) => {
    await ingresarBackoffice(page, c.usuario);
    for (const id of c.ve) await expect(page.getByTestId(id), `${c.usuario} debería ver ${id}`).toBeVisible();
    for (const id of c.noVe) await expect(page.getByTestId(id), `${c.usuario} no debería ver ${id}`).toHaveCount(0);
    await page.screenshot({ path: evidencia(`01-menu-${c.usuario}.png`) });
    await page.goto(c.vedada);
    await expect(page.getByTestId('sin-permiso')).toBeVisible();
  });
}

test('El Laboratorio técnico solo responde al rol DEMO_TECNICO: 401 sin sesión, 403 a un rol de negocio', async ({ request }) => {
  test.skip(!DEMO_HABILITADA, 'Requiere modo demo (DEMO_HABILITADA=true y --profile demo)');
  expect((await request.get('/lab/api/estado')).status()).toBe(401);
  const t = await tokenApi(request, 'ejecutivo.lima');
  expect((await request.get('/lab/api/estado', { headers: { Authorization: `Bearer ${t}` } })).status()).toBe(403);
  const tec = await tokenApi(request, 'demo.tecnico');
  expect((await request.get('/lab/api/estado', { headers: { Authorization: `Bearer ${tec}` } })).status()).toBe(200);
});
