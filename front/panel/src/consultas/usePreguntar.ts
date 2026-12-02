import { useMutation } from '@tanstack/react-query';
import { useCallback, useEffect, useRef } from 'react';
import type { RespuestaAsistente, TurnoAnterior } from '@grifo/compartido/api';
import { asistenteApi } from './cliente';

/**
 * Pregunta al asistente de IA. No toca la caché de consultas: cada pregunta es una acción, no un dato que
 * se vuelva a pedir. `cancelar()` aborta la petición en curso (el modelo local puede tardar) y al desmontarse
 * quien lo usa (`ChatProvider`, en el `Marco`: al cerrar sesión) se aborta sola. La conversación NO se guarda aquí
 * ni en el almacenamiento del navegador (la guarda el asistente en su máquina): quien llama pasa los turnos anteriores en `historial`.
 */
export function usePreguntar() {
  const controlador = useRef<AbortController | null>(null);
  const mutacion = useMutation({
    mutationFn: ({
      pregunta,
      historial,
      nueva = false,
      alTenerDatos,
    }: {
      pregunta: string;
      historial: ReadonlyArray<TurnoAnterior>;
      nueva?: boolean;
      /** Con él la pregunta se hace en dos tiempos: recibe los datos antes de que la IA termine de redactar. */
      alTenerDatos?: (parcial: RespuestaAsistente) => void;
    }) => {
      controlador.current = new AbortController();
      if (alTenerDatos !== undefined) return asistenteApi().preguntarEnDosTiempos(pregunta, alTenerDatos, controlador.current.signal, historial, nueva);
      return asistenteApi().preguntar(pregunta, controlador.current.signal, historial, nueva);
    },
  });
  const cancelar = useCallback(() => controlador.current?.abort(), []);
  useEffect(() => cancelar, [cancelar]);
  return { preguntar: mutacion.mutate, pendiente: mutacion.isPending, cancelar };
}
