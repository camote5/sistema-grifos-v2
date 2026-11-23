import { claves } from '@grifo/compartido/api';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import type { ReactNode } from 'react';
import { describe, expect, it } from 'vitest';
import { BASE } from '../pruebas/arbol';
import { servidor } from '../pruebas/preparar';
import { iniciarClienteApi } from './cliente';
import { useAnular } from './useAccionesDeComprobante';

describe('useAnular', () => {
  it('al anular un comprobante tambien invalida lo de clientes (deuda y devoluciones de credito)', async () => {
    iniciarClienteApi({ token: async () => 't', renovarTrasRechazo: async () => null }, BASE);
    servidor.use(
      http.post(`${BASE}/api/v1/comprobantes/3/nota-credito`, () => HttpResponse.json({ id: 9 }, { status: 201 })),
      http.get(`${BASE}/api/v1/comprobantes/3`, () => HttpResponse.json({ id: 3, estado: 'ANULADO' })),
    );
    const cliente = new QueryClient();
    cliente.setQueryData(claves.clientes.linea(1), { deuda: 10 });
    cliente.setQueryData(claves.clientes.cuenta(1, undefined), { pagos: [] });
    const envoltura = ({ children }: { children: ReactNode }) => <QueryClientProvider client={cliente}>{children}</QueryClientProvider>;
    const { result } = renderHook(() => useAnular(), { wrapper: envoltura });
    await act(() => result.current.mutateAsync({ id: 3, motivo: '01', descripcion: 'Anulación' }));
    await waitFor(() => expect(cliente.getQueryState(claves.clientes.linea(1))?.isInvalidated).toBe(true));
    expect(cliente.getQueryState(claves.clientes.cuenta(1, undefined))?.isInvalidated).toBe(true);
  });
});
