import { Pastilla } from '@grifo/compartido/ui';
import type { DatosDeTerminal } from '../../consultas/useTerminales';

/** Activa, sin activar o inactiva: el estado del equipo de la terminal. */
export function EstadoDeTerminal({ terminal }: { terminal: DatosDeTerminal }) {
  if (terminal.activo === false) return <Pastilla tono="gris">Inactiva</Pastilla>;
  return terminal.activada ? <Pastilla tono="verde">Activada</Pastilla> : <Pastilla tono="ambar">Sin activar</Pastilla>;
}
