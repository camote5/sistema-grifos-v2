import { describe, expect, it } from 'vitest';
import { precioComoTexto, validarPrecio } from './precio';

describe('validarPrecio', () => {
  it('vacío, cero, negativo, notación científica o letras dan un mensaje', () => {
    expect(validarPrecio('')).toContain('Escribe el precio con números');
    expect(validarPrecio('0')).toBe('El precio debe ser mayor que 0');
    expect(validarPrecio('0.00')).toBe('El precio debe ser mayor que 0');
    expect(validarPrecio('-3')).toContain('Escribe el precio con números');
    expect(validarPrecio('1e2')).toContain('Escribe el precio con números');
    expect(validarPrecio('abc')).toContain('Escribe el precio con números');
  });

  it('más de dos decimales o de seis enteros dan el límite; la coma de miles se explica', () => {
    expect(validarPrecio('16.905')).toBe('Hasta 6 enteros y 2 decimales');
    expect(validarPrecio('1234567')).toBe('Hasta 6 enteros y 2 decimales');
    expect(validarPrecio('1,500')).toContain('sin separador de miles');
  });

  it('acepta la coma decimal y de uno a dos decimales', () => {
    expect(validarPrecio('16,9')).toBeNull();
    expect(validarPrecio('16.90')).toBeNull();
    expect(validarPrecio('16')).toBeNull();
    expect(validarPrecio('999999.99')).toBeNull();
    expect(validarPrecio(' 0.01 ')).toBeNull();
  });
});

describe('precioComoTexto', () => {
  it('lo escrito pasa a texto con dos decimales y punto, sin números de JavaScript', () => {
    expect(precioComoTexto('16,9')).toBe('16.90');
    expect(precioComoTexto('16.905'.slice(0, 5))).toBe('16.90');
    expect(precioComoTexto('16')).toBe('16.00');
    expect(precioComoTexto(' 0,5 ')).toBe('0.50');
    expect(precioComoTexto('123456.78')).toBe('123456.78');
  });
});
