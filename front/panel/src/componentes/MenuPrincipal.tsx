import { Boton } from '@grifo/compartido/ui';
import { useRef, useSyncExternalStore } from 'react';
import { NavLink } from 'react-router';

type MenuPrincipalProps = {
  usuario: { nombre?: string | undefined; rol?: string | undefined };
  alSalir: () => void;
};

const CONSULTA_ANCHA = '(min-width: 40rem)';

/** ¿Caben los enlaces en línea? Sin matchMedia (pruebas, sin script) se queda en el menú desplegable. */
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

/**
 * Un solo `<nav>` (guía navbar): en pantalla angosta la lista es un `popover` abierto por el botón
 * «Menú»; en ancha se quita el atributo y la lista queda en línea. La sección actual la marca
 * NavLink con `aria-current="page"`; el CSS le agrega una raya inferior (no solo color).
 */
export function MenuPrincipal({ usuario, alSalir }: MenuPrincipalProps) {
  const ancha = usarPantallaAncha();
  const lista = useRef<HTMLUListElement>(null);

  // Al elegir una sección el menú desplegable se cierra (navegar dentro de la SPA no lo hace solo).
  const cerrar = () => {
    if (typeof lista.current?.hidePopover === 'function') lista.current.hidePopover();
  };

  return (
    <nav className="panel-menu" aria-label="Principal">
      {!ancha && (
        <Boton className="panel-menu__boton" popoverTarget="menu-principal" aria-controls="menu-principal">
          Menú
        </Boton>
      )}
      <ul
        id="menu-principal"
        ref={lista}
        className="panel-menu__lista"
        {...(!ancha && { popover: 'auto' as const })}
        onClick={(evento) => {
          if ((evento.target as HTMLElement).closest('a')) cerrar();
        }}
      >
        <li>
          <NavLink to="/" end>
            Resumen
          </NavLink>
        </li>
        <li>
          <NavLink to="/comprobantes">Comprobantes</NavLink>
        </li>
        <li className="panel-menu__usuario">
          <span>{usuario.nombre}</span> <small>{usuario.rol}</small>
        </li>
        <li>
          <Boton onClick={alSalir}>Salir</Boton>
        </li>
      </ul>
    </nav>
  );
}
