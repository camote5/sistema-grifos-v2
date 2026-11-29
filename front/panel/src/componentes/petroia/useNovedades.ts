import type { RevisionDeAvisos } from '@grifo/compartido/api';
import { useAlRecibir } from '@grifo/compartido/en-vivo';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useRef } from 'react';
import { asistenteApi } from '../../consultas/cliente';
import { CLAVE_AVISOS } from '../../consultas/useAvisosDelAsistente';
import { useChat } from '../../secciones/asistente/useChat';

export const CLAVE_NOVEDADES = ['asistente', 'novedades'] as const;
const CADA_VEINTE_SEGUNDOS = 20_000;

/**
 * Las novedades de la sede en el chat (backend 4.28, «Novedades en el chat»): pide la revisión al entrar, cada 20 s
 * y al llegar el evento en vivo `novedad`. Lo nuevo va a `useChat().recibir` y el `sinLeer` del servidor a la caché de
 * los avisos, que leen el menú y la burbuja: los dos dicen el mismo número.
 *
 * La revisión entrega cada novedad una sola vez: se reparte apenas responde, dentro de la consulta, para que ninguna
 * respuesta se pierda aunque sus datos sean iguales a los de la anterior. Si falla (red, 503, 401) no se muestra nada
 * ni se reintenta: la siguiente vuelta de 20 s lo vuelve a pedir. Con la pestaña oculta TanStack Query no sondea.
 */
export function useNovedades(): void {
  const { recibir } = useChat();
  const recibirActual = useRef(recibir);
  recibirActual.current = recibir;
  const cache = useQueryClient();

  const { refetch } = useQuery({
    queryKey: CLAVE_NOVEDADES,
    queryFn: async () => {
      const revision = await asistenteApi().revisarNovedades();
      // Solo si cambió: cada escritura reinicia el intervalo de 10 minutos de la revisión de avisos, que así nunca llegaría.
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

  // Sin cancelar una revisión en curso: su respuesta ya trae novedades que no se vuelven a entregar.
  useAlRecibir(['novedad'], () => void refetch({ cancelRefetch: false }));
}
