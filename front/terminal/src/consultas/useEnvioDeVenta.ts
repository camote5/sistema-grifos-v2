import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef, useState } from 'react';
import { clienteApi } from './cliente';
import { CLAVE_PANEL } from './usePanelDeTerminal';

/** El cuerpo de la venta sin su `uuid`: lo pone el hook al tocar «Generar venta» y lo conserva hasta tener respuesta. */
export type VentaPorEnviar = Omit<components['schemas']['VentaRequest'], 'uuid'>;
export type VentaRegistrada = components['schemas']['VentaResponse'];

const INTENTOS = 5;
/** Espera tras cada intento fallido (el 5.º ya no espera: pasa a «Reintentar»): 1, 2, 4 y 8 s. */
const ESPERAS_MS = [1_000, 2_000, 4_000, 8_000] as const;
const TIEMPO_MAXIMO_MS = 10_000;

export type EstadoDeEnvio =
  | { tipo: 'libre' }
  | { tipo: 'enviando'; intento: number; de: 5; uuid: string; resumen: string }
  | { tipo: 'por-confirmar'; intento: number; de: 5; proximoEnSegundos: number; uuid: string; resumen: string }
  | { tipo: 'sin-confirmar'; uuid: string; resumen: string }
  | { tipo: 'registrada'; venta: VentaRegistrada }
  | { tipo: 'rechazada'; mensaje: string };

type Envio = { uuid: string; venta: VentaPorEnviar; resumen: string };

type OpcionesDeEnvio = {
  /** Se avisa una vez, cuando la API confirma la venta (201 o 200 de un reintento). */
  alRegistrar?: (venta: VentaRegistrada) => void;
};

/**
 * Envía una venta sin duplicarla: el `uuid` se genera al enviar y se conserva hasta una respuesta definitiva (2xx o
 * 4xx). Con la red caída, un 5xx o 10 s sin respuesta se reintenta con el mismo `uuid` (5 intentos, esperando 1, 2, 4
 * y 8 s) y la venta queda «por confirmar»: la API devuelve la misma venta si ya la había registrado. Mientras hay
 * una venta en curso no se acepta otra.
 */
export function useEnvioDeVenta({ alRegistrar }: OpcionesDeEnvio = {}) {
  const consultas = useQueryClient();
  const [estado, setEstado] = useState<EstadoDeEnvio>({ tipo: 'libre' });
  const envio = useRef<Envio | null>(null);
  const enCurso = useRef(false);
  const sinConfirmar = useRef(false);
  const montado = useRef(true);
  const reloj = useRef<{ espera?: ReturnType<typeof setTimeout>; cuenta?: ReturnType<typeof setInterval>; control?: AbortController }>({});
  const alRegistrarActual = useRef(alRegistrar);
  alRegistrarActual.current = alRegistrar;

  const detenerReloj = useCallback(() => {
    clearTimeout(reloj.current.espera);
    clearInterval(reloj.current.cuenta);
    reloj.current.control?.abort();
    reloj.current = {};
  }, []);

  useEffect(() => {
    montado.current = true;
    return () => {
      montado.current = false;
      detenerReloj();
    };
  }, [detenerReloj]);

  const intentar = useCallback(
    async (numero: number) => {
      const actual = envio.current;
      if (actual === null) return;
      const { uuid, resumen } = actual;
      sinConfirmar.current = false;
      const control = new AbortController();
      reloj.current.control = control;
      const limite = setTimeout(() => control.abort(), TIEMPO_MAXIMO_MS);
      setEstado({ tipo: 'enviando', intento: numero, de: INTENTOS, uuid, resumen });
      try {
        const venta = exigir(await clienteApi().POST('/api/v1/ventas', { body: { uuid, ...actual.venta }, signal: control.signal }));
        if (!montado.current) return;
        envio.current = null;
        enCurso.current = false;
        setEstado({ tipo: 'registrada', venta });
        void consultas.invalidateQueries({ queryKey: ['terminal', 'ventas'] });
        void consultas.invalidateQueries({ queryKey: CLAVE_PANEL });
        alRegistrarActual.current?.(venta);
      } catch (error) {
        if (!montado.current) return;
        if (error instanceof ErrorDeApi && error.estado < 500) {
          // Respuesta definitiva: la venta no se registró y el siguiente intento es otra venta (uuid nuevo).
          envio.current = null;
          enCurso.current = false;
          setEstado({ tipo: 'rechazada', mensaje: error.detalle });
          // El precio cambió entre la cotización y la venta: se cotiza de nuevo y el operador confirma.
          if (error.estado === 422 && error.detalle.startsWith('Los pagos suman')) {
            void consultas.invalidateQueries({ queryKey: ['terminal', 'cotizacion'] });
          }
          return;
        }
        // Red caída, 5xx o tiempo agotado: no se sabe si la API la registró, así que se reintenta con el mismo uuid.
        if (numero >= INTENTOS) {
          sinConfirmar.current = true;
          setEstado({ tipo: 'sin-confirmar', uuid, resumen });
          return;
        }
        const esperaMs = ESPERAS_MS[numero - 1] ?? ESPERAS_MS[ESPERAS_MS.length - 1]!;
        let restante = esperaMs / 1_000;
        setEstado({ tipo: 'por-confirmar', intento: numero + 1, de: INTENTOS, proximoEnSegundos: restante, uuid, resumen });
        reloj.current.cuenta = setInterval(() => {
          restante = Math.max(0, restante - 1);
          setEstado((previo) => (previo.tipo === 'por-confirmar' ? { ...previo, proximoEnSegundos: restante } : previo));
        }, 1_000);
        reloj.current.espera = setTimeout(() => {
          clearInterval(reloj.current.cuenta);
          void intentar(numero + 1);
        }, esperaMs);
      } finally {
        clearTimeout(limite);
      }
    },
    [consultas],
  );

  const enviar = useCallback(
    (venta: VentaPorEnviar, resumen: string) => {
      // Un doble toque, un Enter repetido o un envío con otra venta por confirmar no hacen nada.
      if (enCurso.current) return;
      enCurso.current = true;
      envio.current = { uuid: crypto.randomUUID(), venta, resumen };
      void intentar(1);
    },
    [intentar],
  );

  /** Vuelve a enviar con el mismo `uuid` una venta que quedó «sin confirmar». */
  const reintentar = useCallback(() => {
    if (envio.current === null || !sinConfirmar.current) return;
    void intentar(1);
  }, [intentar]);

  return { enviar, reintentar, estado };
}

export type EnvioDeVenta = ReturnType<typeof useEnvioDeVenta>;
