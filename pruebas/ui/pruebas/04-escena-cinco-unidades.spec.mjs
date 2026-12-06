// Escena principal desde el navegador: el rol técnico lanza la carrera real en el Laboratorio y un rol de negocio sigue
// el pedido ganador hasta la ficha del cliente (mismo recorrido del video). No hay ganador predefinido.
import { test, expect } from '@playwright/test';
import { ingresarBackoffice, evidencia } from './comun.mjs';

test('Dos canales compiten por 5 unidades: 1 confirmado, 1 rechazado, 4 reservadas, 1 disponible', async ({ browser }) => {
  test.skip(process.env.DEMO_HABILITADA !== 'true', 'Requiere modo demo (DEMO_HABILITADA=true y --profile demo)');
  test.setTimeout(240_000);
  const tecnico = await (await browser.newContext()).newPage();
  await ingresarBackoffice(tecnico, 'demo.tecnico', '/laboratorio');
  await tecnico.getByTestId('ejecutar-carrera').click();
  await tecnico.getByTestId('resultado-carrera').waitFor({ timeout: 180_000 });
  await expect(tecnico.getByTestId('canal-ganador')).toHaveCount(1);
  await expect(tecnico.getByTestId('canal-rechazado')).toHaveCount(1);
  await expect(tecnico.getByTestId('canal-rechazado')).toContainText('STOCK_INSUFICIENTE');
  await expect(tecnico.getByTestId('barra-stock')).toContainText('4 reservadas');
  await expect(tecnico.getByTestId('barra-stock')).toContainText('1 disponible');
  await expect(tecnico.getByTestId('resultado-cumple')).toBeVisible();
  await tecnico.screenshot({ path: evidencia('04-escena-resultado-carrera.png'), fullPage: true });
  const pedidoGanador = await tecnico.getByRole('link', { name: 'Abrir pedido ganador' }).getAttribute('href');
  const fichaGanador = await tecnico.getByRole('link', { name: 'Abrir ficha del cliente ganador' }).getAttribute('href');

  // Recorrido de negocio con la ejecutiva comercial: pedido ganador → historial → ficha del cliente.
  const ejecutiva = await (await browser.newContext()).newPage();
  await ingresarBackoffice(ejecutiva, 'ejecutivo.lima', pedidoGanador);
  await ejecutiva.getByTestId('pedido-codigo').waitFor();
  const codigo = (await ejecutiva.getByTestId('pedido-codigo').innerText()).trim().split(/\s+/)[0];
  await expect(ejecutiva.getByTestId('historial-pedido')).toContainText('CONFIRMADO');
  await ejecutiva.screenshot({ path: evidencia('04-escena-pedido-ganador.png'), fullPage: true });
  await ejecutiva.goto(fichaGanador); // el enlace del laboratorio abre la ficha en la pestaña Pedidos
  await ejecutiva.getByTestId('ficha-nombre').waitFor();
  await expect(ejecutiva.getByTestId('pestana-pedidos')).toHaveAttribute('aria-selected', 'true');
  await expect(ejecutiva.getByTestId(`ficha-pedido-${codigo}`)).toBeVisible({ timeout: 30_000 });
  await ejecutiva.screenshot({ path: evidencia('04-escena-ficha-cliente.png'), fullPage: true });
});
