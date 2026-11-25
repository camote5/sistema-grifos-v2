import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Destino de /api en desarrollo: la API de siempre (8081) o, para las pruebas de punta a punta, la propia (GRIFO_API_URL).
const apiUrl = process.env.GRIFO_API_URL ?? 'http://localhost:8081';

export default defineConfig({
  base: '/',
  plugins: [react()],
  server: {
    port: 5173,
    // Desarrollo local: reenvía /api a la API y se identifica como el panel de administración.
    // El asistente (IA) va primero, a su propio servicio; el orden importa: gana la primera coincidencia.
    proxy: {
      '/api/v1/asistente': {
        target: 'http://localhost:8099',
        changeOrigin: true,
        headers: { 'X-Grifo-Canal': 'admin' },
      },
      '/api': {
        target: apiUrl,
        changeOrigin: true,
        headers: { 'X-Grifo-Canal': 'admin' },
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
  },
});
