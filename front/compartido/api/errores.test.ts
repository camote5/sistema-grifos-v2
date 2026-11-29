import { describe, expect, it } from 'vitest';
import { ErrorDeApi, exigir } from './errores';

const respuesta = (estado: number) => new Response(null, { status: estado });

describe('exigir', () => {
  it('conserva el `codigo` estable del ProblemDetail para no depender del texto del mensaje', () => {
    try {
      exigir({ error: { title: 'Operación no permitida', detail: 'Los pagos suman S/ 100.00', codigo: 'PAGOS_NO_SUMAN' }, response: respuesta(422) });
      expect.unreachable();
    } catch (error) {
      expect(error).toBeInstanceOf(ErrorDeApi);
      expect((error as ErrorDeApi).codigo).toBe('PAGOS_NO_SUMAN');
    }
  });

  it('sin código en la respuesta, `codigo` es undefined', () => {
    try {
      exigir({ error: { title: 't', detail: 'd' }, response: respuesta(422) });
      expect.unreachable();
    } catch (error) {
      expect((error as ErrorDeApi).codigo).toBeUndefined();
    }
  });

  it('un 409 VENTA_PARECIDA conserva la venta anterior; sin comprobante queda nulo', () => {
    const parecida = { ventaId: 30, comprobante: null, fechaHora: '2026-11-29T10:00:00-05:00', total: 20, haceSegundos: 45 };
    try {
      exigir({ error: { title: 'Venta parecida', detail: 'd', codigo: 'VENTA_PARECIDA', parecida }, response: respuesta(409) });
      expect.unreachable();
    } catch (error) {
      expect((error as ErrorDeApi).parecida).toEqual(parecida);
    }
  });

  it('una `parecida` incompleta se ignora', () => {
    try {
      exigir({ error: { title: 't', detail: 'd', codigo: 'VENTA_PARECIDA', parecida: { ventaId: 30 } }, response: respuesta(409) });
      expect.unreachable();
    } catch (error) {
      expect((error as ErrorDeApi).parecida).toBeUndefined();
    }
  });
});
