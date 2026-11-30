import type { RevisionDeAvisos } from '@grifo/compartido/api';
import { useAlRecibir } from '@grifo/compartido/en-vivo';
import { focusManager, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { asistenteApi } from '../../consultas/cliente';
import { CLAVE_AVISOS } from '../../consultas/useAvisosDelAsistente';
import { useChat } from '../../secciones/asistente/useChat';

export const CLAVE_NOVEDADES = ['asistente', 'novedades'] as const;
const CADA_VEINTE_SEGUNDOS = 20_000;

/**
 * Las novedades de la sede en el chat (backend 4.28, «Novedades en el chat»): pide la revisión al entrar, cada 20 s
 * y al llegar el evento en vivo `novedad` (si llega con una revisión en curso, se pide otra apenas termina). Lo nuevo va a `useChat().recibir` y el `sinLeer` del servidor a la caché de
 * los avisos, que leen el menú y la burbuja: los dos dicen el mismo número.
 *
 * La revisión entrega cada novedad una sola vez: se reparte apenas responde, dentro de la consulta, para que ninguna
 * respuesta se pierda aunque sus datos sean iguales a los de la anterior. Si falla (red, 503, 401) no se muestra nada
 * ni se reintenta: la siguiente vuelta de 20 s lo vuelve a pedir. Con la pestaña oculta no se revisa (ni el sondeo de
 * TanStack Query ni el evento en vivo); al volver se revisa una vez. Lo que otra pestaña se llevó lo trae `ChatProvider`
 * del historial, al ver un `sinLeer` mayor.
 */
export function useNovedades(): void {
  const { recibir } = useChat();
  const recibirActual = useRef(recibir);
  recibirActual.current = recibir;
  const cache = useQueryClient();

  // Un evento `novedad` llegado con una revisión en curso: esa revisión pudo salir antes de que la sede la anotara.
  const otraVuelta = useRef(false);

  const { refetch, isFetching } = useQuery({
    queryKey: CLAVE_NOVEDADES,
    queryFn: async () => {
      const revision = await asistenteApi().revisarNovedades();
      // Solo si cambió: el menú y la burbuja no tienen por qué volver a pintar lo mismo.
      const previo = cache.getQueryData<RevisionDeAvisos>(CLAVE_AVISOS);
      if (previo?.sinLeer !== revision.sinLeer) {
        cache.setQueryData<RevisionDeAvisos>(CLAVE_AVISOS, previo === undefined ? { nuevos: [], sinLeer: revision.sinLeer } : { ...previo, sinLeer: revision.sinLeer });
      }
      recibirActual.current(revision.nuevos);
      return revision;
    },
    refetchInterval: CADA_VEINTE_SEGUNDOS,
    retry: false,
  });

  // Con la pestaña oculta no se revisa: la revisión entrega lo nuevo a un solo cliente y se lo quitaría a la pestaña que
  // se está mirando. Se marca vencida, así al volver la consulta se pide sola (aunque no hayan pasado sus 10 s).
  const dejarParaLaVuelta = () => void cache.invalidateQueries({ queryKey: CLAVE_NOVEDADES, refetchType: 'none' });

  // Sin cancelar una revisión en curso (su respuesta trae novedades que no se vuelven a entregar): se pide otra al terminar.
  useAlRecibir(['novedad'], () => {
    if (!focusManager.isFocused()) {
      dejarParaLaVuelta();
      return;
    }
    if (cache.isFetching({ queryKey: CLAVE_NOVEDADES }) > 0) {
      otraVuelta.current = true;
      return;
    }
    void refetch();
  });

  useEffect(() => {
    if (isFetching || !otraVuelta.current) return;
    otraVuelta.current = false;
    if (focusManager.isFocused()) void refetch();
    else dejarParaLaVuelta();
  }, [isFetching, refetch]);
}
