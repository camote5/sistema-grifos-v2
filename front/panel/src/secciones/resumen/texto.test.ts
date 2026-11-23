import { describe, expect, it } from 'vitest';
import { decimal } from './texto';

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
