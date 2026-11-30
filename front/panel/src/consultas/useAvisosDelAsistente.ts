import type { RevisionDeAvisos } from '@grifo/compartido/api';
import { focusManager, useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect } from 'react';
import { asistenteApi } from './cliente';

export const CLAVE_AVISOS = ['asistente', 'avisos'] as const;
const CADA_DIEZ_MINUTOS = 10 * 60_000;

/**
 * Los avisos que el asistente escribe por iniciativa propia (backend 4.28). El asistente no tiene un proceso que corra
 * solo: revisa cuando el panel se lo pide con la sesión de quien mira, al entrar y cada 10 minutos (la revisión real la
 * limita él a cada pocas horas; el reloj de 10 minutos es `useRevisionDeAvisosCadaDiezMinutos`). El menú, que el Marco monta
 * siempre, mantiene esta lectura; el chat la reutiliza.
 * Si el asistente no responde no se reintenta ni se avisa: es un complemento.
 */
export function useAvisosDelAsistente() {
  return useQuery({
    queryKey: CLAVE_AVISOS,
    queryFn: () => asistenteApi().revisarAvisos(),
    staleTime: 60_000,
    retry: false,
  });
}

/**
 * La revisión de avisos cada 10 minutos, con su propio reloj: con `refetchInterval` cada escritura en la caché (el
 * `sinLeer` de las novedades, marcar como leído) reiniciaba la espera y la revisión podía no llegar nunca. Se monta una
 * sola vez (en `ChatProvider`); con la pestaña oculta no pide nada, como TanStack Query (al volver, la consulta vencida
 * se pide sola). No cancela una revisión en curso: su respuesta trae avisos que no se vuelven a entregar.
 */
export function useRevisionDeAvisosCadaDiezMinutos() {
  const cache = useQueryClient();
  useEffect(() => {
    const reloj = setInterval(() => {
      if (focusManager.isFocused()) void cache.refetchQueries({ queryKey: CLAVE_AVISOS, type: 'active' }, { cancelRefetch: false });
    }, CADA_DIEZ_MINUTOS);
    return () => clearInterval(reloj);
  }, [cache]);
}

/** Marca todo como leído (al abrir el chat) y pone el contador del menú en cero sin esperar otra revisión. */
export function useMarcarAvisosLeidos() {
  const cache = useQueryClient();
  return useCallback(() => {
    cache.setQueryData<RevisionDeAvisos>(CLAVE_AVISOS, (previo) => (previo === undefined ? previo : { ...previo, sinLeer: 0 }));
    asistenteApi()
      .marcarAvisosLeidos()
      .catch(() => undefined);
  }, [cache]);
}
