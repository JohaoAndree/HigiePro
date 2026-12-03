import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// El back-office se sirve desde Nginx en "/" (misma origen que /api y /auth).
export default defineConfig({
  plugins: [react()],
  base: '/',
  build: { outDir: 'dist', sourcemap: false, chunkSizeWarningLimit: 900 },
  server: {
    port: 5173,
    proxy: { '/api': { target: 'https://localhost', secure: false }, '/auth': { target: 'https://localhost', secure: false }, '/lab': { target: 'https://localhost', secure: false } },
  },
});
