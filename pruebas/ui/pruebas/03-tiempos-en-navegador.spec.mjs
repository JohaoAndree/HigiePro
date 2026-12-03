// Tiempo hasta ver los datos EN EL NAVEGADOR (ESCC-01): desde la acción del usuario hasta que el dato aparece en pantalla.
// Complementa a k6 (que mide el servidor). Muestras pequeñas (10 por operación) en esta PC: el p95 aquí es el valor de rango más cercano.
import { test, expect } from '@playwright/test';
import { ingresarBackoffice, evidencia, guardarJson, resumen } from './comun.mjs';

const mediciones = [];
const registrar = (escenario, operacion, umbralMs, muestras, nota) => {
  const r = resumen(muestras);
  mediciones.push({ escenario, operacion, umbralMs, ...r, cumple: r.p95Ms <= umbralMs, nota });
};

test.afterAll(() => {
  guardarJson('tiempos-navegador.json', {
    escenario: 'tiempos-navegador', titulo: 'Tiempo hasta ver los datos en el navegador (Chromium, Playwright)', fecha: new Date().toISOString(),
    escenariosCalidad: ['ESCC-01', 'ESC-CRM-01', 'ESC-CRM-02', 'ESC-ECO-01', 'ESC-ECO-02', 'ESC-ND-02', 'ESC-ND-06'],
    metodo: 'Cronómetro de la prueba: desde el clic/envío del usuario hasta que el elemento con el dato es visible (aplicación ya cargada). Incluye red, API y renderizado.',
    mediciones,
    limitaciones: ['10 muestras por operación en una sola PC; el p95 de 10 muestras equivale casi al máximo.', 'No reemplaza la medición con personas (usabilidad).'],
    conclusion: { cumple: mediciones.every((m) => m.cumple), resumen: mediciones.map((m) => `${m.escenario} p95 ${m.p95Ms} ms`).join(' · ') },
  });
});

test('CRM: búsqueda de clientes (ESC-CRM-01 < 2 s) y ficha consolidada (ESC-CRM-02 ≤ 3 s)', async ({ page }) => {
  await ingresarBackoffice(page, 'ejecutivo.lima', '/clientes');
  const terminos = [['Clínica Vida', 1], ['Hotel Sillar', 3], ['Colegio Horizonte', 2], ['Brillo Total', 4], ['Ramos Quispe', 6]];
  // Punto de partida: una lista filtrada (la lista inicial sin filtro ya muestra a varios de estos clientes).
  await page.getByTestId('buscar-cliente').fill('Ramos Quispe');
  await page.getByTestId('btn-buscar').click();
  await page.getByTestId('cliente-6').waitFor();
  await expect(page.getByTestId('cliente-1')).toHaveCount(0);
  const busquedas = [];
  for (let i = 0; i < 10; i++) {
    const [termino, id] = terminos[i % terminos.length];
    await page.getByTestId('buscar-cliente').fill(termino);
    await expect(page.getByTestId(`cliente-${id}`)).toHaveCount(0);
    const t0 = Date.now();
    await page.getByTestId('btn-buscar').click();
    await page.getByTestId(`cliente-${id}`).waitFor();
    busquedas.push(Date.now() - t0);
  }
  registrar('ESC-CRM-01', 'Búsqueda de clientes (clic en Buscar → fila visible)', 2000, busquedas);
  await page.screenshot({ path: evidencia('03-busqueda-clientes.png') });

  const fichas = [];
  for (let i = 0; i < 10; i++) {
    const [termino, id] = terminos[i % terminos.length];
    await page.goto('/clientes');
    await page.getByTestId('buscar-cliente').fill(termino);
    await page.getByTestId('btn-buscar').click();
    await page.getByTestId(`cliente-${id}`).waitFor();
    const t0 = Date.now();
    await page.getByTestId(`cliente-${id}`).click();
    await page.getByTestId('ficha-nombre').waitFor();
    await page.getByTestId('pestana-pedidos').waitFor(); // datos, condiciones, segmentos y contadores de pedidos/casos llegan juntos
    fichas.push(Date.now() - t0);
  }
  registrar('ESC-CRM-02', 'Ficha consolidada (clic → datos, condiciones e historial resumido visibles)', 3000, fichas);
  await page.getByTestId('pestana-pedidos').click();
  await page.locator('[data-testid^="ficha-pedido-"]').first().waitFor();
  await page.screenshot({ path: evidencia('03-ficha-cliente.png'), fullPage: true });
});

test('Dashboard (ESC-ND-02 ≤ 3 s) y cambio de periodo en 1 interacción (ESC-ND-06 ≤ 3)', async ({ page }) => {
  await ingresarBackoffice(page, 'gerente.general', '/clientes');
  const cargas = [];
  for (let i = 0; i < 10; i++) {
    await page.getByTestId('nav-clientes').click();
    await page.getByTestId('buscar-cliente').waitFor();
    const t0 = Date.now();
    await page.getByTestId('nav-dashboard').click();
    await page.getByTestId('kpi-VENTAS_TOTAL').waitFor();
    cargas.push(Date.now() - t0);
  }
  registrar('ESC-ND-02', 'Dashboard general (clic en el menú → indicadores visibles)', 3000, cargas);
  const cambio = [];
  for (const boton of ['periodo-7', 'periodo-30', 'periodo-mes', 'periodo-7', 'periodo-30', 'periodo-mes', 'periodo-7', 'periodo-30', 'periodo-mes', 'periodo-7']) {
    const t0 = Date.now();
    const resp = page.waitForResponse((r) => r.url().includes('/api/dashboard/metricas') && r.status() === 200);
    await page.getByTestId(boton).click(); // 1 interacción
    await resp;
    await page.getByTestId('kpi-VENTAS_TOTAL').waitFor();
    cambio.push(Date.now() - t0);
  }
  registrar('ESC-ND-06', 'Cambio de periodo: 1 clic (automatizado; la tarea con personas sigue pendiente)', 3000, cambio, 'Interacciones necesarias: 1 (criterio ≤ 3)');
  await page.screenshot({ path: evidencia('03-dashboard.png'), fullPage: true });
});

test('Tienda: catálogo (ESC-ECO-01 ≤ 2 s) y búsqueda (ESC-ECO-02 ≤ 2 s)', async ({ page }) => {
  const iniciales = [];
  for (let i = 0; i < 10; i++) {
    const t0 = Date.now();
    await page.goto('/tienda/', { waitUntil: 'commit' });
    await page.getByTestId('grilla-catalogo').locator('article').first().waitFor();
    iniciales.push(Date.now() - t0);
  }
  registrar('ESC-ECO-01', 'Catálogo: abrir la tienda (carga completa de la página → productos visibles)', 2000, iniciales);
  const terminos = [['jabón', 'HIG-JAB-001'], ['papel', 'HIG-PAP-012'], ['guantes', 'HIG-GUA-050'], ['lejía', 'HIG-DES-005'], ['dispensador', 'HIG-EQP-040']];
  const busquedas = [];
  for (let i = 0; i < 10; i++) {
    const [termino, sku] = terminos[i % terminos.length];
    await page.getByTestId('tienda-buscar').fill(termino);
    const t0 = Date.now();
    await page.getByTestId('tienda-buscar').press('Enter');
    await page.getByTestId(`producto-${sku}`).waitFor();
    busquedas.push(Date.now() - t0);
  }
  registrar('ESC-ECO-02', 'Búsqueda en la tienda (Enter → resultado visible)', 2000, busquedas);
  await page.screenshot({ path: evidencia('03-tienda-busqueda.png') });
});
