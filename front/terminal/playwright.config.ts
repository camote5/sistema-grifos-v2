import { defineConfig, devices } from '@playwright/test';

/**
 * Pruebas de punta a punta de la terminal en un Chromium real (ver e2e/README.md). Levanta dos servidores de
 * Vite contra una API propia (GRIFO_API_URL, por defecto la 8092): la terminal en 5175 (canal `terminal`) y el
 * panel en 5176 (canal `admin`), para probar las cookies por canal en el mismo navegador; y la terminal de producción
 * (build + `vite preview`) en 5177, para el service worker.
 */
const api = process.env.GRIFO_API_URL ?? 'http://localhost:8092';

export default defineConfig({
  testDir: 'e2e',
  outputDir: 'test-results',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [['list']],
  use: {
    baseURL: 'http://localhost:5175',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: [
    // La terminal de producción (con su service worker) en 5177: el service worker solo se registra en el build.
    {
      command: 'sh -c "./node_modules/.bin/vite build --outDir dist-e2e --emptyOutDir && ./node_modules/.bin/vite preview --outDir dist-e2e --port 5177 --strictPort"',
      cwd: '.',
      url: 'http://localhost:5177',
      env: { GRIFO_API_URL: api },
      reuseExistingServer: false,
      timeout: 120_000,
    },
    {
      command: './node_modules/.bin/vite --port 5175 --strictPort',
      cwd: '.',
      url: 'http://localhost:5175',
      env: { GRIFO_API_URL: api },
      reuseExistingServer: false,
    },
    {
      command: './node_modules/.bin/vite --port 5176 --strictPort',
      cwd: '../panel',
      url: 'http://localhost:5176',
      env: { GRIFO_API_URL: api },
      reuseExistingServer: false,
    },
  ],
});
