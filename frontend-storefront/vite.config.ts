import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// La tienda se publica en Nginx bajo /tienda/ (estático, como en una CDN — 4.4 D4).
export default defineConfig({
  plugins: [react()],
  base: '/tienda/',
  build: { outDir: 'dist', sourcemap: false },
  server: { port: 5174, proxy: { '/api': { target: 'https://localhost', secure: false }, '/auth': { target: 'https://localhost', secure: false } } },
});
