import type { Aviso } from '../../componentes/Aviso';
import type { AccionesDeIslas, Ramal } from '../../consultas/useIslas';

/** Lo que las tarjetas necesitan para escribir: las acciones, el aviso de la página y los ramales libres. */
export type Operaciones = {
  acciones: AccionesDeIslas;
  avisar: (aviso: Aviso) => void;
  ramales: Ramal[];
  /** Hay una escritura en curso: se bloquean los botones para no enviar dos veces. */
  ocupado: boolean;
};
