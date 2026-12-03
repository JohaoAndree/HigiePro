// Validación de formularios (parte automatizada de usabilidad, ESC-CRM-06/ESCC-15): mensajes claros en el navegador
// y la misma regla aplicada de nuevo por el backend. NO sustituye la tarea con personas ni su cronómetro.
import { test, expect } from '@playwright/test';
import { ingresarBackoffice, evidencia } from './comun.mjs';

test('Registro de cliente: campos obligatorios y formato de RUC/correo', async ({ page }) => {
  await ingresarBackoffice(page, 'ejecutivo.lima', '/clientes/nuevo');
  await page.getByTestId('guardar-cliente').click();
  for (const campo of ['numeroDocumento', 'razonSocial', 'telefono', 'correo', 'direccion']) {
    await expect(page.getByTestId(`error-${campo}`)).toBeVisible();
  }
  await page.getByTestId('campo-numeroDocumento').fill('12345');
  await page.getByTestId('campo-correo').fill('sin-arroba');
  await page.getByTestId('guardar-cliente').click();
  await expect(page.getByTestId('error-numeroDocumento')).toContainText('RUC de 11 dígitos');
  await expect(page.getByTestId('error-correo')).toContainText('Correo inválido');
  await page.screenshot({ path: evidencia('02-validacion-cliente.png'), fullPage: true });
  await expect(page).toHaveURL(/\/clientes\/nuevo$/); // no se envió nada con errores
});

test('Registro de cliente: un RUC ya registrado se detecta y enlaza al existente', async ({ page }) => {
  await ingresarBackoffice(page, 'ejecutivo.lima', '/clientes/nuevo');
  await page.getByTestId('campo-numeroDocumento').fill('20999000011'); // Clínica Vida Plena (semilla)
  await page.getByTestId('campo-razonSocial').fill('Duplicado de prueba S.A.C.');
  await page.getByTestId('campo-telefono').fill('+51 900 111 222');
  await page.getByTestId('campo-correo').fill('duplicado@prueba.example');
  await page.getByTestId('campo-direccion').fill('Av. Prueba 123, Lima');
  await page.getByTestId('guardar-cliente').click();
  await expect(page.getByTestId('ver-duplicado')).toBeVisible();
  await expect(page.getByTestId('ver-duplicado')).toContainText('CLI-000001');
});

test('Nuevo pedido: el ejecutivo ve la disponibilidad antes de registrar', async ({ page }) => {
  await ingresarBackoffice(page, 'ejecutivo.lima', '/pedidos/nuevo');
  await page.getByTestId('pedido-buscar-cliente').fill('Colegio');
  await page.getByTestId('elegir-cliente-2').click();
  await page.getByTestId('pedido-buscar-producto').fill('Desengrasante');
  await page.getByTestId('agregar-HIG-LIM-021').click();
  await page.getByTestId('cantidad-HIG-LIM-021').fill('500');
  await expect(page.getByTestId('alerta-HIG-LIM-021')).toBeVisible(); // aviso de stock insuficiente antes de enviar
  await page.screenshot({ path: evidencia('02-pedido-alerta-stock.png'), fullPage: true });
});
