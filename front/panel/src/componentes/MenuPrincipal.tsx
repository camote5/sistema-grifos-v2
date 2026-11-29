import { Boton } from '@grifo/compartido/ui';
import { useRef, useSyncExternalStore } from 'react';
import { NavLink, useSearchParams } from 'react-router';
import { ContadorDeAvisos } from './ContadorDeAvisos';
import { ContadorDeSolicitudes } from './ContadorDeSolicitudes';

export type Rol = 'ADMIN' | 'DUENO';

export type GrupoDelMenu = {
  titulo: string;
  items: { a: string; nombre: string; roles?: Rol[]; contador?: 'solicitudes' | 'avisos' }[];
};

/** Las secciones que existen hoy; las partes siguientes del panel agregan las suyas aquí. */
export const GRUPOS_DEL_MENU: GrupoDelMenu[] = [
  {
    titulo: 'Operación',
    items: [
      { a: '/', nombre: 'Resumen' },
      { a: '/comprobantes', nombre: 'Comprobantes' },
      { a: '/cajas', nombre: 'Turnos y cajas' },
      { a: '/islas', nombre: 'Islas' },
      { a: '/tanques', nombre: 'Tanques' },
      { a: '/combustibles', nombre: 'Combustibles' },
    ],
  },
  {
    titulo: 'Personas',
    items: [
      { a: '/personal', nombre: 'Personal', roles: ['ADMIN', 'DUENO'] },
      { a: '/clientes', nombre: 'Clientes', roles: ['ADMIN', 'DUENO'] },
      { a: '/programacion', nombre: 'Programación', roles: ['ADMIN'] },
      { a: '/anomalias', nombre: 'Anomalías', roles: ['ADMIN'] },
    ],
  },
  {
    titulo: 'Análisis',
    items: [
      { a: '/reportes', nombre: 'Reportes' },
      { a: '/asistente', nombre: 'Asistente', contador: 'avisos' },
    ],
  },
  {
    titulo: 'Equipos',
    items: [
      { a: '/terminales', nombre: 'Terminales', roles: ['ADMIN', 'DUENO'] },
      { a: '/solicitudes', nombre: 'Solicitudes de ingreso', roles: ['ADMIN'], contador: 'solicitudes' },
      { a: '/estaciones', nombre: 'Estaciones', roles: ['ADMIN', 'DUENO'] },
      { a: '/historial', nombre: 'Historial de cambios', roles: ['ADMIN', 'DUENO'] },
    ],
  },
];

type MenuPrincipalProps = {
  usuario: { nombre?: string | undefined; username?: string | undefined; rol?: string | undefined };
  alSalir: () => void;
};

const CONSULTA_ANCHA = '(min-width: 64rem)';

const TEXTO_DEL_ROL: Record<Rol, string> = { ADMIN: 'Administrador', DUENO: 'Dueño' };

function textoDelRol(rol: string | undefined): string {
  return rol !== undefined && rol in TEXTO_DEL_ROL ? TEXTO_DEL_ROL[rol as Rol] : (rol ?? '');
}

/** Iniciales de las dos primeras palabras del nombre; sin nombre, del usuario. */
export function iniciales(nombre: string | undefined, username: string | undefined): string {
  const fuente = (nombre?.trim() ? nombre : username) ?? '';
  return fuente
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((palabra) => [...palabra][0]?.toUpperCase() ?? '')
    .join('');
}

/** ¿Cabe el menú como columna fija? Sin matchMedia (pruebas, sin script) se queda en el menú desplegable. */
function usarPantallaAncha(): boolean {
  const suscribir = (aviso: () => void) => {
    if (typeof matchMedia !== 'function') return () => undefined;
    const lista = matchMedia(CONSULTA_ANCHA);
    lista.addEventListener('change', aviso);
    return () => lista.removeEventListener('change', aviso);
  };
  const leer = () => typeof matchMedia === 'function' && matchMedia(CONSULTA_ANCHA).matches;
  return useSyncExternalStore(suscribir, leer, () => false);
}

function IconoSurtidor() {
  return (
    <svg
      className="panel-menu__icono"
      width="26"
      height="26"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d="M4 21V5a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v16" />
      <path d="M3 21h13" />
      <path d="M6 8h7" />
      <path d="M15 9l3 2v6a1.5 1.5 0 0 0 3 0V8l-3-3" />
    </svg>
  );
}

/**
 * Un solo `<nav>` (guía navbar): desde 64 rem es la columna fija de 240 px; por debajo es una barra con
 * el botón «Menú» y el contenido (grupos, usuario, Salir) es un `popover` que ese botón abre. La sección
 * actual la marca NavLink con `aria-current="page"`; el CSS le da fondo, peso y una raya (no solo color).
 */
export function MenuPrincipal({ usuario, alSalir }: MenuPrincipalProps) {
  const ancha = usarPantallaAncha();
  const cuerpo = useRef<HTMLDivElement>(null);
  const rol = usuario.rol;
  // Entre secciones se conserva la estación elegida (?estacion=); las demás búsquedas no.
  const estacion = useSearchParams()[0].get('estacion');
  const busqueda = estacion === null ? '' : `?${new URLSearchParams({ estacion })}`;

  // Al elegir una sección el menú desplegable se cierra (navegar dentro de la SPA no lo hace solo).
  const cerrar = () => {
    if (typeof cuerpo.current?.hidePopover === 'function') cuerpo.current.hidePopover();
  };

  // Un grupo sin secciones visibles para este rol no se muestra.
  const grupos = GRUPOS_DEL_MENU.map((grupo, i) => ({
    ...grupo,
    id: `menu-grupo-${i}`,
    items: grupo.items.filter((item) => item.roles === undefined || (rol !== undefined && item.roles.includes(rol as Rol))),
  })).filter((grupo) => grupo.items.length > 0);

  return (
    <nav className="panel-menu" aria-label="Principal">
      <div className="panel-menu__marca">
        <IconoSurtidor />
        <strong className="panel-menu__nombre">GRIFO</strong>
        <span className="panel-menu__subtitulo">Panel</span>
      </div>
      {!ancha && (
        <Boton className="panel-menu__boton" popoverTarget="menu-principal" aria-controls="menu-principal">
          Menú
        </Boton>
      )}
      <div
        id="menu-principal"
        ref={cuerpo}
        className="panel-menu__cuerpo"
        {...(!ancha && { popover: 'auto' as const })}
        onClick={(evento) => {
          if ((evento.target as HTMLElement).closest('a')) cerrar();
        }}
      >
        {grupos.map((grupo) => (
          <div key={grupo.id} className="panel-menu__grupo">
            <span id={grupo.id} className="panel-menu__titulo">
              {grupo.titulo}
            </span>
            <ul aria-labelledby={grupo.id} className="panel-menu__lista">
              {grupo.items.map((item) => (
                <li key={item.a}>
                  <NavLink to={{ pathname: item.a, search: busqueda }} end={item.a === '/'}>
                    {item.nombre}
                    {item.contador === 'solicitudes' && <ContadorDeSolicitudes />}
                    {item.contador === 'avisos' && <ContadorDeAvisos />}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
        <div className="panel-menu__pie">
          <span className="panel-menu__avatar" aria-hidden="true">
            {iniciales(usuario.nombre, usuario.username)}
          </span>
          <p className="panel-menu__usuario">
            <span className="panel-menu__persona">{usuario.nombre ?? usuario.username}</span>
            <span className="g-solo-lector"> · </span>
            <span className="panel-menu__rol">{textoDelRol(rol)}</span>
          </p>
          <NavLink className="panel-menu__clave" to="/cuenta/clave">
            Cambiar contraseña
          </NavLink>
          <Boton className="panel-menu__salir" onClick={alSalir}>
            Salir
          </Boton>
        </div>
      </div>
    </nav>
  );
}
