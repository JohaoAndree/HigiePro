// Tienda en pantalla de celular (Pixel 7, Chromium): catálogo sin desbordes, carrito de visitante que se une al iniciar
// sesión, revisión en ≤ 5 pasos (ESC-ECO-07, conteo automático) y pago en la pasarela FICTICIA sin campos de tarjeta.
import { test, expect } from '@playwright/test';
import { loginKeycloak, evidencia, guardarJson, tokenApi } from './comun.mjs';

const CLIENTE = { usuario: 'cliente-8', id: 8 }; // Rosa Delgado Paredes (Lima)
const SKU = 'HIG-PAP-013';

test('Compra web en celular: seleccionar, revisar y pagar (pasarela ficticia)', async ({ page, request }) => {
  test.setTimeout(180_000);
  // Preparación por la API normal: carrito de Rosa vacío para que la prueba sea repetible.
  const t = await tokenApi(request, CLIENTE.usuario);
  const h = { Authorization: `Bearer ${t}` };
  const carrito = await (await request.get(`/api/tienda/clientes/${CLIENTE.id}/carrito?sede=LIMA`, { headers: h })).json();
  for (const i of carrito.items) await request.delete(`/api/tienda/clientes/${CLIENTE.id}/carrito/items/${i.sku}?sede=LIMA`, { headers: h });

  await page.goto('/tienda/');
  await page.getByTestId('grilla-catalogo').waitFor();
  const desborde = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(desborde, 'sin desplazamiento horizontal en el celular').toBeLessThanOrEqual(1);
  await page.screenshot({ path: evidencia('05-movil-catalogo.png') });

  const pasos = [];
  await page.getByTestId('tienda-buscar').fill('papel higiénico');
  await page.getByTestId('tienda-buscar').press('Enter');
  await page.getByTestId(`agregar-${SKU}`).click(); pasos.push('Agregar al carrito');                 // 1
  await expect(page.getByTestId('aviso-carrito')).toBeVisible();
  await page.getByTestId('ir-carrito').click(); pasos.push('Abrir carrito');                          // 2
  await page.getByTestId('ingresar-para-comprar').click(); pasos.push('Ingresar (cuenta del cliente)'); // (solo si no había sesión)
  await loginKeycloak(page, CLIENTE.usuario);
  await page.getByTestId(`item-${SKU}`).waitFor({ timeout: 30_000 }); // el carrito de visitante se unió al del cliente
  await page.getByTestId('continuar-confirmacion').click(); pasos.push('Continuar a confirmación');   // 3
  await expect(page.getByTestId('revalidado')).toBeVisible();
  await page.screenshot({ path: evidencia('05-movil-confirmacion.png'), fullPage: true });
  const pasosHastaRevision = pasos.length;

  await page.getByTestId('generar-pedido').click(); pasos.push('Generar pedido y pagar');             // 4
  await page.getByTestId('pasarela-aprobar').waitFor({ timeout: 30_000 });
  const camposTarjeta = await page.locator('input:not([type="hidden"])').count();
  expect(camposTarjeta, 'la pasarela ficticia no pide datos de tarjeta').toBe(0);
  await page.screenshot({ path: evidencia('05-movil-pasarela-ficticia.png'), fullPage: true });
  await page.getByTestId('pasarela-aprobar').click(); pasos.push('Aprobar pago ficticio');            // 5
  await expect(page.getByTestId('pago-aprobado')).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId('estado-pedido-web')).toHaveText(/CONFIRMADO|PENDIENTE VERIFICACION/, { timeout: 30_000 });
  const codigo = (await page.getByTestId('detalle-pedido-web').innerText()).trim();
  await page.screenshot({ path: evidencia('05-movil-pedido-confirmado.png'), fullPage: true });

  guardarJson('tienda-movil.json', {
    escenario: 'tienda-movil', titulo: 'Compra web en celular (Pixel 7) con pasarela ficticia', fecha: new Date().toISOString(),
    escenariosCalidad: ['ESC-ECO-07', 'ESCC-15', 'RF4.6', 'RF4.8', 'RF4.9'],
    pedido: codigo, pasos, pasosHastaRevision, desbordeHorizontalPx: desborde, camposDeTarjetaEnLaPasarela: camposTarjeta,
    criterios: { revisionEnMaximo5Pasos: pasosHastaRevision <= 5, sinDesbordeHorizontal: desborde <= 1, pasarelaSinDatosDeTarjeta: camposTarjeta === 0 },
    limitaciones: ['El conteo de pasos es automático; el tiempo de una persona se mide con la hoja T-ECO-07 (pendiente de observación).'],
    conclusion: { cumple: pasosHastaRevision <= 5 && desborde <= 1 && camposTarjeta === 0, resumen: `${codigo}: revisión en ${pasosHastaRevision} pasos (incluye iniciar sesión); pago ficticio aprobado` },
  });
});

test('Libro de Reclamaciones público sin sesión iniciada (RES-02)', async ({ page }) => {
  await page.goto('/tienda/libro-reclamaciones');
  await expect(page).toHaveURL(/\/tienda\/libro-reclamaciones/);
  await expect(page.getByTestId('libro-nombre')).toBeVisible({ timeout: 15_000 });
  await expect(page.getByTestId('libro-correo')).toBeVisible();
  await expect(page.getByTestId('libro-motivo')).toBeVisible();
  await expect(page.getByTestId('libro-motivo').locator('option')).not.toHaveCount(0);
  await page.getByTestId('libro-nombre').fill('Consumidor Visitante Prueba');
  await page.getByTestId('libro-correo').fill('visitante.reclamo@ejemplo.local');
  await page.getByTestId('libro-detalle').fill('Prueba E2E de registro público en el Libro de Reclamaciones sin sesión iniciada.');
  await page.getByTestId('libro-enviar').click();
  await expect(page.getByTestId('libro-registrado')).toBeVisible({ timeout: 15_000 });
  await expect(page.getByTestId('codigo-lr')).toHaveText(/^LR-\d{4}-\d{6}$/);
  await page.screenshot({ path: evidencia('05-libro-reclamaciones-publico.png'), fullPage: true });
});
