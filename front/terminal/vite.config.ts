import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Destino de /api en desarrollo: la API de siempre (8081) o, para las pruebas de punta a punta, la propia (GRIFO_API_URL).
const apiUrl = process.env.GRIFO_API_URL ?? 'http://localhost:8081';

export default defineConfig({
  base: '/',
  plugins: [react()],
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
