import { describe, expect, it } from 'vitest';
import { destinoDeAlerta } from './Indicadores';

describe('destinoDeAlerta', () => {
  it('lleva cada alerta de la estación a la pantalla donde se atiende', () => {
    const casos: Record<string, string> = {
      '1 comprobante(s) sin enviar a SUNAT desde hace más de 1 hora': '/comprobantes',
      '2 comprobante(s) rechazado(s) hoy': '/comprobantes',
      'Faltan los datos de la empresa emisora: no se pueden emitir comprobantes': '/empresa',
      'No hay certificado digital válido: los comprobantes no se pueden firmar': '/empresa',
      'El certificado digital vence en 3 día(s)': '/empresa',
      'La caja de Manuel Vega lleva más de 12 horas abierta': '/cajas',
      '2 caja(s) entregada(s) esperan el cierre del administrador': '/cajas',
      'Estación bloqueada: fuga en la isla 2': '/estaciones',
      '1 línea(s) de crédito suspendida(s) por falta de pago': '/clientes',
      'Gasohol 90 (T-02) al 11.3 %: nivel bajo': '/tanques',
      'Diésel B5 (T-05) sin stock': '/tanques',
    };
    expect(Object.fromEntries(Object.keys(casos).map((alerta) => [alerta, destinoDeAlerta(alerta)]))).toEqual(casos);
  });

  it('una alerta que no reconoce queda sin enlace', () => {
    expect(destinoDeAlerta('Algo nuevo que este panel no conoce')).toBeUndefined();
  });
});
