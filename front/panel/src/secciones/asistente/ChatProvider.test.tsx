import type { RevisionDeAvisos, TurnoGuardado } from '@grifo/compartido/api';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { iniciarClienteApi } from '../../consultas/cliente';
import { CLAVE_AVISOS } from '../../consultas/useAvisosDelAsistente';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';
import { ChatProvider } from './ChatProvider';
import { useChat } from './useChat';

const RESPUESTA = {
  respuesta: 'Ayer se vendieron S/ 1,024.80 en 42 ventas.',
  origen: 'modelo',
  herramienta: 'ventas',
  verificada: true,
  generadoEn: '2026-11-22T19:05:00-05:00',
};

/** Una novedad o un aviso guardado; sin `gesto`, como uno de antes del 29/11/26. */
function turno(id: number, respuesta: Partial<TurnoGuardado['respuesta']> = {}): TurnoGuardado {
  return {
    id,
    cuando: '2026-11-29T09:00:00-05:00',
    pregunta: '',
    inicio: false,
    respuesta: { respuesta: `novedad ${id}`, origen: 'plantilla', herramienta: 'novedad', verificada: true, generadoEn: '2026-11-29T09:00:00-05:00', aviso: true, ...respuesta },
  };
}

/** Una respuesta que se libera cuando la prueba quiere. */
function compuerta() {
  let abrir: () => void = () => undefined;
  const abierta = new Promise<void>((resolver) => {
    abrir = resolver;
  });
  return { abierta, abrir };
}

/** El proveedor solo, sin pantallas: para mirar su estado. Espera la primera revisión de avisos (que trae `sinLeer: 0`). */
async function enProveedor() {
  iniciarClienteApi({ token: async () => 't', renovarTrasRechazo: async () => null }, BASE);
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const envoltura = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={cliente}>
      <ChatProvider>{children}</ChatProvider>
    </QueryClientProvider>
  );
  const hook = renderHook(() => ({ chat: useChat() }), { wrapper: envoltura });
  await waitFor(() => expect(cliente.getQueryData(CLAVE_AVISOS)).toBeDefined());
  return { ...hook, cliente };
}

describe('ChatProvider', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  describe('en el panel completo', () => {
    /** Sesión de administrador; cuenta los pedidos al historial y si alguna pregunta llegó abortada. */
    function preparar(responder: () => Response | Promise<Response> = () => HttpResponse.json(RESPUESTA)) {
      const visto = { historiales: 0, abortadas: 0 };
      estacionesVacias();
      catalogoDeEstaciones();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
        http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
        http.get(`${BASE}/api/v1/asistente/historial`, () => {
          visto.historiales += 1;
          return HttpResponse.json({ turnos: [], hayMas: false });
        }),
        http.post(`${BASE}/api/v1/asistente/preguntar`, async ({ request }) => {
          const respuesta = await responder();
          if (request.signal.aborted) visto.abortadas += 1;
          return respuesta;
        }),
      );
      return visto;
    }

    it('con avisos ya en el chat, lo ya conversado que llega al abrir la página también baja al final', async () => {
      const llamadas: Element[] = [];
      Element.prototype.scrollIntoView = function (this: Element) {
        llamadas.push(this);
      };
      try {
        preparar();
        const { abierta, abrir } = compuerta();
        servidor.use(
          http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [turno(20, { gesto: 'alerta' })], sinLeer: 1 })),
          http.get(`${BASE}/api/v1/asistente/historial`, async () => {
            await abierta;
            return HttpResponse.json({ turnos: [turno(5)], hayMas: false });
          }),
        );
        montar('/asistente');
        const registro = within(await screen.findByRole('log', { name: 'Conversación con el asistente' }));
        await registro.findByText('novedad 20');
        const antes = llamadas.length;
        abrir();
        await registro.findByText('novedad 5');
        await waitFor(() => expect(llamadas.length).toBeGreaterThan(antes));
      } finally {
        delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView;
      }
    });

    it('abrir la página marca todo como leído aunque la revisión diga sinLeer 0 (lo no leído llegó solo por recibir)', async () => {
      preparar();
      const marcados: number[] = [];
      servidor.use(
        http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [turno(20, { gesto: 'alerta' })], sinLeer: 0 })),
        http.post(`${BASE}/api/v1/asistente/avisos/leidos`, () => {
          marcados.push(1);
          return HttpResponse.json({ sinLeer: 0 });
        }),
      );
      const enrutador = montar('/');
      await screen.findByRole('heading', { level: 1, name: 'Resumen' });
      await act(() => enrutador.navigate('/asistente'));
      const registro = within(await screen.findByRole('log', { name: 'Conversación con el asistente' }));
      expect(await registro.findByText('novedad 20')).toBeInTheDocument();
      // Al abrir, y otra vez si la revisión termina de llegar con la página ya abierta: lo que llega mientras se mira, se lee.
      await waitFor(() => expect(marcados.length).toBeGreaterThanOrEqual(1));
    });

    it('la conversación sigue al desmontar y volver a montar la página del asistente', async () => {
      const visto = preparar();
      const enrutador = montar('/asistente');
      await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
      const usuario = userEvent.setup();
      await usuario.type(screen.getByLabelText('Tu pregunta'), '¿Cuánto se vendió ayer?');
      await usuario.click(screen.getByRole('button', { name: 'Enviar' }));
      await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.');

      await act(() => enrutador.navigate('/'));
      await waitFor(() => expect(screen.queryByRole('log')).not.toBeInTheDocument());
      await act(() => enrutador.navigate('/asistente'));

      const registro = within(await screen.findByRole('log', { name: 'Conversación con el asistente' }));
      expect(registro.getByText('¿Cuánto se vendió ayer?')).toBeInTheDocument();
      expect(registro.getByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
      // Lo ya conversado se carga una sola vez: volver no lo pide de nuevo ni lo pinta dos veces.
      expect(visto.historiales).toBe(1);
      expect(registro.getAllByText('¿Cuánto se vendió ayer?')).toHaveLength(1);
    });

    it('una pregunta en curso no se cancela al cambiar de pantalla y su respuesta aparece al volver', async () => {
      const { abierta, abrir } = compuerta();
      const visto = preparar(async () => {
        await abierta;
        return HttpResponse.json(RESPUESTA);
      });
      const enrutador = montar('/asistente');
      await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
      const usuario = userEvent.setup();
      await usuario.type(screen.getByLabelText('Tu pregunta'), '¿Cuánto se vendió ayer?');
      await usuario.click(screen.getByRole('button', { name: 'Enviar' }));
      expect(screen.getByText('Pensando…')).toBeInTheDocument();

      await act(() => enrutador.navigate('/'));
      await waitFor(() => expect(screen.queryByRole('log')).not.toBeInTheDocument());
      abrir();
      await act(() => enrutador.navigate('/asistente'));

      expect(await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
      expect(screen.queryByText('Consulta cancelada. Tu pregunta sigue escrita.')).not.toBeInTheDocument();
      expect(visto.abortadas).toBe(0);
    });
  });

  it('un turno que llega por la revisión y por el historial se pinta una sola vez', async () => {
    const novedad = turno(9, { gesto: 'alerta' });
    servidor.use(http.get(`${BASE}/api/v1/asistente/historial`, () => HttpResponse.json({ turnos: [turno(8), novedad], hayMas: false })));
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([novedad]));
    act(() => result.current.chat.cargarHistorial());
    await waitFor(() => expect(result.current.chat.mensajes.some((m) => m.tipo === 'asistente' && m.texto === 'novedad 8')).toBe(true));
    const textos = result.current.chat.mensajes.flatMap((m) => (m.tipo === 'asistente' ? [m.texto] : []));
    expect(textos.filter((t) => t === 'novedad 9')).toHaveLength(1);
  });

  it('el gesto es pensando mientras hay una pregunta en curso', async () => {
    const { abierta, abrir } = compuerta();
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/preguntar`, async () => {
        await abierta;
        return HttpResponse.json(RESPUESTA);
      }),
    );
    const { result } = await enProveedor();
    expect(result.current.chat.gesto).toBe('tranquilo');
    act(() => result.current.chat.preguntar('¿Cuánto se vendió ayer?'));
    await waitFor(() => expect(result.current.chat.pendiente).toBe(true));
    expect(result.current.chat.gesto).toBe('pensando');
    abrir();
    await waitFor(() => expect(result.current.chat.pendiente).toBe(false));
    expect(result.current.chat.gesto).toBe('tranquilo');
  });

  it('el gesto es alerta si entre los no leídos hay uno de alerta', async () => {
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'contento' }), turno(2, { gesto: 'alerta' }), turno(3), turno(4, { gesto: 'contento' })]));
    expect(result.current.chat.gesto).toBe('alerta');
    expect(result.current.chat.ultimoNuevo).toMatchObject({ tipo: 'asistente', texto: 'novedad 2' });

    // Solo contentos y tranquilos: gana contento, y entre iguales el más reciente.
    act(() => result.current.chat.marcarLeidos());
    await waitFor(() => expect(result.current.chat.gesto).toBe('tranquilo'));
    act(() => result.current.chat.recibir([turno(5, { gesto: 'contento' }), turno(6), turno(7, { gesto: 'contento' })]));
    expect(result.current.chat.gesto).toBe('contento');
    expect(result.current.chat.ultimoNuevo).toMatchObject({ texto: 'novedad 7' });

    // Uno sin gesto (de antes del 29/11/26) se lee como tranquilo.
    act(() => result.current.chat.marcarLeidos());
    await waitFor(() => expect(result.current.chat.gesto).toBe('tranquilo'));
    act(() => result.current.chat.recibir([turno(8)]));
    expect(result.current.chat.gesto).toBe('tranquilo');
    expect(result.current.chat.ultimoNuevo).toMatchObject({ texto: 'novedad 8' });
  });

  it('un mensaje propio no cambia el gesto ni es ultimoNuevo', async () => {
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta', propio: true })]));
    // Se pinta en el chat, pero no cuenta como no leído.
    expect(result.current.chat.mensajes).toEqual([expect.objectContaining({ tipo: 'asistente', texto: 'novedad 1' })]);
    expect(result.current.chat.gesto).toBe('tranquilo');
    expect(result.current.chat.ultimoNuevo).toBeNull();

    act(() => result.current.chat.recibir([turno(2, { gesto: 'contento' }), turno(3, { gesto: 'alerta', propio: true })]));
    expect(result.current.chat.gesto).toBe('contento');
    expect(result.current.chat.ultimoNuevo).toMatchObject({ texto: 'novedad 2' });
  });

  it('un turno repetido no vuelve a contar como no leído ni cambia ultimoNuevo', async () => {
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta' })]));
    act(() => result.current.chat.marcarLeidos());
    await waitFor(() => expect(result.current.chat.gesto).toBe('tranquilo'));
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta' })]));
    expect(result.current.chat.gesto).toBe('tranquilo');
    expect(result.current.chat.mensajes).toHaveLength(1);
  });

  it('marcarLeidos deja el gesto tranquilo, sin nuevos ni ultimoNuevo, aunque la caché de avisos ya diga 0', async () => {
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta' })]));
    expect(result.current.chat.nuevos).toBe(1);
    act(() => result.current.chat.marcarLeidos());
    expect(result.current.chat.gesto).toBe('tranquilo');
    expect(result.current.chat.nuevos).toBe(0);
    expect(result.current.chat.ultimoNuevo).toBeNull();
  });

  it('una revisión de avisos tardía con sinLeer 0 no borra lo no leído que llegó por recibir', async () => {
    const { result, cliente } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta' })]));
    await act(() => cliente.refetchQueries({ queryKey: CLAVE_AVISOS }));
    expect(result.current.chat.gesto).toBe('alerta');
    expect(result.current.chat.nuevos).toBe(1);
  });

  it('borrar vacía lo no leído, ultimoNuevo y nuevos', async () => {
    servidor.use(http.delete(`${BASE}/api/v1/asistente/historial`, () => HttpResponse.json({})));
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta' })]));
    await act(() => result.current.chat.borrar());
    expect(result.current.chat.mensajes).toHaveLength(0);
    expect(result.current.chat.gesto).toBe('tranquilo');
    expect(result.current.chat.nuevos).toBe(0);
    expect(result.current.chat.ultimoNuevo).toBeNull();
  });

  it('tras borrar, un sinLeer nuevo en la caché de avisos (la revisión de novedades) no devuelve los avisos ya recibidos', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [turno(1, { gesto: 'alerta' })], sinLeer: 1 })),
      http.delete(`${BASE}/api/v1/asistente/historial`, () => HttpResponse.json({})),
      // El sinLeer mayor hace pedir el historial, que tras borrar está vacío.
      http.get(`${BASE}/api/v1/asistente/historial`, () => HttpResponse.json({ turnos: [], hayMas: false })),
    );
    const { result, cliente } = await enProveedor();
    await waitFor(() => expect(result.current.chat.mensajes).toHaveLength(1));
    await act(() => result.current.chat.borrar());
    await act(async () => {
      cliente.setQueryData<RevisionDeAvisos>(CLAVE_AVISOS, (previo) => (previo === undefined ? previo : { ...previo, sinLeer: 2 }));
      // TanStack Query avisa a los observadores en la vuelta siguiente.
      await new Promise((resolver) => setTimeout(resolver, 20));
    });
    expect(result.current.chat.mensajes).toHaveLength(0);
    expect(result.current.chat.nuevos).toBe(0);
    expect(result.current.chat.ultimoNuevo).toBeNull();
  });

  it('un mensaje propio que llega con otros sin leer no cambia el contador, el gesto ni el globito', async () => {
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta' })]));
    act(() => result.current.chat.recibir([turno(2, { gesto: 'tranquilo', propio: true })]));
    expect(result.current.chat.nuevos).toBe(1);
    expect(result.current.chat.gesto).toBe('alerta');
    expect(result.current.chat.ultimoNuevo).toMatchObject({ texto: 'novedad 1' });
  });

  describe('la hora de una novedad', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-11-29T12:00:00-05:00') });
    });
    afterEach(() => vi.useRealTimers());

    it('es la de cuando pasó (generadoEn), no la de cuando se escribió el mensaje; de otro día, con su fecha', async () => {
      const { result } = await enProveedor();
      act(() =>
        result.current.chat.recibir([
          turno(1, { novedad: 'caja_con_faltante', generadoEn: '2026-11-29T08:15:00-05:00' }),
          turno(2, { novedad: 'estacion_bloqueada', generadoEn: '2026-11-28T22:40:00-05:00' }),
          // Un aviso (no es novedad): su hora es la del turno.
          turno(3, { generadoEn: '2026-11-29T07:00:00-05:00' }),
          // El resumen de novedades puede llegar sin generadoEn: la del turno.
          turno(4, { novedad: 'resumen', generadoEn: null as unknown as string }),
        ]),
      );
      const horas = result.current.chat.mensajes.flatMap((m) => (m.tipo === 'asistente' ? [[m.texto, m.hora]] : []));
      expect(horas).toEqual([
        ['novedad 1', '08:15'],
        ['novedad 2', '28/11 22:40'],
        ['novedad 3', '09:00'],
        ['novedad 4', '09:00'],
      ]);
    });
  });

  describe('lo que otra pestaña ya recibió', () => {
    /** El historial responde lo que diga `pagina()`; con `retener` espera a que la prueba lo suelte. */
    function historialFalso(pagina: () => TurnoGuardado[], retener?: Promise<void>) {
      const visto = { historiales: 0 };
      servidor.use(
        http.get(`${BASE}/api/v1/asistente/historial`, async () => {
          visto.historiales += 1;
          if (retener !== undefined) await retener;
          return HttpResponse.json({ turnos: pagina(), hayMas: false });
        }),
      );
      return visto;
    }
    const subirSinLeer = (cliente: QueryClient, sinLeer: number) =>
      act(async () => {
        cliente.setQueryData<RevisionDeAvisos>(CLAVE_AVISOS, (previo) => (previo === undefined ? previo : { ...previo, sinLeer }));
        await new Promise((resolver) => setTimeout(resolver, 20));
      });
    const textos = (chat: ReturnType<typeof useChat>) => chat.mensajes.flatMap((m) => (m.tipo === 'asistente' ? [m.texto] : []));

    it('una revisión con sinLeer mayor y sin nuevos trae del historial solo los avisos que faltan, una vez', async () => {
      const pregunta: TurnoGuardado = { id: 5, cuando: '2026-11-29T08:00:00-05:00', pregunta: '¿Cuánto se vendió ayer?', inicio: true, respuesta: { ...RESPUESTA, origen: 'modelo' } };
      const visto = historialFalso(() => [turno(4), pregunta, turno(6, { gesto: 'alerta' }), turno(7)]);
      servidor.use(http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [], sinLeer: 2 })));
      const { result, cliente } = await enProveedor();
      await waitFor(() => expect(result.current.chat.nuevos).toBe(2));
      // Solo los dos avisos más nuevos que no estaban: ni la conversación ni un aviso ya leído.
      expect(textos(result.current.chat)).toEqual(['novedad 6', 'novedad 7']);
      expect(result.current.chat.gesto).toBe('alerta');
      expect(result.current.chat.ultimoNuevo).toMatchObject({ texto: 'novedad 6' });
      // Otra revisión con el mismo sinLeer no lo vuelve a pedir.
      await act(() => cliente.refetchQueries({ queryKey: CLAVE_AVISOS }));
      await new Promise((resolver) => setTimeout(resolver, 20));
      expect(visto.historiales).toBe(1);
    });

    it('una pregunta hecha en esta pestaña no se repite al traer lo que falta', async () => {
      servidor.use(http.post(`${BASE}/api/v1/asistente/preguntar`, () => HttpResponse.json(RESPUESTA)));
      const guardada: TurnoGuardado = { id: 10, cuando: '2026-11-29T08:00:00-05:00', pregunta: '¿Cuánto se vendió ayer?', inicio: false, respuesta: { ...RESPUESTA, origen: 'modelo' } };
      historialFalso(() => [guardada, turno(11)]);
      const { result, cliente } = await enProveedor();
      act(() => result.current.chat.preguntar('¿Cuánto se vendió ayer?'));
      await waitFor(() => expect(result.current.chat.pendiente).toBe(false));
      await subirSinLeer(cliente, 1);
      await waitFor(() => expect(result.current.chat.nuevos).toBe(1));
      expect(result.current.chat.mensajes.filter((m) => m.tipo === 'persona')).toHaveLength(1);
      expect(textos(result.current.chat)).toEqual([RESPUESTA.respuesta, 'novedad 11']);
    });

    it('no pide el historial otra vez mientras va uno, ni vuelve a pedirlo si no cierra la diferencia', async () => {
      const { abierta, abrir } = compuerta();
      const visto = historialFalso(() => [turno(1)], abierta);
      const { result, cliente } = await enProveedor();
      await subirSinLeer(cliente, 3);
      await subirSinLeer(cliente, 4);
      expect(visto.historiales).toBe(1);
      abrir();
      await waitFor(() => expect(result.current.chat.nuevos).toBe(1));
      await act(() => cliente.refetchQueries({ queryKey: CLAVE_AVISOS }));
      await subirSinLeer(cliente, 4);
      expect(visto.historiales).toBe(1);
    });

    it('si se marca todo leído mientras llega el historial, lo traído se pinta ya leído', async () => {
      const { abierta, abrir } = compuerta();
      historialFalso(() => [turno(1, { gesto: 'alerta' }), turno(2)], abierta);
      const { result, cliente } = await enProveedor();
      await subirSinLeer(cliente, 2);
      act(() => result.current.chat.marcarLeidos());
      abrir();
      await waitFor(() => expect(textos(result.current.chat)).toEqual(['novedad 1', 'novedad 2']));
      expect(result.current.chat.gesto).toBe('tranquilo');
      expect(result.current.chat.nuevos).toBe(0);
      expect(result.current.chat.ultimoNuevo).toBeNull();
    });

    it('si otro equipo leyó lo anterior, el siguiente aviso que se llevó también se trae del historial', async () => {
      const visto = historialFalso(() => [turno(1), turno(2), turno(3), turno(4, { gesto: 'alerta' })]);
      const { result, cliente } = await enProveedor();
      act(() => result.current.chat.recibir([turno(1), turno(2), turno(3)]));
      await subirSinLeer(cliente, 3);
      // Se leyeron en otro equipo: el servidor dice 0 (aquí siguen sin leer, a propósito).
      await subirSinLeer(cliente, 0);
      // Llegó una novedad al otro equipo: aquí solo sube el número.
      await subirSinLeer(cliente, 1);
      await waitFor(() => expect(textos(result.current.chat)).toContain('novedad 4'));
      expect(visto.historiales).toBe(1);
      expect(result.current.chat.ultimoNuevo).toMatchObject({ texto: 'novedad 4' });
      expect(result.current.chat.gesto).toBe('alerta');
    });

    it('al abrir el chat con sinLeer mayor que lo que tiene, vuelve a traer la última página', async () => {
      let pagina: TurnoGuardado[] = [];
      const visto = historialFalso(() => pagina);
      const { result, cliente } = await enProveedor();
      act(() => result.current.chat.cargarHistorial());
      await waitFor(() => expect(visto.historiales).toBe(1));
      // La revisión no encontró nada que traer (el aviso aún no estaba en el historial).
      await subirSinLeer(cliente, 1);
      await waitFor(() => expect(visto.historiales).toBe(2));
      expect(result.current.chat.nuevos).toBe(0);
      pagina = [turno(5)];
      act(() => result.current.chat.cargarHistorial());
      await waitFor(() => expect(result.current.chat.nuevos).toBe(1));
      expect(visto.historiales).toBe(3);
      expect(textos(result.current.chat)).toEqual(['novedad 5']);
    });
  });

  it('nuevos cuenta los no leídos sin los propios', async () => {
    const { result } = await enProveedor();
    act(() => result.current.chat.recibir([turno(1, { gesto: 'alerta', propio: true }), turno(2, { gesto: 'contento' }), turno(3)]));
    expect(result.current.chat.nuevos).toBe(2);
  });

  describe('respuesta en dos tiempos', () => {
    const PROGRESIVA = `${BASE}/api/v1/asistente/preguntar/progresivo`;
    const BLOQUES = [{ titulo: 'Ventas de ayer', grupos: [{ titulo: null, renglones: ['Total: S/ 1,024.80'] }], nota: null }];
    const DATOS = { ...RESPUESTA, respuesta: 'Ayer: S/ 1,024.80.', origen: 'plantilla', bloques: BLOQUES, resumen: null, parcial: true, etapa: 'datos' };
    const FINAL = { ...RESPUESTA, bloques: BLOQUES, resumen: RESPUESTA.respuesta, sugerencias: [{ texto: 'Ventas de hoy', pregunta: '¿Cuánto se vendió hoy?' }], etapa: 'final' };
    const codificar = (objeto: object) => new TextEncoder().encode(`${JSON.stringify(objeto)}\n`);

    /** Envía los datos al instante y lo que diga `despues` cuando la prueba abre la compuerta. */
    function enDosTiempos(despues: (control: ReadableStreamDefaultController<Uint8Array>) => void) {
      const { abierta, abrir } = compuerta();
      servidor.use(
        http.post(PROGRESIVA, () => {
          const cuerpo = new ReadableStream<Uint8Array>({
            async start(control) {
              control.enqueue(codificar(DATOS));
              await abierta;
              despues(control);
            },
          });
          return new HttpResponse(cuerpo, { headers: { 'Content-Type': 'application/x-ndjson' } });
        }),
      );
      return abrir;
    }

    const delAsistente = <M extends { tipo: string }>(mensajes: ReadonlyArray<M>) => mensajes.filter((m) => m.tipo === 'asistente');

    it('pinta los datos mientras la IA redacta y luego los reemplaza por la respuesta completa, en su sitio', async () => {
      const abrir = enDosTiempos((control) => {
        control.enqueue(codificar(FINAL));
        control.close();
      });
      const { result } = await enProveedor();
      act(() => result.current.chat.preguntar('¿Cuánto se vendió ayer?'));
      await waitFor(() => expect(delAsistente(result.current.chat.mensajes)).toHaveLength(1));
      const parcial = delAsistente(result.current.chat.mensajes)[0]!;
      expect(parcial).toMatchObject({ pie: 'Datos del sistema · redactando el resumen…', bloques: BLOQUES, resumen: null });
      expect(result.current.chat.pendiente).toBe(true);
      abrir();
      await waitFor(() => expect(result.current.chat.pendiente).toBe(false));
      const completos = delAsistente(result.current.chat.mensajes);
      expect(completos).toHaveLength(1);
      expect(completos[0]).toMatchObject({ id: parcial.id, resumen: RESPUESTA.respuesta, pie: 'Redactado por la IA con cifras verificadas · consulta ventas', sugerencias: FINAL.sugerencias });
    });

    it('si la redacción no llega, los datos quedan como respuesta y no se muestra un error', async () => {
      const abrir = enDosTiempos((control) => control.close());
      const { result } = await enProveedor();
      act(() => result.current.chat.preguntar('¿Cuánto se vendió ayer?'));
      await waitFor(() => expect(delAsistente(result.current.chat.mensajes)).toHaveLength(1));
      abrir();
      await waitFor(() => expect(result.current.chat.pendiente).toBe(false));
      expect(result.current.chat.mensajes.filter((m) => m.tipo === 'error')).toHaveLength(0);
      expect(delAsistente(result.current.chat.mensajes)[0]).toMatchObject({ pie: 'Respuesta armada con los datos del sistema · consulta ventas', bloques: BLOQUES });
    });
  });
});
