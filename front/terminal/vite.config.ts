import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

let salida = '';
// Destino de /api en desarrollo: la API de siempre (8081) o, para las pruebas de punta a punta, la propia (GRIFO_API_URL).
const apiUrl = process.env.GRIFO_API_URL ?? 'http://localhost:8081';

export default defineConfig({
  base: '/',
  plugins: [
    react(),
    {
      // El caché del service worker lleva la versión de la compilación en el nombre: cada despliegue estrena el suyo y
      // `activate` borra los anteriores (así /assets/ no crece sin límite).
      name: 'version-del-service-worker',
      apply: 'build',
      configResolved(configuracion) {
        salida = resolve(configuracion.root, configuracion.build.outDir);
      },
      closeBundle() {
        const archivo = resolve(salida, 'sw.js');
        writeFileSync(archivo, readFileSync(archivo, 'utf8').replace('__VERSION_DE_LA_COMPILACION__', Date.now().toString(36)));
      },
    },
  ],
  server: {
    port: 5174,
    // Desarrollo local: reenvía /api a la API y se identifica como el enlace de terminales.
    proxy: {
      '/api': {
        target: apiUrl,
        changeOrigin: true,
        headers: { 'X-Grifo-Canal': 'terminal' },
      },
    },
  },
  build: {
    target: 'es2022',
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/pruebas/preparar.ts'],
    // Las pruebas de punta a punta (Playwright) corren aparte: `pnpm e2e`.
    exclude: ['e2e/**', 'node_modules/**'],
  },
});
