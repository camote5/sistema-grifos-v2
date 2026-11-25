import { describe, expect, it } from 'vitest';
import { puedeRegistrar, urlsDeLaAplicacion } from './registrarServiceWorker';

describe('puedeRegistrar', () => {
  const todo = { produccion: true, contextoSeguro: true, tieneServiceWorker: true };
  it('solo en producción, en contexto seguro y con service workers', () => {
    expect(puedeRegistrar(todo)).toBe(true);
    expect(puedeRegistrar({ ...todo, produccion: false })).toBe(false);
    expect(puedeRegistrar({ ...todo, contextoSeguro: false })).toBe(false);
    expect(puedeRegistrar({ ...todo, tieneServiceWorker: false })).toBe(false);
  });
});

describe('urlsDeLaAplicacion', () => {
  it('de lo ya cargado, solo los archivos de /assets/ del mismo origen', () => {
    const cargados = [
      'https://t.grifo.pe/assets/index-1.js',
      'https://t.grifo.pe/assets/Venta-2.js',
      'https://t.grifo.pe/api/v1/terminales/actual',
      'https://otro.com/assets/x.js',
      'https://t.grifo.pe/version.json',
    ];
    expect(urlsDeLaAplicacion(cargados, 'https://t.grifo.pe')).toEqual(['https://t.grifo.pe/assets/index-1.js', 'https://t.grifo.pe/assets/Venta-2.js']);
  });
});
