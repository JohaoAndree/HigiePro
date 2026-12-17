// Pruebas de interfaz de la demo HigiePro. Ejecutar desde la raíz del repositorio con:  .\demo.ps1 pruebas-ui
// Usa Chromium real contra https://localhost (certificado local de la demo aceptado solo en estas pruebas).
import { defineConfig, devices } from '@playwright/test';
import { CARPETA } from './pruebas/comun.mjs';

export default defineConfig({
  testDir: './pruebas',
  timeout: 120_000,
  expect: { timeout: 20_000 },
  fullyParallel: false,
  workers: 1, // secuencial: las pruebas comparten datos de la demo (carritos, stock)
  reporter: [['list'], ['json', { outputFile: `${CARPETA}/resultado-playwright.json` }], ['html', { outputFolder: `${CARPETA}/informe-html`, open: 'never' }]],
  outputDir: `${CARPETA}/artefactos`,
  use: {
    baseURL: process.env.BASE_URL || 'https://localhost',
    ignoreHTTPSErrors: true,
    locale: 'es-PE',
    timezoneId: 'America/Lima',
    screenshot: 'only-on-failure',
    trace: 'retain-on-failure',
  },
  projects: [
    { name: 'escritorio', use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } }, testIgnore: /movil/ },
    { name: 'movil', use: { ...devices['Pixel 7'] }, testMatch: /movil/ },
  ],
});
