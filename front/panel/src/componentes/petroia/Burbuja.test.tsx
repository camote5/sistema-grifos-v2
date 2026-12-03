import type { RevisionDeAvisos, TurnoGuardado } from '@grifo/compartido/api';
import { focusManager } from '@tanstack/react-query';
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

/** Una novedad guardada, como la escribe el asistente (backend 4.28, «Novedades en el chat»). */
function novedad(id: number, respuesta: Partial<TurnoGuardado['respuesta']> = {}): TurnoGuardado {
  return {
    id,
    cuando: '2026-11-29T09:00:00-05:00',
    pregunta: '',
    inicio: false,
    respuesta: {
      respuesta: `novedad ${id}`,
      origen: 'plantilla',
      herramienta: 'novedad',
      verificada: true,
      generadoEn: '2026-11-29T09:00:00-05:00',
      aviso: true,
      gesto: 'tranquilo',
      ...respuesta,
    },
  };
}

/** Sesión de administrador; la primera revisión de novedades trae `primera` y las siguientes, nada nuevo. */
function preparar(primera: RevisionDeAvisos = { nuevos: [], sinLeer: 0 }) {
  const visto = { revisiones: 0, leidos: 0, historiales: 0 };
  let sinLeer = primera.sinLeer;
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => {
      visto.revisiones += 1;
      return HttpResponse.json(visto.revisiones === 1 ? primera : { nuevos: [], sinLeer });
    }),
    http.post(`${BASE}/api/v1/asistente/avisos/leidos`, () => {
      visto.leidos += 1;
      sinLeer = 0;
      return HttpResponse.json({ sinLeer: 0 });
    }),
    http.get(`${BASE}/api/v1/asistente/historial`, () => {
      visto.historiales += 1;
      return HttpResponse.json({ turnos: [], hayMas: false });
    }),
  );
  return visto;
}

const burbuja = () => screen.getByRole('button', { name: /^Abrir PetroIA/ });
/** La región que anuncia el globito: siempre en la página, vacía mientras no hay nada que decir. */
const globito = () => screen.getByRole('status', { name: 'PetroIA dice' });

describe('Burbuja de PetroIA', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    focusManager.setFocused(undefined);
  });

  it('es un botón llamado «Abrir PetroIA, 3 mensajes sin leer» y muestra el 3 en rojo', async () => {
    preparar({ nuevos: [novedad(1), novedad(2), novedad(3)], sinLeer: 3 });
    montar('/');
    expect(await screen.findByRole('button', { name: 'Abrir PetroIA, 3 mensajes sin leer' })).toBeInTheDocument();
    const contador = burbuja().parentElement!.querySelector('.petroia-burbuja__contador');
    expect(contador).toHaveTextContent('3');
    // El número ya va en el nombre del botón: el círculo rojo no se lee dos veces.
    expect(contador).toHaveAttribute('aria-hidden', 'true');
    expect(css()).toMatch(/\.petroia-burbuja__contador\s*\{[^}]*background:\s*#dc2626/);
  });

  it('dentro de la burbuja va solo la gota, como en el prototipo', async () => {
    preparar();
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const dibujo = burbuja().querySelector('svg')!;
    expect(dibujo).toHaveAttribute('viewBox', '30 4 160 236');
    expect(dibujo.querySelector('.petroia__brazo')).toBeNull();
  });

  it('el globito tiene un borde de 1 px con el token de borde: se separa de las tarjetas también en oscuro', () => {
    expect(css()).toMatch(/\.petroia-globito__burbuja\s*\{[^}]*border:\s*1px solid var\(--g-borde\)/);
  });

  it('en el panel la cabecera lleva «✕ Cerrar PetroIA» en el renglón del título, fuera de las acciones', async () => {
    preparar();
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const usuario = userEvent.setup();
    await usuario.click(burbuja());
    const chat = screen.getByRole('dialog', { name: 'PetroIA' });
    const cerrar = within(chat).getByRole('button', { name: 'Cerrar PetroIA' });
    expect(cerrar).toHaveTextContent('✕');
    expect(within(chat).getByRole('heading', { name: 'PetroIA' }).nextElementSibling).toBe(cerrar);
    expect(cerrar.closest('.asistente-chat__acciones')).toBeNull();
    expect(within(chat).queryByRole('button', { name: 'Cerrar' })).not.toBeInTheDocument();
  });

  it('con un solo mensaje sin leer lo dice en singular', async () => {
    preparar({ nuevos: [novedad(1)], sinLeer: 1 });
    montar('/');
    expect(await screen.findByRole('button', { name: 'Abrir PetroIA, 1 mensaje sin leer' })).toBeInTheDocument();
  });

  it('sin mensajes sin leer se llama «Abrir PetroIA» y no muestra contador', async () => {
    const visto = preparar();
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    await waitFor(() => expect(visto.revisiones).toBeGreaterThan(0));
    expect(burbuja()).toHaveAccessibleName('Abrir PetroIA');
    expect(document.querySelector('.petroia-burbuja__contador')).toBeNull();
    expect(globito()).toBeEmptyDOMElement();
  });

  it('al llegar un mensaje muestra el globito con su texto y lo guarda a los 6 segundos', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'], shouldAdvanceTime: true });
    preparar({ nuevos: [novedad(1, { respuesta: 'El tanque T-01 se quedó sin stock según las ventas.', gesto: 'alerta' })], sinLeer: 1 });
    montar('/');
    await vi.waitFor(() => expect(globito()).toHaveTextContent('El tanque T-01 se quedó sin stock según las ventas.'), { timeout: 5_000 });
    // Un solo mensaje: sin «+N».
    expect(globito()).not.toHaveTextContent('+');
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    expect(globito()).toHaveTextContent('El tanque T-01');
    await act(() => vi.advanceTimersByTimeAsync(1_500));
    expect(globito()).toBeEmptyDOMElement();
    // El contador sigue: el globito se guarda, el mensaje sigue sin leer.
    expect(burbuja()).toHaveAccessibleName('Abrir PetroIA, 1 mensaje sin leer');
  });

  it('un segundo mensaje con el globito a la vista se muestra entero: globito nuevo y la burbuja vuelve a rebotar', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    FuenteFalsa.todas = [];
    // Las animaciones de la burbuja y del contador, a la vista de la prueba (jsdom no las tiene).
    const reinicios: Element[] = [];
    const animacionDe = (elemento: Element) => ({ cancel: () => undefined, play: () => reinicios.push(elemento) });
    (Element.prototype as unknown as { getAnimations: () => unknown[] }).getAnimations = function (this: Element) {
      return [animacionDe(this)];
    };
    try {
      preparar({ nuevos: [novedad(1, { respuesta: 'La estación volvió a operar.' })], sinLeer: 1 });
      let otra = false;
      servidor.use(
        http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => HttpResponse.json({ ticket: 't' })),
        http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () =>
          HttpResponse.json(
            otra
              ? { nuevos: [novedad(2, { respuesta: 'Gasohol Regular pasó de S/ 17.33 a S/ 17.50.' })], sinLeer: 2 }
              : { nuevos: [novedad(1, { respuesta: 'La estación volvió a operar.' })], sinLeer: 1 },
          ),
        ),
      );
      montar('/');
      await waitFor(() => expect(globito()).toHaveTextContent('La estación volvió a operar.'));
      const primero = globito().firstElementChild;
      const reiniciosAntes = reinicios.length;
      await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
      otra = true;
      act(() => FuenteFalsa.todas[0]!.emitir('open'));
      act(() => FuenteFalsa.todas[0]!.emitir('novedad'));
      await waitFor(() => expect(globito()).toHaveTextContent('Gasohol Regular pasó de S/ 17.33 a S/ 17.50.'));
      // Otro nodo: su animación de 6 s empieza de cero en vez de quedar al final (invisible) de la del primero.
      expect(globito().firstElementChild).not.toBe(primero);
      // El rebote y el «pop» vuelven a empezar para el mensaje nuevo.
      const nuevos = reinicios.slice(reiniciosAntes);
      expect(nuevos).toContain(burbuja());
      expect(nuevos).toContain(document.querySelector('.petroia-burbuja__contador'));
    } finally {
      delete (Element.prototype as unknown as { getAnimations?: unknown }).getAnimations;
    }
  });

  it('con varios nuevos el globito muestra el más grave y «+2»', async () => {
    preparar({
      nuevos: [
        novedad(1, { respuesta: 'Gasohol Regular pasó de S/ 17.33 a S/ 17.50.' }),
        novedad(2, { respuesta: 'La caja de Jorge Paucar (turno Mañana) cerró con S/ 20.00 de menos.', gesto: 'alerta' }),
        novedad(3, { respuesta: 'La estación volvió a operar.' }),
      ],
      sinLeer: 3,
    });
    montar('/');
    await waitFor(() => expect(globito()).toHaveTextContent('La caja de Jorge Paucar (turno Mañana) cerró con S/ 20.00 de menos.'));
    expect(globito()).toHaveTextContent('+2');
    expect(globito()).not.toHaveTextContent('Gasohol');
  });

  it('un mensaje propio no muestra globito ni sube el contador', async () => {
    const visto = preparar({ nuevos: [novedad(1, { respuesta: 'Gasohol Regular ahora está a S/ 17.50.', propio: true })], sinLeer: 0 });
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    await waitFor(() => expect(visto.revisiones).toBeGreaterThan(0));
    // Se deja pasar el render que habría mostrado el globito.
    await new Promise((resolver) => setTimeout(resolver, 100));
    expect(globito()).toBeEmptyDOMElement();
    expect(burbuja()).toHaveAccessibleName('Abrir PetroIA');
    expect(document.querySelector('.petroia-burbuja__contador')).toBeNull();
  });

  it('el globito se anuncia con role="status" y no toma el foco', async () => {
    preparar({ nuevos: [novedad(1, { respuesta: 'La estación volvió a operar.' })], sinLeer: 1 });
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const enfocadoAntes = document.activeElement;
    await waitFor(() => expect(globito()).toHaveTextContent('La estación volvió a operar.'));
    expect(globito()).toHaveAttribute('aria-live', 'polite');
    expect(document.activeElement).toBe(enfocadoAntes);
    expect(globito().contains(document.activeElement)).toBe(false);
    expect(within(globito()).queryAllByRole('button')).toHaveLength(0);
  });

  it('al hacer clic despliega el chat titulado PetroIA y marca todo como leído', async () => {
    const visto = preparar({ nuevos: [novedad(1, { respuesta: 'La estación volvió a operar.' }), novedad(2)], sinLeer: 2 });
    montar('/');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Abrir PetroIA, 2 mensajes sin leer' }));
    const chat = screen.getByRole('dialog', { name: 'PetroIA' });
    expect(within(chat).getByRole('heading', { name: 'PetroIA' })).toBeInTheDocument();
    expect(burbuja()).toHaveAttribute('aria-expanded', 'true');
    // Reutiliza la conversación: lo que llegó está ahí y se puede preguntar.
    const registro = within(chat).getByRole('log', { name: 'Conversación con el asistente' });
    expect(within(registro).getByText('La estación volvió a operar.')).toBeInTheDocument();
    expect(within(chat).getByLabelText('Tu pregunta')).toBeInTheDocument();
    await waitFor(() => expect(visto.leidos).toBeGreaterThan(0));
    expect(visto.historiales).toBe(1);
    await waitFor(() => expect(burbuja()).toHaveAccessibleName('Abrir PetroIA'));
    expect(globito()).toBeEmptyDOMElement();
    // El contador del menú dice lo mismo que la burbuja.
    expect(screen.getByRole('link', { name: /^PetroIA/ })).not.toHaveTextContent('sin leer');
  });

  it('se cierra con Escape, con su botón y al hacer clic fuera, y el foco vuelve a la burbuja', async () => {
    preparar();
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const usuario = userEvent.setup();

    await usuario.click(burbuja());
    expect(screen.getByRole('dialog', { name: 'PetroIA' })).toBeInTheDocument();
    // Al abrir, el foco entra al chat.
    expect(screen.getByRole('dialog', { name: 'PetroIA' }).contains(document.activeElement)).toBe(true);
    await usuario.keyboard('{Escape}');
    expect(screen.queryByRole('dialog', { name: 'PetroIA' })).not.toBeInTheDocument();
    expect(burbuja()).toHaveFocus();
    expect(burbuja()).toHaveAttribute('aria-expanded', 'false');

    await usuario.click(burbuja());
    await usuario.click(within(screen.getByRole('dialog', { name: 'PetroIA' })).getByRole('button', { name: 'Cerrar PetroIA' }));
    expect(screen.queryByRole('dialog', { name: 'PetroIA' })).not.toBeInTheDocument();
    expect(burbuja()).toHaveFocus();

    await usuario.click(burbuja());
    // Un clic dentro del chat no lo cierra.
    await usuario.click(within(screen.getByRole('dialog', { name: 'PetroIA' })).getByLabelText('Tu pregunta'));
    expect(screen.getByRole('dialog', { name: 'PetroIA' })).toBeInTheDocument();
    // Un clic fuera, en algo que no toma el foco: el foco vuelve a la burbuja.
    await usuario.click(screen.getByRole('heading', { level: 1, name: 'Resumen' }));
    expect(screen.queryByRole('dialog', { name: 'PetroIA' })).not.toBeInTheDocument();
    await waitFor(() => expect(burbuja()).toHaveFocus());

    // Un clic fuera en algo que sí toma el foco (un enlace): el foco se queda donde se hizo clic.
    await usuario.click(burbuja());
    await usuario.click(screen.getByRole('link', { name: 'Saltar al contenido' }));
    expect(screen.queryByRole('dialog', { name: 'PetroIA' })).not.toBeInTheDocument();
    await new Promise((resolver) => setTimeout(resolver, 20));
    expect(burbuja()).not.toHaveFocus();
  });

  it('Escape en la confirmación de «Borrar historial» no cierra el chat', async () => {
    preparar({ nuevos: [novedad(1)], sinLeer: 1 });
    montar('/');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Abrir PetroIA, 1 mensaje sin leer' }));
    const chat = screen.getByRole('dialog', { name: 'PetroIA' });
    await usuario.click(within(chat).getByRole('button', { name: 'Borrar historial' }));
    const confirmacion = screen.getByRole('dialog', { name: 'Borrar historial' });
    fireEvent.keyDown(within(confirmacion).getByRole('button', { name: 'Cancelar' }), { key: 'Escape' });
    expect(screen.getByRole('dialog', { name: 'PetroIA' })).toBeInTheDocument();
  });

  it('el globito dice la hora en que pasó la novedad, no «ahora»', async () => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-11-29T12:00:00-05:00') });
    preparar({ nuevos: [novedad(1, { respuesta: 'La estación volvió a operar.', novedad: 'estacion_desbloqueada', generadoEn: '2026-11-29T08:15:00-05:00' })], sinLeer: 1 });
    montar('/');
    await waitFor(() => expect(globito()).toHaveTextContent('La estación volvió a operar.'));
    expect(globito()).toHaveTextContent('PetroIA · 08:15');
    expect(globito()).not.toHaveTextContent('ahora');
  });

  it('cerrado al cambiar de pantalla, no se vuelve a abrir solo al regresar ni marca nada como leído', async () => {
    const visto = preparar();
    const enrutador = montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const usuario = userEvent.setup();
    await usuario.click(burbuja());
    expect(screen.getByRole('dialog', { name: 'PetroIA' })).toBeInTheDocument();
    await waitFor(() => expect(visto.leidos).toBe(1));
    await act(() => enrutador.navigate('/cuenta/clave'));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'PetroIA' })).not.toBeInTheDocument());
    await act(() => enrutador.navigate('/'));
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    await new Promise((resolver) => setTimeout(resolver, 50));
    expect(screen.queryByRole('dialog', { name: 'PetroIA' })).not.toBeInTheDocument();
    expect(burbuja()).toHaveAttribute('aria-expanded', 'false');
    expect(visto.leidos).toBe(1);
  });

  it('con la pestaña oculta el chat abierto no marca nada como leído; al volver, sí', async () => {
    const visto = preparar();
    servidor.use(http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [novedad(1, { gesto: 'alerta' })], sinLeer: 1 })));
    focusManager.setFocused(false);
    montar('/asistente');
    expect(await screen.findByText('novedad 1')).toBeInTheDocument();
    await new Promise((resolver) => setTimeout(resolver, 50));
    expect(visto.leidos).toBe(0);
    act(() => focusManager.setFocused(true));
    await waitFor(() => expect(visto.leidos).toBeGreaterThan(0));
  });

  it('no se muestra en la ruta /asistente', async () => {
    const visto = preparar({ nuevos: [novedad(1)], sinLeer: 1 });
    montar('/asistente');
    await screen.findByRole('heading', { level: 1, name: 'PetroIA' });
    await waitFor(() => expect(visto.revisiones).toBeGreaterThan(0));
    expect(screen.queryByRole('button', { name: /Abrir PetroIA/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('status', { name: 'PetroIA dice' })).not.toBeInTheDocument();
    // La revisión sigue: lo que llega se ve en la página.
    expect(await screen.findByText('novedad 1')).toBeInTheDocument();
  });

  it('con prefers-reduced-motion no aplica ninguna animación', () => {
    const hoja = css();
    const movimiento = '@media (prefers-reduced-motion: no-preference)';
    const inicio = hoja.indexOf(movimiento);
    expect(inicio).toBeGreaterThan(-1);
    // El bloque del media query, por llaves balanceadas.
    let profundidad = 0;
    let fin = hoja.indexOf('{', inicio);
    for (let i = fin; i < hoja.length; i += 1) {
      if (hoja[i] === '{') profundidad += 1;
      if (hoja[i] === '}') profundidad -= 1;
      if (profundidad === 0) {
        fin = i;
        break;
      }
    }
    const dentro = hoja.slice(inicio, fin + 1);
    const fuera = hoja.slice(0, inicio) + hoja.slice(fin + 1);
    // Todas las animaciones y transiciones viven dentro del bloque; fuera no queda ninguna.
    expect(fuera).not.toMatch(/animation|@keyframes|transition/);
    expect(dentro).toMatch(/@keyframes/);
    for (const [nombre, duracion] of [
      ['flota', '3.2s'],
      ['saludo', '2.8s'],
      ['parpadeo', '4s'],
      ['alerta', '1.8s'],
      ['brinca', '2s'],
      ['mece', '3.6s'],
    ] as const) {
      expect(dentro).toMatch(new RegExp(`animation:\\s*petroia-${nombre}\\s+${duracion.replace('.', '\\.')}`));
    }
    expect(hoja.match(/@media \(prefers-reduced-motion/g)).toHaveLength(1);
  });
});

/** jsdom no evalúa media queries ni carga hojas: se revisa la hoja tal cual se publica (Vitest corre en `panel/`). */
function css(): string {
  return readFileSync(join(process.cwd(), 'src/componentes/petroia/petroia.css'), 'utf8');
}

describe('Burbuja de PetroIA · en el móvil', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('la burbuja va en la barra de arriba y el chat ocupa toda la pantalla', () => {
    const hoja = css();
    const movil = hoja.slice(hoja.indexOf('@media (max-width: 39.99rem)'));
    expect(movil).toMatch(/\.petroia-burbuja \{[^}]*inset-block-start: 8px;[^}]*inset-block-end: auto;/);
    expect(movil).toMatch(/\.petroia-panel \{[^}]*position: fixed;[^}]*inset-inline: 0;[^}]*block-size: var\(--petroia-alto, 100dvh\);/);
  });

  it('el chat abierto toma el alto y la posición de la parte visible, y los sigue cuando sale el teclado', async () => {
    const oyentes = new Map<string, () => void>();
    const visible = {
      height: 640,
      offsetTop: 0,
      addEventListener: (tipo: string, f: () => void) => oyentes.set(tipo, f),
      removeEventListener: (tipo: string) => oyentes.delete(tipo),
    };
    vi.stubGlobal('visualViewport', visible);
    preparar();
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const usuario = userEvent.setup();
    await usuario.click(burbuja());
    const chat = screen.getByRole('dialog', { name: 'PetroIA' });
    expect(chat.style.getPropertyValue('--petroia-alto')).toBe('640px');
    // Sale el teclado: la parte visible se achica y se desplaza.
    Object.assign(visible, { height: 330, offsetTop: 48 });
    act(() => oyentes.get('resize')?.());
    expect(chat.style.getPropertyValue('--petroia-alto')).toBe('330px');
    expect(chat.style.getPropertyValue('--petroia-arriba')).toBe('48px');
    await usuario.click(within(chat).getByRole('button', { name: 'Cerrar PetroIA' }));
    expect(oyentes.size).toBe(0);
  });
});
