import { useMutation } from '@tanstack/react-query';
import { useCallback, useEffect, useRef } from 'react';
import type { TurnoAnterior } from '@grifo/compartido/api';
import { asistenteApi } from './cliente';

/**
 * Pregunta al asistente de IA. No toca la caché de consultas: cada pregunta es una acción, no un dato que
 * se vuelva a pedir. `cancelar()` aborta la petición en curso (el modelo local puede tardar) y al salir de
 * la sección se aborta sola. La conversación NO se guarda aquí ni en el almacenamiento del navegador: quien
 * llama pasa los turnos anteriores en `historial`.
 */
export function usePreguntar() {
  const controlador = useRef<AbortController | null>(null);
  const mutacion = useMutation({
    mutationFn: ({ pregunta, historial }: { pregunta: string; historial: ReadonlyArray<TurnoAnterior> }) => {
      controlador.current = new AbortController();
      return asistenteApi().preguntar(pregunta, controlador.current.signal, historial);
    },
  });
  const cancelar = useCallback(() => controlador.current?.abort(), []);
  useEffect(() => cancelar, [cancelar]);
  return { preguntar: mutacion.mutate, pendiente: mutacion.isPending, cancelar };
}
