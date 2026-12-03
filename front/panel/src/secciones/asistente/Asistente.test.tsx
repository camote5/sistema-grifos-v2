import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const RESPUESTA = {
  respuesta: 'Ayer se vendieron S/ 1,024.80 en 42 ventas.',
  origen: 'modelo',
  herramienta: 'ventas',
  verificada: true,
  generadoEn: '2026-11-22T19:05:00-05:00',
};

type Pedido = { cuerpo: { pregunta: string; historial?: unknown[]; nueva?: boolean }; autorizacion: string | null; cliente: string | null };

/** Lo guardado en el asistente; cada prueba pone lo suyo. Vacío: una persona que aún no conversó. */
let guardado: { turnos: unknown[]; hayMas: boolean } | Response = { turnos: [], hayMas: false };

/** Sesión del rol dado; el asistente responde lo que digan las pruebas (sin modelo real: solo MSW). */
function preparar(responder: (n: number) => Response | Promise<Response> = () => HttpResponse.json(RESPUESTA), rol = 'ADMIN') {
  const pedidos: Pedido[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/asistente/historial`, () => (guardado instanceof Response ? guardado : HttpResponse.json(guardado))),
    http.post(`${BASE}/api/v1/asistente/preguntar`, async ({ request }) => {
      pedidos.push({
        cuerpo: (await request.json()) as Pedido['cuerpo'],
        autorizacion: request.headers.get('Authorization'),
        cliente: request.headers.get('X-Grifo-Cliente'),
      });
      return responder(pedidos.length);
    }),
  );
  return pedidos;
}

/** Una respuesta que se libera cuando la prueba quiere: permite ver el estado «Pensando…». */
function compuerta() {
  let abrir: () => void = () => undefined;
  const abierta = new Promise<void>((resolver) => {
    abrir = resolver;
  });
  return { abierta, abrir };
}

const campo = () => screen.getByLabelText('Tu pregunta');
const enviar = () => screen.getByRole('button', { name: 'Enviar' });

describe('Asistente', () => {
  beforeEach(() => {
    fingirPantalla(true);
    guardado = { turnos: [], hayMas: false };
  });
  afterEach(() => {
    delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView;
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
  });

  it('enviar muestra la pregunta, «Pensando…» y luego la respuesta con su pie y la hora', async () => {
    const { abierta, abrir } = compuerta();
    const pedidos = preparar(async () => {
      await abierta;
      return HttpResponse.json(RESPUESTA);
    });
    montar('/asistente');
    expect(await screen.findByRole('heading', { level: 1, name: 'PetroIA' })).toBeInTheDocument();
    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿Cuánto se vendió ayer?');
    await usuario.click(enviar());

    const conversacion = screen.getByRole('log', { name: 'Conversación con el asistente' });
    expect(within(conversacion).getByText('¿Cuánto se vendió ayer?')).toBeInTheDocument();
    const pensando = screen.getByText('Pensando…');
    expect(pensando.closest('[aria-live="polite"]')).not.toBeNull();
    // mientras piensa, PetroIA asoma al final de la conversación con los tres puntos (decorativo: lo anuncia «Pensando…»)
    const oruga = conversacion.querySelector('.asistente-pensando');
    expect(oruga).not.toBeNull();
    expect(oruga).toHaveAttribute('aria-hidden', 'true');
    expect(oruga!.querySelectorAll('.asistente-oruga i')).toHaveLength(3);
    expect(enviar()).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Cancelar' })).toBeInTheDocument();

    abrir();
    expect(await within(conversacion).findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
    expect(within(conversacion).getByText('Redactado por la IA con cifras verificadas · consulta ventas')).toBeInTheDocument();
    expect(screen.queryByText('Pensando…')).not.toBeInTheDocument();
    expect(conversacion.querySelector('.asistente-pensando')).toBeNull();
    expect(campo()).toHaveValue('');
    // El mismo fetch con sesión del resto del panel: token y cabecera de navegador.
    expect(pedidos).toEqual([{ cuerpo: { pregunta: '¿Cuánto se vendió ayer?' }, autorizacion: 'Bearer token-1', cliente: 'navegador' }]);
  });

  it('una respuesta armada con datos del sistema lo dice; fuera de alcance no nombra consulta', async () => {
    preparar(() => HttpResponse.json({ ...RESPUESTA, origen: 'plantilla', herramienta: 'fuera_de_alcance', respuesta: 'Respondo sobre ventas.' }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    expect(await screen.findByText('Respuesta armada con los datos del sistema')).toBeInTheDocument();
  });

  it('un doble clic en Enviar manda una sola pregunta', async () => {
    const { abierta, abrir } = compuerta();
    const pedidos = preparar(async () => {
      await abierta;
      return HttpResponse.json(RESPUESTA);
    });
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿Cuánto se vendió ayer?');
    await usuario.dblClick(enviar());
    abrir();
    await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.');
    expect(pedidos).toHaveLength(1);
  });

  it('«Cancelar» aborta, quita «Pensando…» y deja la pregunta escrita para reenviarla', async () => {
    const { abierta } = compuerta();
    const pedidos = preparar((n) => (n === 1 ? abierta.then(() => HttpResponse.json(RESPUESTA)) : HttpResponse.json(RESPUESTA)));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿Cuánto se vendió ayer?');
    await usuario.click(enviar());
    await usuario.click(await screen.findByRole('button', { name: 'Cancelar' }));

    await waitFor(() => expect(screen.queryByText('Pensando…')).not.toBeInTheDocument());
    expect(campo()).toHaveValue('¿Cuánto se vendió ayer?');
    expect(screen.queryByRole('log')?.textContent ?? '').not.toContain('Ayer se vendieron');
    expect(screen.getByText('Consulta cancelada. Tu pregunta sigue escrita.')).toBeInTheDocument();
    expect(enviar()).toBeEnabled();

    await usuario.click(enviar());
    expect(await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
    expect(pedidos).toHaveLength(2);
  });

  it('un 503 dice que no esta disponible y «Reintentar» repite la misma pregunta sin duplicarla', async () => {
    const pedidos = preparar((n) => (n === 1 ? new HttpResponse(null, { status: 503 }) : HttpResponse.json(RESPUESTA)));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿Cuánto se vendió ayer?');
    await usuario.click(enviar());

    expect(await screen.findByText('El asistente no está disponible en este momento. Intenta en unos minutos.')).toBeInTheDocument();
    await usuario.click(screen.getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
    expect(pedidos.map((p) => p.cuerpo.pregunta)).toEqual(['¿Cuánto se vendió ayer?', '¿Cuánto se vendió ayer?']);
    expect(screen.getAllByText('¿Cuánto se vendió ayer?')).toHaveLength(1);
    expect(screen.queryByText('El asistente no está disponible en este momento. Intenta en unos minutos.')).not.toBeInTheDocument();
  });

  it('un error de red tambien dice que no esta disponible', async () => {
    preparar(() => HttpResponse.error());
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    expect(await screen.findByText('El asistente no está disponible en este momento. Intenta en unos minutos.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeInTheDocument();
  });

  it('un 4xx muestra el detail de la respuesta, sin «Reintentar»', async () => {
    preparar(() => HttpResponse.json({ detail: 'El asistente es para el dueño y el administrador' }, { status: 403 }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    expect(await screen.findByText('El asistente es para el dueño y el administrador')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Reintentar' })).not.toBeInTheDocument();
  });

  it('cada mensaje nuevo se desplaza dentro del registro con scroll (el centinela vive dentro del role="log")', async () => {
    const llamadas: Element[] = [];
    // jsdom no trae scrollIntoView: se simula y el `afterEach` lo retira.
    Element.prototype.scrollIntoView = function (this: Element) {
      llamadas.push(this);
    };
    preparar();
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿Cuánto se vendió ayer?');
    await usuario.click(enviar());
    await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.');
    const registro = screen.getByRole('log', { name: 'Conversación con el asistente' });
    expect(llamadas.length).toBeGreaterThan(0);
    expect(llamadas.at(-1)!.closest('[role="log"]')).toBe(registro);
  });

  it('el registro con scroll se alcanza con el teclado y el error no lleva role="alert" dentro', async () => {
    preparar(() => new HttpResponse(null, { status: 503 }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    expect(screen.getByRole('log', { name: 'Conversación con el asistente' })).toHaveAttribute('tabindex', '0');
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    await screen.findByText('El asistente no está disponible en este momento. Intenta en unos minutos.');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('un borrador escrito no se pisa al tocar una sugerencia ni al reintentar', async () => {
    const pedidos = preparar((n) => (n === 1 ? new HttpResponse(null, { status: 503 }) : HttpResponse.json(RESPUESTA)));
    montar('/asistente');
    const grupo = await screen.findByRole('group', { name: 'Sugerencias' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'borrador a medias');
    await usuario.click(within(grupo).getByRole('button', { name: 'Ventas de ayer' }));
    await screen.findByText('El asistente no está disponible en este momento. Intenta en unos minutos.');
    expect(campo()).toHaveValue('borrador a medias');
    await usuario.click(screen.getByRole('button', { name: 'Reintentar' }));
    await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.');
    expect(campo()).toHaveValue('borrador a medias');
    expect(pedidos).toHaveLength(2);
  });

  it('una guía del tutorial trae el enlace a su sección y las otras guías a un toque', async () => {
    const guia = {
      ...RESPUESTA,
      origen: 'plantilla',
      herramienta: 'tutorial',
      respuesta: 'Contar y cerrar una caja. 1. Entra a «Turnos y cajas».',
      bloques: [{ titulo: 'Contar y cerrar una caja', grupos: [{ titulo: null, renglones: ['1. Entra a «Turnos y cajas».', '2. Toca «Cerrar caja».'] }], nota: null }],
      destino: 'cajas',
      sugerencias: [{ texto: 'Ver otras guías', pregunta: '¿Qué guías tienes?' }],
    };
    const lista = { ...RESPUESTA, origen: 'plantilla', herramienta: 'tutorial', respuesta: 'Puedo guiarte paso a paso.', sugerencias: [{ texto: 'Contar y cerrar una caja', pregunta: '¿Cómo cierro una caja?' }] };
    const pedidos = preparar((n) => HttpResponse.json(n === 1 ? guia : lista));
    const enrutador = montar('/asistente');
    const usuario = userEvent.setup();
    await usuario.click(within(await screen.findByRole('group', { name: 'Sugerencias' })).getByRole('button', { name: 'Guías de uso' }));
    const registro = within(screen.getByRole('log'));
    // los pasos van en una lista numerada: el número lo pone la lista, no el texto (si no, saldría viñeta y número)
    const segundo = await registro.findByText('Toca «Cerrar caja».');
    expect(segundo.closest('ol')).not.toBeNull();
    expect(registro.queryByText('2. Toca «Cerrar caja».')).toBeNull();
    expect(registro.getByText('Guía de uso del panel')).toBeInTheDocument();
    expect(registro.getByRole('link', { name: 'Ir a Turnos y cajas' })).toHaveAttribute('href', '/cajas');
    // una guía no es un aviso: tocar su texto no saca del chat
    await usuario.click(registro.getByText('Toca «Cerrar caja».'));
    expect(enrutador.state.location.pathname).toBe('/asistente');
    // «Ver otras guías» pregunta en el chat
    await usuario.click(registro.getByRole('button', { name: 'Ver otras guías' }));
    expect(await registro.findByRole('button', { name: 'Contar y cerrar una caja' })).toBeInTheDocument();
    expect(pedidos.map((p) => p.cuerpo.pregunta)).toEqual(['¿Qué guías tienes?', '¿Qué guías tienes?']);
  });

  it('una guía que dice cuál es se pinta con sus pasos en línea de tiempo, los rótulos, la nota y «Ir a…» como acción principal', async () => {
    const guia = {
      ...RESPUESTA,
      origen: 'plantilla',
      herramienta: 'tutorial',
      guia: 'cerrar_caja',
      respuesta: 'Contar y cerrar una caja. 1. Entra a «Turnos y cajas». 2. Toca «Cerrar caja».',
      bloques: [
        { titulo: 'Contar y cerrar una caja', grupos: [{ titulo: null, renglones: ['1. Entra a «Turnos y cajas».', '2. Toca «Cerrar caja».'] }], nota: 'El sistema calcula la diferencia.' },
      ],
      destino: 'cajas',
      sugerencias: [{ texto: 'Ver otras guías', pregunta: '¿Qué guías tienes?' }],
    };
    preparar(() => HttpResponse.json(guia));
    montar('/asistente');
    expect(await screen.findByRole('heading', { level: 1, name: 'PetroIA' })).toBeInTheDocument();
    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿Cómo cierro una caja?');
    await usuario.click(enviar());
    const registro = within(screen.getByRole('log'));
    const pasos = (await registro.findByText('Cerrar caja')).closest('ol')!;
    expect(pasos).toHaveClass('asistente-guia__pasos');
    expect(within(pasos).getAllByRole('listitem').map((li) => li.textContent)).toEqual(['Entra a Turnos y cajas.', 'Toca Cerrar caja.']);
    // lo que va entre «» es el nombre de un botón o de una pantalla: se pinta como rótulo
    expect(registro.getByText('Cerrar caja')).toHaveClass('asistente-rotulo');
    expect(registro.getByText('2 pasos')).toBeInTheDocument();
    expect(registro.getByText('El sistema calcula la diferencia.')).toHaveClass('asistente-guia__nota');
    const ir = registro.getByRole('link', { name: 'Ir a Turnos y cajas' });
    expect(ir).toHaveAttribute('href', '/cajas');
    expect(ir).toHaveClass('g-boton--primario');
    expect(registro.getByRole('button', { name: 'Ver otras guías' })).toBeInTheDocument();
  });

  it('la lista de guías se pinta como tarjetas agrupadas por el área del menú, con su pantalla y sus pasos', async () => {
    const lista = {
      ...RESPUESTA,
      origen: 'plantilla',
      herramienta: 'tutorial',
      respuesta: 'Puedo guiarte paso a paso.',
      bloques: undefined,
      sugerencias: [
        { texto: 'Contar y cerrar una caja', pregunta: '¿Cómo cierro una caja?', guia: 'cerrar_caja', destino: 'cajas', pasos: 4 },
        { texto: 'Aprobar el ingreso de un operador', pregunta: '¿Cómo apruebo el ingreso de un operador?', guia: 'aprobar_ingreso', destino: 'solicitudes', pasos: 3 },
        { texto: 'Programar los turnos de la semana', pregunta: '¿Cómo programo los turnos?', guia: 'programar_turnos', destino: 'programacion', pasos: 4 },
        { texto: 'Una guía de un asistente más nuevo', pregunta: '¿Cómo hago lo nuevo?', guia: 'algo_nuevo', destino: 'seccion_nueva', pasos: 2 },
      ],
    };
    const pedidos = preparar((n) => HttpResponse.json(n === 1 ? lista : RESPUESTA));
    montar('/asistente');
    const usuario = userEvent.setup();
    await usuario.click(within(await screen.findByRole('group', { name: 'Sugerencias' })).getByRole('button', { name: 'Guías de uso' }));
    const registro = within(screen.getByRole('log'));
    const caja = await registro.findByRole('button', { name: 'Contar y cerrar una caja' });
    expect(caja).toHaveClass('asistente-guia-tarjeta');
    expect(caja).toHaveTextContent('Turnos y cajas · 4 pasos');
    // agrupadas como en el menú; una sección que este panel no conoce va aparte y sin nombre de pantalla
    expect(within(registro.getByRole('region', { name: 'Operación' })).getAllByRole('button')).toHaveLength(1);
    expect(within(registro.getByRole('region', { name: 'Equipos' })).getByRole('button', { name: 'Aprobar el ingreso de un operador' })).toHaveTextContent('Solicitudes de ingreso · 3 pasos');
    expect(within(registro.getByRole('region', { name: 'Personas' })).getAllByRole('button')).toHaveLength(1);
    expect(within(registro.getByRole('region', { name: 'Otras guías' })).getByRole('button', { name: 'Una guía de un asistente más nuevo' })).toHaveTextContent('2 pasos');
    // tocar una tarjeta pregunta en el chat
    await usuario.click(caja);
    await waitFor(() => expect(pedidos.map((p) => p.cuerpo.pregunta)).toEqual(['¿Qué guías tienes?', '¿Cómo cierro una caja?']));
  });

  it('el DUENO ve 3 sugerencias y el ADMIN las 6', async () => {
    preparar(undefined, 'DUENO');
    montar('/asistente');
    const grupo = await screen.findByRole('group', { name: 'Sugerencias' });
    expect(within(grupo).getAllByRole('button').map((b) => b.textContent)).toEqual(['Ventas de ayer', 'Stock de tanques', 'Merma del mes']);
  });

  it('el ADMIN ve las sugerencias de personal, y tocar una la envia', async () => {
    const pedidos = preparar();
    montar('/asistente');
    const grupo = await screen.findByRole('group', { name: 'Sugerencias' });
    expect(within(grupo).getAllByRole('button').map((b) => b.textContent)).toEqual([
      'Ventas de ayer',
      'Stock de tanques',
      'Merma del mes',
      'Turnos de mañana',
      'Tardanzas de hoy',
      'Anomalías de la semana',
      'Guías de uso',
    ]);
    await userEvent.setup().click(within(grupo).getByRole('button', { name: 'Tardanzas de hoy' }));
    expect(await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
    expect(pedidos[0]!.cuerpo.pregunta).toBe('¿Quién llegó tarde hoy?');
  });

  it('al abrir carga lo ya conversado, con su estructura, el corte de cada conversación y la memoria del último hilo', async () => {
    const de = (herramienta: string) => ({ herramienta, periodo: 'hoy', fecha: null, trabajador: null, elemento: null, comprobante: null, sede: null });
    guardado = {
      hayMas: false,
      turnos: [
        { id: 1, cuando: '2026-11-20T09:00:00-05:00', pregunta: '¿merma del mes?', inicio: true, respuesta: { ...RESPUESTA, respuesta: 'Merma vieja.', herramienta: 'merma', contexto: de('merma') } },
        { id: 2, cuando: '2026-11-27T21:30:00-05:00', pregunta: '¿Quién trabaja mañana?', inicio: true, respuesta: { ...RESPUESTA, respuesta: 'Horario en prosa.', herramienta: 'horario', contexto: de('horario'), resumen: null, bloques: [{ titulo: 'Horario de mañana', grupos: [{ titulo: null, renglones: ['Mañana: Ana'] }], nota: null }] } },
        { id: 3, cuando: '2026-11-27T21:31:00-05:00', pregunta: 'gracias', inicio: false, respuesta: { ...RESPUESTA, respuesta: 'Con gusto.', herramienta: 'conversacion', contexto: de('conversacion') } },
      ],
    };
    const pedidos = preparar();
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    expect(await registro.findByText('Merma vieja.')).toBeInTheDocument();
    expect(registro.getByText('Horario de mañana')).toBeInTheDocument();
    expect(registro.getByRole('listitem')).toHaveTextContent('Mañana: Ana');
    expect(registro.getAllByText('Nueva conversación')).toHaveLength(1); // el corte entre las dos; el primer turno no lleva
    expect(registro.getAllByText('20/11 09:00', { exact: false })).toHaveLength(2); // un mensaje de otro día dice su día
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    const usuario = userEvent.setup();
    await usuario.type(campo(), '¿y pasado mañana?');
    await usuario.click(enviar());
    await waitFor(() => expect(pedidos).toHaveLength(1));
    // Solo el último hilo y solo las consultas con datos: ni la merma de la conversación anterior ni el «gracias».
    expect(pedidos[0]!.cuerpo).toEqual({ pregunta: '¿y pasado mañana?', historial: [{ pregunta: '¿Quién trabaja mañana?', ...de('horario') }] });
  });

  it('«Ver mensajes anteriores» trae la página anterior del historial y la pone arriba', async () => {
    const turno = (id: number) => ({ id, cuando: '2026-11-27T10:00:00-05:00', pregunta: `pregunta ${id}`, inicio: false, respuesta: { ...RESPUESTA, respuesta: `respuesta ${id}` } });
    preparar();
    const pedidas: Array<string | null> = [];
    servidor.use(
      http.get(`${BASE}/api/v1/asistente/historial`, ({ request }) => {
        const antes = new URL(request.url).searchParams.get('antes');
        pedidas.push(antes);
        return HttpResponse.json(antes === null ? { turnos: [turno(7), turno(8)], hayMas: true } : { turnos: [turno(5), turno(6)], hayMas: false });
      }),
    );
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    await registro.findByText('respuesta 8');
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Ver mensajes anteriores' }));
    await registro.findByText('respuesta 5');
    expect(pedidas).toEqual([null, '7']);
    expect(screen.queryByRole('button', { name: 'Ver mensajes anteriores' })).not.toBeInTheDocument();
    const textos = registro.getAllByText(/^respuesta \d$/).map((p) => p.textContent);
    expect(textos).toEqual(['respuesta 5', 'respuesta 6', 'respuesta 7', 'respuesta 8']);
  });

  it('si el historial no responde, el asistente se abre en blanco y funciona', async () => {
    guardado = new HttpResponse(null, { status: 404 });
    preparar();
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    expect(await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
  });

  it('«Borrar historial» pide confirmación, borra en el asistente y vacía la conversación', async () => {
    let borrados = 0;
    preparar();
    servidor.use(
      http.delete(`${BASE}/api/v1/asistente/historial`, () => {
        borrados += 1;
        return HttpResponse.json({ borrados: 1 });
      }),
    );
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.');
    await usuario.click(screen.getByRole('button', { name: 'Borrar historial' }));
    expect(borrados).toBe(0); // todavía no: falta confirmar
    await usuario.click(await screen.findByRole('button', { name: 'Sí, borrar' }));
    await waitFor(() => expect(screen.queryByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).not.toBeInTheDocument());
    expect(borrados).toBe(1);
    expect(screen.getByText('Historial borrado.')).toBeInTheDocument();
  });

  it('la conversacion no va al almacenamiento del navegador y «Nueva conversación» corta el hilo sin borrarla', async () => {
    preparar();
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    await screen.findByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    await usuario.click(screen.getByRole('button', { name: 'Nueva conversación' }));
    await usuario.click(screen.getByRole('button', { name: 'Nueva conversación' })); // dos veces no pone dos cortes
    const registro = within(screen.getByRole('log'));
    expect(registro.getByText('Ayer se vendieron S/ 1,024.80 en 42 ventas.')).toBeInTheDocument();
    expect(registro.getAllByText('Nueva conversación')).toHaveLength(1);
  });

  it('cada pregunta lleva los turnos anteriores con su contexto, y «Nueva conversación» los olvida', async () => {
    const contexto = { herramienta: 'ventas', periodo: 'hoy', fecha: null, trabajador: null, elemento: null, comprobante: null, sede: null };
    const pedidos = preparar((n) => HttpResponse.json({ ...RESPUESTA, respuesta: `respuesta ${n}`, contexto }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    const preguntar = async (texto: string, n: number) => {
      await usuario.type(campo(), texto);
      await usuario.click(enviar());
      await screen.findByText(`respuesta ${n}`);
    };
    await preguntar('¿Cuánto se vendió hoy?', 1);
    await preguntar('¿y ayer?', 2);
    expect(pedidos[0]!.cuerpo).toEqual({ pregunta: '¿Cuánto se vendió hoy?' });
    expect(pedidos[1]!.cuerpo).toEqual({ pregunta: '¿y ayer?', historial: [{ pregunta: '¿Cuánto se vendió hoy?', ...contexto }] });

    for (let n = 3; n <= 6; n++) await preguntar(`pregunta ${n}`, n);
    expect(pedidos[5]!.cuerpo.historial).toHaveLength(4);
    expect((pedidos[5]!.cuerpo.historial as Array<{ pregunta: string }>).map((t) => t.pregunta)).toEqual(['¿y ayer?', 'pregunta 3', 'pregunta 4', 'pregunta 5']);

    await usuario.click(screen.getByRole('button', { name: 'Nueva conversación' }));
    await preguntar('otra vez', 7);
    expect(pedidos[6]!.cuerpo).toEqual({ pregunta: 'otra vez', nueva: true }); // sin historial, y marcada como inicio
    await preguntar('y otra', 8);
    expect(pedidos[7]!.cuerpo.nueva).toBeUndefined(); // solo la primera tras el corte
  });

  it('un saludo no ocupa sitio en el historial: solo se guardan las consultas con datos', async () => {
    const de = (herramienta: string) => ({ herramienta, periodo: 'hoy', fecha: null, trabajador: null, elemento: null, comprobante: null, sede: null });
    const pedidos = preparar((n) => HttpResponse.json({ ...RESPUESTA, respuesta: `respuesta ${n}`, contexto: de(n === 2 ? 'conversacion' : n === 3 ? 'fuera_de_alcance' : 'ventas') }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    for (const [n, texto] of ['¿Cuánto se vendió hoy?', 'gracias', '¿va a llover?', '¿y ayer?'].entries()) {
      await usuario.type(campo(), texto);
      await usuario.click(enviar());
      await screen.findByText(`respuesta ${n + 1}`);
    }
    expect((pedidos[3]!.cuerpo.historial as Array<{ pregunta: string }>).map((t) => t.pregunta)).toEqual(['¿Cuánto se vendió hoy?']);
  });

  it('una respuesta sin contexto (un asistente sin actualizar) no entra al historial', async () => {
    const pedidos = preparar((n) => HttpResponse.json({ ...RESPUESTA, respuesta: `respuesta ${n}` }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    await screen.findByText('respuesta 1');
    await usuario.type(campo(), '¿y ayer?');
    await usuario.click(enviar());
    await screen.findByText('respuesta 2');
    expect(pedidos[1]!.cuerpo).toEqual({ pregunta: '¿y ayer?' });
  });

  it('un saludo no dice «cifras verificadas»: no trae cifras', async () => {
    preparar(() => HttpResponse.json({ ...RESPUESTA, respuesta: 'Hola, Manuel. ¿En qué te ayudo?', herramienta: 'conversacion' }));
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    const usuario = userEvent.setup();
    await usuario.type(campo(), 'hola');
    await usuario.click(enviar());
    await screen.findByText('Hola, Manuel. ¿En qué te ayudo?');
    expect(screen.queryByText(/cifras verificadas/)).not.toBeInTheDocument();
    expect(screen.getByText('Conversación · sin datos del sistema')).toBeInTheDocument();
  });

  it('una respuesta con bloques se pinta con su título, sus grupos y un renglón por elemento, no como un párrafo', async () => {
    preparar(() =>
      HttpResponse.json({
        ...RESPUESTA,
        respuesta: 'Horario de mañana (28/11/2026): Mañana: Ana, Rosa; Tarde: Luis.',
        origen: 'plantilla',
        herramienta: 'horario',
        resumen: null,
        bloques: [
          {
            titulo: 'Horario de mañana (28/11/2026)',
            grupos: [
              { titulo: null, renglones: ['Mañana: Ana, Rosa', 'Tarde: Luis'] },
              { titulo: 'Descansan', renglones: ['Elena'] },
            ],
            nota: 'Programación vigente.',
          },
        ],
      }),
    );
    const usuario = userEvent.setup();
    await montar('/asistente');
    await usuario.type(await screen.findByLabelText('Tu pregunta'), '¿Quién trabaja mañana?{Enter}');
    const registro = within(screen.getByRole('log'));
    expect(await registro.findByText('Horario de mañana (28/11/2026)')).toBeInTheDocument();
    expect(registro.getAllByRole('listitem').map((li) => li.textContent)).toEqual(['Mañana: Ana, Rosa', 'Tarde: Luis', 'Elena']);
    expect(registro.getByText('Descansan')).toBeInTheDocument();
    expect(registro.getByText('Programación vigente.')).toBeInTheDocument();
    // El párrafo de siempre no se repite debajo de la estructura.
    expect(registro.queryByText(/Mañana: Ana, Rosa; Tarde: Luis/)).not.toBeInTheDocument();
  });

  it('si redactó la IA, su frase va como resumen sobre los bloques', async () => {
    preparar(() =>
      HttpResponse.json({
        ...RESPUESTA,
        resumen: RESPUESTA.respuesta,
        bloques: [{ titulo: 'Ventas de ayer', grupos: [{ titulo: null, renglones: ['Total vendido: S/ 1,024.80 en 42 ventas'] }], nota: null }],
      }),
    );
    const usuario = userEvent.setup();
    await montar('/asistente');
    await usuario.type(await screen.findByLabelText('Tu pregunta'), 'ventas de ayer{Enter}');
    const registro = within(screen.getByRole('log'));
    expect(await registro.findByText(RESPUESTA.respuesta)).toBeInTheDocument();
    expect(registro.getByText('Ventas de ayer')).toBeInTheDocument();
    expect(registro.getAllByRole('listitem')).toHaveLength(1);
  });

  it('un bloque de solo texto (un saludo) se pinta como texto normal, no como título', async () => {
    preparar(() =>
      HttpResponse.json({ ...RESPUESTA, herramienta: 'conversacion', respuesta: 'Hasta luego.', resumen: null, bloques: [{ titulo: 'Hasta luego.', grupos: [], nota: null }] }),
    );
    const usuario = userEvent.setup();
    await montar('/asistente');
    await usuario.type(await screen.findByLabelText('Tu pregunta'), 'chau{Enter}');
    const texto = await within(screen.getByRole('log')).findByText('Hasta luego.');
    expect(texto).toHaveClass('asistente-burbuja__texto');
    expect(texto).not.toHaveClass('asistente-bloque__titulo');
  });

  it('con bloques en null (una respuesta rara) pinta el texto y no se rompe', async () => {
    preparar(() => HttpResponse.json({ ...RESPUESTA, bloques: null, resumen: null }));
    const usuario = userEvent.setup();
    await montar('/asistente');
    await usuario.type(await screen.findByLabelText('Tu pregunta'), 'ventas de ayer{Enter}');
    expect(await within(screen.getByRole('log')).findByText(RESPUESTA.respuesta)).toBeInTheDocument();
  });

  it('sin bloques (un asistente sin actualizar) pinta el texto de la respuesta', async () => {
    preparar();
    const usuario = userEvent.setup();
    await montar('/asistente');
    await usuario.type(await screen.findByLabelText('Tu pregunta'), 'ventas de ayer{Enter}');
    const registro = within(screen.getByRole('log'));
    expect(await registro.findByText(RESPUESTA.respuesta)).toBeInTheDocument();
    expect(registro.queryByRole('list')).not.toBeInTheDocument();
  });

  it('el contador cuenta hasta 500 y el campo no admite mas', async () => {
    preparar();
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    expect(campo()).toHaveAttribute('maxLength', '500');
    await userEvent.setup().type(campo(), 'hola');
    expect(screen.getByText('4/500')).toBeInTheDocument();
  });

  it('el menu tiene «PetroIA» en «Análisis»', async () => {
    preparar();
    montar('/asistente');
    const grupo = await screen.findByRole('list', { name: 'Análisis' });
    expect(within(grupo).getByRole('link', { name: 'PetroIA' })).toHaveAttribute('href', '/asistente');
  });
});

const AVISO = {
  id: 9,
  cuando: '2026-11-28T09:00:00-05:00',
  pregunta: '',
  inicio: false,
  respuesta: {
    respuesta: 'Jorge Huamán (E01) descuadró 5 de sus 9 cierres.',
    resumen: 'Jorge Huamán (E01) descuadró 5 de sus 9 cierres.',
    origen: 'modelo',
    herramienta: 'aviso',
    verificada: true,
    aviso: true,
    generadoEn: '2026-11-28T09:00:00-05:00',
    bloques: [{ titulo: 'Cajas que no cuadran: Jorge Huamán', grupos: [{ titulo: null, renglones: ['Cierres descuadrados: 5 de 9 (55.60 %)', 'Propuesta: revisar con esa persona sus cierres.'] }], nota: null }],
    contexto: { herramienta: 'cajas', periodo: 'mes', tipo: 'caja_descuadre_operador', trabajador: 'Jorge Huamán', sede: 'E01' },
  },
};

describe('Asistente · avisos por iniciativa', () => {
  beforeEach(() => {
    fingirPantalla(true);
    guardado = { turnos: [], hayMas: false };
  });
  afterEach(() => {
    delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView;
    vi.unstubAllGlobals();
  });

  /** El asistente revisa y entrega `nuevos`; cuenta cuántas veces se marcó como leído. */
  function conAvisos(nuevos: unknown[], sinLeer: number) {
    const marcados: number[] = [];
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos, sinLeer })),
      // La revisión de novedades de la burbuja trae el mismo `sinLeer` del servidor, hasta que se marca como leído.
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => HttpResponse.json({ nuevos: [], sinLeer: marcados.length > 0 ? 0 : sinLeer })),
      http.post(`${BASE}/api/v1/asistente/avisos/leidos`, () => {
        marcados.push(1);
        return HttpResponse.json({ sinLeer: 0 });
      }),
    );
    return marcados;
  }

  it('fuera del chat el menú cuenta los avisos sin leer', async () => {
    preparar();
    conAvisos([AVISO], 2);
    montar('/reportes');
    const enlace = await screen.findByRole('link', { name: /PetroIA/ });
    await waitFor(() => expect(enlace).toHaveTextContent('2 avisos sin leer'));
  });

  it('un aviso guardado se pinta sin pregunta, marcado como aviso, con su propuesta y el botón para ver el detalle', async () => {
    const pedidos = preparar(() => HttpResponse.json({ ...RESPUESTA, herramienta: 'cajas', respuesta: 'Cajas del mes: 5 de 9.' }));
    guardado = { turnos: [AVISO], hayMas: false };
    const marcados = conAvisos([], 1);
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    expect(await registro.findByText('Aviso del asistente')).toBeInTheDocument();
    expect(registro.getByText('Cajas que no cuadran: Jorge Huamán')).toBeInTheDocument();
    expect(registro.getByText('Propuesta: revisar con esa persona sus cierres.')).toBeInTheDocument();
    expect(registro.getByText('Redactado por la IA con cifras verificadas · tú decides qué hacer')).toBeInTheDocument();
    // sin burbuja de pregunta vacía
    expect(document.querySelectorAll('.asistente-burbuja--propia')).toHaveLength(0);
    // al abrir el chat queda leído y el contador del menú desaparece
    await waitFor(() => expect(marcados).toHaveLength(1));
    expect(screen.getByRole('link', { name: /PetroIA/ })).not.toHaveTextContent('sin leer');

    await userEvent.setup().click(registro.getByRole('button', { name: 'Ver los cierres del mes' }));
    expect(await registro.findByText('Cajas del mes: 5 de 9.')).toBeInTheDocument();
    // la pregunta de seguimiento lleva el aviso como turno anterior, con su título como pregunta
    expect(pedidos[0]!.cuerpo).toMatchObject({
      pregunta: '¿Qué cajas no cuadraron este mes?',
      historial: [{ pregunta: 'Cajas que no cuadran: Jorge Huamán', herramienta: 'cajas', periodo: 'mes', trabajador: 'Jorge Huamán' }],
    });
  });

  it('un aviso con destino lleva con un enlace a la sección del panel donde se atiende', async () => {
    preparar();
    guardado = { turnos: [{ ...AVISO, respuesta: { ...AVISO.respuesta, destino: 'cajas' } }], hayMas: false };
    conAvisos([], 0);
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    expect(await registro.findByRole('link', { name: 'Ir a Turnos y cajas' })).toHaveAttribute('href', '/cajas');
    // el botón de seguimiento sigue ahí, al lado
    expect(registro.getByRole('button', { name: 'Ver los cierres del mes' })).toBeInTheDocument();
  });

  it('tocar el aviso en cualquier parte también lleva a su sección; tocar el botón de seguimiento, no', async () => {
    preparar(() => HttpResponse.json({ ...RESPUESTA, herramienta: 'cajas', respuesta: 'Cajas del mes: 5 de 9.' }));
    guardado = { turnos: [{ ...AVISO, respuesta: { ...AVISO.respuesta, destino: 'cajas' } }], hayMas: false };
    conAvisos([], 0);
    const enrutador = montar('/asistente');
    const usuario = userEvent.setup();
    const registro = within(await screen.findByRole('log'));
    // el botón de seguimiento pregunta en el chat: no saca de la conversación
    await usuario.click(await registro.findByRole('button', { name: 'Ver los cierres del mes' }));
    expect(await registro.findByText('Cajas del mes: 5 de 9.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/asistente');
    // el cuerpo del aviso lleva a la sección
    await usuario.click(registro.getByText('Cajas que no cuadran: Jorge Huamán'));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/cajas'));
  });

  it('tocar un aviso sin destino no lleva a ningún lado', async () => {
    preparar();
    guardado = { turnos: [AVISO], hayMas: false };
    conAvisos([], 0);
    const enrutador = montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    await userEvent.setup().click(await registro.findByText('Cajas que no cuadran: Jorge Huamán'));
    expect(enrutador.state.location.pathname).toBe('/asistente');
  });

  it('un aviso sin destino, o con una sección que el panel no conoce, no pinta enlace', async () => {
    preparar();
    guardado = { turnos: [AVISO, { ...AVISO, id: 10, respuesta: { ...AVISO.respuesta, destino: 'seccion_que_no_existe' } }], hayMas: false };
    conAvisos([], 0);
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    expect(await registro.findAllByText('Aviso del asistente')).toHaveLength(2);
    expect(registro.queryByRole('link')).not.toBeInTheDocument();
  });

  it('un aviso de SUNAT trae el botón para ver el estado de los envíos', async () => {
    const pedidos = preparar(() => HttpResponse.json({ ...RESPUESTA, herramienta: 'envios_sunat', respuesta: 'Envíos a SUNAT: 3 pendientes.' }));
    const sunat = { ...AVISO, respuesta: { ...AVISO.respuesta, contexto: { herramienta: 'envios_sunat', periodo: 'hoy', tipo: 'sunat_sin_entregar', trabajador: null, sede: 'E01' } } };
    guardado = { turnos: [sunat], hayMas: false };
    conAvisos([], 0);
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    await userEvent.setup().click(await registro.findByRole('button', { name: 'Ver los envíos a SUNAT' }));
    expect(await registro.findByText('Envíos a SUNAT: 3 pendientes.')).toBeInTheDocument();
    expect(pedidos[0]!.cuerpo).toMatchObject({ pregunta: '¿Cómo van los envíos a SUNAT?' });
  });

  it('un aviso sin herramienta en su contexto (venta duplicada) no trae botón', async () => {
    preparar();
    const duplicada = { ...AVISO, respuesta: { ...AVISO.respuesta, contexto: { periodo: 'hoy', tipo: 'venta_posible_duplicada', trabajador: null, sede: 'E01' } } };
    guardado = { turnos: [duplicada], hayMas: false };
    conAvisos([], 0);
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    expect(await registro.findByText('Aviso del asistente')).toBeInTheDocument();
    expect(registro.queryByRole('button', { name: /^Ver / })).not.toBeInTheDocument();
  });

  it('un aviso que llega con la revisión y también está en el historial se pinta una sola vez', async () => {
    preparar();
    guardado = { turnos: [AVISO], hayMas: false };
    conAvisos([AVISO], 1);
    montar('/asistente');
    const registro = within(await screen.findByRole('log'));
    expect(await registro.findByText('Cajas que no cuadran: Jorge Huamán')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('link', { name: /PetroIA/ })).not.toHaveTextContent('sin leer'));
    expect(registro.getAllByText('Aviso del asistente')).toHaveLength(1);
  });

  it('si el asistente no puede revisar, el panel sigue igual y sin contador', async () => {
    preparar();
    servidor.use(http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => new HttpResponse(null, { status: 503 })));
    montar('/asistente');
    expect(await screen.findByRole('heading', { level: 1, name: 'PetroIA' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /PetroIA/ })).not.toHaveTextContent('sin leer');
  });

  it('con el chat vacío, al administrador se le presenta PetroIA y se le ofrecen las guías', async () => {
    const pedidos = preparar();
    montar('/asistente');
    expect(await screen.findByText(/Hola, soy PetroIA/)).toBeInTheDocument();
    await userEvent.setup().click(screen.getByRole('button', { name: 'Ver las guías de uso' }));
    await waitFor(() => expect(pedidos[0]?.cuerpo.pregunta).toBe('¿Qué guías tienes?'));
  });

  it('con el chat vacío, el dueño ve la invitación de siempre, sin las guías del panel', async () => {
    preparar(undefined, 'DUENO');
    montar('/asistente');
    expect(await screen.findByText('¿Qué quieres consultar? Elige una sugerencia o escribe tu pregunta.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Ver las guías de uso' })).not.toBeInTheDocument();
  });
});
