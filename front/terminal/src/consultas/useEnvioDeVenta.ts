import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import type { components, VentaParecida } from '@grifo/compartido/api';
import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef, useState } from 'react';
import { clienteApi } from './cliente';
import { CLAVE_PANEL } from './usePanelDeTerminal';
import { marcarVentaPendiente, olvidarVentaPendiente } from './ventaPendiente';

/** El cuerpo de la venta sin su `uuid`: lo pone el hook al tocar «Generar venta» y lo conserva hasta tener respuesta. */
export type VentaPorEnviar = Omit<components['schemas']['VentaRequest'], 'uuid'>;
export type VentaRegistrada = components['schemas']['VentaResponse'];

const INTENTOS = 5;
/** Espera tras cada intento fallido (el 5.º ya no espera: pasa a «Reintentar»): 1, 2, 4 y 8 s. */
const ESPERAS_MS = [1_000, 2_000, 4_000, 8_000] as const;
const TIEMPO_MAXIMO_MS = 10_000;
/** 4xx que no dicen nada de la venta (sesión vencida, proxy, límite de peticiones): se reintentan con el mismo uuid. */
const TRANSITORIOS = [401, 408, 425, 429];

export type EstadoDeEnvio =
  | { tipo: 'libre' }
  | { tipo: 'enviando'; intento: number; de: 5; uuid: string; resumen: string }
  | { tipo: 'por-confirmar'; intento: number; de: 5; proximoEnSegundos: number; uuid: string; resumen: string }
  | { tipo: 'sin-confirmar'; uuid: string; resumen: string; mensaje?: string | undefined }
  /** La API no la guardó: se parece a una reciente de la caja. Se pregunta «¿Es otra venta?» antes de reenviarla. */
  | { tipo: 'parecida'; uuid: string; resumen: string; parecida: VentaParecida }
  | { tipo: 'registrada'; venta: VentaRegistrada }
  | { tipo: 'rechazada'; mensaje: string };

type Envio = { uuid: string; venta: VentaPorEnviar; resumen: string };

type OpcionesDeEnvio = {
  /** Se avisa una vez, cuando la venta queda registrada (201, 200 de un reintento o hallada en la lista del turno). */
  alRegistrar?: (venta: VentaRegistrada) => void;
};

/**
 * Envía una venta sin duplicarla: el `uuid` se genera al enviar y se conserva hasta una respuesta definitiva. Con la
 * red caída, un 5xx o 10 s sin respuesta se reintenta con el mismo `uuid` (5 intentos, esperando 1, 2, 4 y 8 s) y la
 * venta queda «por confirmar»: la API devuelve la misma venta si ya la había registrado.
 *
 * Solo un 4xx del PRIMER intento libera el formulario con un uuid nuevo (nada pudo registrarse). Una vez que un
 * intento pudo llegar al servidor, un 4xx en un reintento no prueba que la venta no exista: 401, 408, 425 y 429 se
 * reintentan y cualquier otro 4xx muestra el mensaje pero deja la venta sin resolver. Mientras hay una venta en curso
 * no se acepta otra. De «sin confirmar» solo se sale con «reintentar», con `resolverComoRegistrada` (la lista del
 * turno trae el uuid) o con `descartar` (el operador comprobó que no se registró).
 */
export function useEnvioDeVenta({ alRegistrar }: OpcionesDeEnvio = {}) {
  const consultas = useQueryClient();
  const [estado, setEstado] = useState<EstadoDeEnvio>({ tipo: 'libre' });
  const envio = useRef<Envio | null>(null);
  const enCurso = useRef(false);
  const sinConfirmar = useRef(false);
  /** Algún intento de este uuid pudo llegar al servidor sin que sepamos qué pasó (red, 5xx o tiempo agotado). */
  const dudosa = useRef(false);
  const siguiente = useRef<number | null>(null);
  const montado = useRef(true);
  const estadoActual = useRef<EstadoDeEnvio>(estado);
  estadoActual.current = estado;
  const reloj = useRef<{ espera?: ReturnType<typeof setTimeout> | undefined; cuenta?: ReturnType<typeof setInterval>; control?: AbortController }>({});
  const alRegistrarActual = useRef(alRegistrar);
  alRegistrarActual.current = alRegistrar;

  const detenerReloj = useCallback(() => {
    clearTimeout(reloj.current.espera);
    clearInterval(reloj.current.cuenta);
    reloj.current.control?.abort();
    reloj.current = {};
    siguiente.current = null;
  }, []);

  useEffect(() => {
    montado.current = true;
    return () => {
      montado.current = false;
      detenerReloj();
    };
  }, [detenerReloj]);

  /** La venta quedó registrada: todo vuelve a cero y se avisa (en la misma tarea, para que el formulario se reinicie en el mismo render). */
  const registrada = useCallback(
    (venta: VentaRegistrada) => {
      envio.current = null;
      enCurso.current = false;
      sinConfirmar.current = false;
      dudosa.current = false;
      olvidarVentaPendiente();
      alRegistrarActual.current?.(venta);
      setEstado({ tipo: 'registrada', venta });
      void consultas.invalidateQueries({ queryKey: ['terminal', 'ventas'] });
      void consultas.invalidateQueries({ queryKey: CLAVE_PANEL });
    },
    [consultas],
  );

  const intentar = useCallback(
    async (numero: number) => {
      const actual = envio.current;
      if (actual === null) return;
      const { uuid, resumen } = actual;
      sinConfirmar.current = false;
      siguiente.current = null;
      const control = new AbortController();
      reloj.current.control = control;
      const limite = setTimeout(() => control.abort(), TIEMPO_MAXIMO_MS);
      setEstado({ tipo: 'enviando', intento: numero, de: INTENTOS, uuid, resumen });
      try {
        const venta = exigir(await clienteApi().POST('/api/v1/ventas', { body: { uuid, ...actual.venta }, signal: control.signal }));
        if (!montado.current || envio.current !== actual) return;
        registrada(venta);
      } catch (error) {
        if (!montado.current || envio.current !== actual) return;
        const http = error instanceof ErrorDeApi ? error.estado : null;
        if (http !== null && (error as ErrorDeApi).codigo === 'VENTA_PARECIDA' && (error as ErrorDeApi).parecida !== undefined) {
          // Nada se guardó (ni un intento anterior: la API habría devuelto esa venta por su uuid). Se espera la respuesta del operador.
          olvidarVentaPendiente();
          setEstado({ tipo: 'parecida', uuid, resumen, parecida: (error as ErrorDeApi).parecida! });
          return;
        }
        if (http !== null && http < 500) {
          if (!dudosa.current) {
            // Primer intento: nada pudo registrarse. La venta no existe y el siguiente intento es otra (uuid nuevo).
            envio.current = null;
            enCurso.current = false;
            olvidarVentaPendiente();
            setEstado({ tipo: 'rechazada', mensaje: (error as ErrorDeApi).detalle });
            // Un rechazo puede ser porque la caja ya no está abierta (la entregó o la cerró el administrador): se mira el panel.
            void consultas.invalidateQueries({ queryKey: CLAVE_PANEL });
            // El precio cambió entre la cotización y la venta: se cotiza de nuevo y el operador confirma.
            if ((error as ErrorDeApi).codigo === 'PAGOS_NO_SUMAN') void consultas.invalidateQueries({ queryKey: ['terminal', 'cotizacion'] });
            return;
          }
          if (!TRANSITORIOS.includes(http)) {
            // Un intento anterior pudo registrarla: un 4xx ahora no prueba lo contrario. Se dice el motivo y se espera.
            sinConfirmar.current = true;
            setEstado({ tipo: 'sin-confirmar', uuid, resumen, mensaje: (error as ErrorDeApi).detalle });
            return;
          }
        } else {
          dudosa.current = true;
        }
        // Red caída, 5xx, tiempo agotado o un 4xx transitorio tras un intento dudoso: se reintenta con el mismo uuid.
        if (numero >= INTENTOS) {
          sinConfirmar.current = true;
          setEstado({ tipo: 'sin-confirmar', uuid, resumen });
          return;
        }
        const esperaMs = ESPERAS_MS[numero - 1] ?? ESPERAS_MS[ESPERAS_MS.length - 1]!;
        let restante = esperaMs / 1_000;
        siguiente.current = numero + 1;
        setEstado({ tipo: 'por-confirmar', intento: numero + 1, de: INTENTOS, proximoEnSegundos: restante, uuid, resumen });
        reloj.current.cuenta = setInterval(() => {
          restante = Math.max(0, restante - 1);
          setEstado((previo) => (previo.tipo === 'por-confirmar' ? { ...previo, proximoEnSegundos: restante } : previo));
        }, 1_000);
        reloj.current.espera = setTimeout(() => {
          clearInterval(reloj.current.cuenta);
          reloj.current.espera = undefined;
          void intentar(numero + 1);
        }, esperaMs);
      } finally {
        clearTimeout(limite);
      }
    },
    [consultas, registrada],
  );

  // Al volver la red no se espera la cuenta: se reintenta ya, con el mismo uuid.
  useEffect(() => {
    const alVolver = () => {
      if (reloj.current.espera === undefined || siguiente.current === null) return;
      const numero = siguiente.current;
      clearTimeout(reloj.current.espera);
      clearInterval(reloj.current.cuenta);
      reloj.current.espera = undefined;
      void intentar(numero);
    };
    window.addEventListener('online', alVolver);
    return () => window.removeEventListener('online', alVolver);
  }, [intentar]);

  const enviar = useCallback(
    (venta: VentaPorEnviar, resumen: string) => {
      // Un doble toque, un Enter repetido o un envío con otra venta sin resolver no hacen nada.
      if (enCurso.current) return;
      enCurso.current = true;
      dudosa.current = false;
      // confirmaParecida: false dice a la API que esta terminal sabe confirmar: si la venta es igual a una reciente de
      // la caja responde 409 y se pregunta. Sin el campo (un cliente que no conoce la confirmación) no se intercepta.
      envio.current = { uuid: crypto.randomUUID(), venta: { ...venta, confirmaParecida: false }, resumen };
      marcarVentaPendiente();
      void intentar(1);
    },
    [intentar],
  );

  /** «Sí, registrar»: es otra venta. Se reenvía con el mismo `uuid`, marcada como confirmada. */
  const confirmarParecida = useCallback(() => {
    const actual = envio.current;
    if (actual === null || estadoActual.current.tipo !== 'parecida') return;
    envio.current = { ...actual, venta: { ...actual.venta, confirmaParecida: true } };
    marcarVentaPendiente();
    void intentar(1);
  }, [intentar]);

  /** «No, cancelar»: no se vende; el formulario queda como estaba y la próxima venta lleva otro uuid. */
  const cancelarParecida = useCallback(() => {
    if (envio.current === null || estadoActual.current.tipo !== 'parecida') return;
    envio.current = null;
    enCurso.current = false;
    dudosa.current = false;
    setEstado({ tipo: 'libre' });
  }, []);

  /** Vuelve a enviar con el mismo `uuid` una venta que quedó «sin confirmar». */
  const reintentar = useCallback(() => {
    if (envio.current === null || !sinConfirmar.current) return;
    void intentar(1);
  }, [intentar]);

  /** El operador comprobó en las últimas ventas que no se registró: se libera con un uuid nuevo. Solo desde «sin confirmar». */
  const descartar = useCallback(() => {
    if (envio.current === null || !sinConfirmar.current) return;
    detenerReloj();
    envio.current = null;
    enCurso.current = false;
    sinConfirmar.current = false;
    dudosa.current = false;
    olvidarVentaPendiente();
    setEstado({ tipo: 'libre' });
  }, [detenerReloj]);

  /** La lista del turno trae la venta (mismo uuid): estaba registrada. Se da por hecha una sola vez. */
  const resolverComoRegistrada = useCallback(
    (venta: VentaRegistrada) => {
      if (envio.current === null) return;
      detenerReloj();
      registrada(venta);
    },
    [detenerReloj, registrada],
  );

  return { enviar, reintentar, descartar, resolverComoRegistrada, confirmarParecida, cancelarParecida, estado };
}

export type EnvioDeVenta = ReturnType<typeof useEnvioDeVenta>;
