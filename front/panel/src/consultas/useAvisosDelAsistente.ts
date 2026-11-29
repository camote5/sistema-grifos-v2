import type { RevisionDeAvisos } from '@grifo/compartido/api';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback } from 'react';
import { asistenteApi } from './cliente';

export const CLAVE_AVISOS = ['asistente', 'avisos'] as const;
const CADA_DIEZ_MINUTOS = 10 * 60_000;

/**
 * Los avisos que el asistente escribe por iniciativa propia (backend 4.28). El asistente no tiene un proceso que corra
 * solo: revisa cuando el panel se lo pide con la sesión de quien mira, al entrar y cada 10 minutos (la revisión real la
 * limita él a cada pocas horas). El menú, que el Marco monta siempre, mantiene esta lectura; el chat la reutiliza.
 * Si el asistente no responde no se reintenta ni se avisa: es un complemento.
 */
export function useAvisosDelAsistente() {
  return useQuery({
    queryKey: CLAVE_AVISOS,
    queryFn: () => asistenteApi().revisarAvisos(),
    refetchInterval: CADA_DIEZ_MINUTOS,
    staleTime: 60_000,
    retry: false,
  });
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
