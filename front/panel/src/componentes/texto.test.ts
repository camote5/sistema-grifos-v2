import { describe, expect, it } from 'vitest';
import { decimal, fechaDeHoy, horaDeLima, porcentajes, promedio, textoDeDiferencia, validarEfectivo, efectivoComoTexto, validarMonto } from './texto';

describe('decimal', () => {
  it.each([
    [1024.8, '1024.8'],
    [0, '0'],
    [-0, '0'],
    [-3.4, '-3.4'],
    [0.1, '0.1'],
    [1e-7, '0.0000001'],
    [1e21, '1000000000000000000000'],
    ['35.20', '35.20'],
  ])('%j -> %j', (entrada, esperado) => {
    expect(decimal(entrada)).toBe(esperado);
  });

  it.each([null, undefined, '', NaN, Infinity])('%j -> sin dato', (entrada) => {
    expect(decimal(entrada)).toBeNull();
  });
});

describe('porcentajes', () => {
  it('reparte en enteros que suman 100, por céntimos', () => {
    const resultado = porcentajes([86.2, 57.1, 29.4, 11.5]);
    expect(resultado.reduce((a, b) => a + b, 0)).toBe(100);
    expect(resultado).toEqual([47, 31, 16, 6]);
  });

  it('los montos de 0.1 y 0.2 no pierden un céntimo por coma flotante', () => {
    expect(porcentajes([0.1, 0.2])).toEqual([33, 67]);
  });

  it('todos 0 si el total es 0, y vacío si no hay montos', () => {
    expect(porcentajes([0, 0])).toEqual([0, 0]);
    expect(porcentajes([])).toEqual([]);
  });

  it('un monto ausente o no finito cuenta como 0, nunca NaN', () => {
    expect(porcentajes([10, Number.NaN])).toEqual([100, 0]);
  });
});

describe('promedio', () => {
  it('en céntimos enteros, redondeado', () => {
    expect(promedio(18420.5, 412)).toBe(44.71);
  });

  it('null sin transacciones o con total ausente', () => {
    expect(promedio(100, 0)).toBeNull();
    expect(promedio(Number.NaN, 5)).toBeNull();
  });
});

describe('fechaDeHoy y horaDeLima', () => {
  it('la fecha es la de Lima (UTC-5), con día de la semana en mayúscula', () => {
    // 03:00 UTC del 21 es todavía el 20 en Lima.
    expect(fechaDeHoy(new Date('2026-11-21T03:00:00Z'))).toBe('Viernes 20 de noviembre');
  });

  it('la hora es HH:MM de Lima', () => {
    expect(horaDeLima('2026-11-22T11:00:00Z')).toBe('06:00');
    expect(horaDeLima('2026-11-22T19:05:00Z')).toBe('14:05');
  });

  it('una fecha inválida no lanza: queda vacía', () => {
    expect(horaDeLima('no-es-fecha')).toBe('');
    expect(horaDeLima('')).toBe('');
    expect(fechaDeHoy(new Date('x'))).toBe('');
  });
});

describe('textoDeDiferencia', () => {
  it.each([
    [0, 'Cuadra'],
    [-2, 'Faltan S/ 2.00'],
    [3.5, 'Sobran S/ 3.50'],
    [-1024.8, 'Faltan S/ 1,024.80'],
    ['-0.5', 'Faltan S/ 0.50'],
  ])('%j -> %j', (entrada, esperado) => {
    expect(textoDeDiferencia(entrada)).toBe(esperado);
  });

  it.each([null, undefined, '', NaN])('%j -> sin dato', (entrada) => {
    expect(textoDeDiferencia(entrada)).toBeNull();
  });
});

describe('validarEfectivo', () => {
  const NUMEROS = 'Escribe el efectivo contado con números, por ejemplo 125.50';
  const LIMITE = 'Hasta 10 enteros y 2 decimales';
  const MILES = 'Escribe el monto sin separador de miles, por ejemplo 1500.50';

  it.each([
    ['', NUMEROS],
    ['   ', NUMEROS],
    ['abc', NUMEROS],
    ['-3', NUMEROS],
    ['1e3', NUMEROS],
    ['1,000.50', MILES],
    ['1,500', MILES],
    ['1,234,567.5', MILES],
    ['12.505', LIMITE],
    ['12345678901', LIMITE],
    ['12345678901.5', LIMITE],
  ])('%j -> mensaje', (texto, mensaje) => {
    expect(validarEfectivo(texto)).toBe(mensaje);
  });

  it.each(['0', '125', '125.5', '125.50', '12,50', ' 12,5 ', '1234567890.99'])('%j es valido', (texto) => {
    expect(validarEfectivo(texto)).toBeNull();
  });

  it('la coma decimal se envia como punto y el texto no pasa por number', () => {
    expect(efectivoComoTexto(' 12,50 ')).toBe('12.50');
    expect(efectivoComoTexto('125.50')).toBe('125.50');
  });
});

describe('validarMonto', () => {
  it.each([
    ['', 'Escribe el monto con números, por ejemplo 125.50'],
    ['abc', 'Escribe el monto con números, por ejemplo 125.50'],
    ['-3', 'Escribe el monto con números, por ejemplo 125.50'],
    ['1,500', 'Escribe el monto sin separador de miles, por ejemplo 1500.50'],
    ['12.505', 'El monto admite hasta 10 enteros y 2 decimales'],
    ['12345678901', 'El monto admite hasta 10 enteros y 2 decimales'],
  ])('%j -> mensaje', (texto, mensaje) => {
    expect(validarMonto(texto, 'el monto')).toBe(mensaje);
  });

  it('con «positivo» el cero no vale; sin él, sí', () => {
    expect(validarMonto('0', 'el monto')).toBeNull();
    expect(validarMonto('0.00', 'el monto', { positivo: true })).toBe('El monto debe ser mayor que cero');
    expect(validarMonto('0,01', 'el monto', { positivo: true })).toBeNull();
  });

  it('nombra lo que se escribe', () => {
    expect(validarMonto('x', 'el límite')).toBe('Escribe el límite con números, por ejemplo 125.50');
    expect(validarMonto('0', 'el tope por carga', { positivo: true })).toBe('El tope por carga debe ser mayor que cero');
  });
});
