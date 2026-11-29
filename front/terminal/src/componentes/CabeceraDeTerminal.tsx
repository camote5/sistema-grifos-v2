import { useEstadoDeConexion } from '@grifo/compartido/en-vivo';
import { Boton } from '@grifo/compartido/ui';
import { useEnLinea } from './useEnLinea';
import { useJornada } from '../consultas/useJornada';
import { BarraDeJornada } from './BarraDeJornada';
import { iniciales, islaCorta } from './nombres';

type CabeceraDeTerminalProps = {
  /** Código de la terminal, su isla y su estación, como los manda el panel. */
  terminal: { codigo?: string; islaCodigo?: string; estacionCodigo?: string };
  operador: string;
  onSalir: () => void;
  /** «Entregar caja» abre su diálogo; solo se ofrece con una caja abierta. */
  onEntregarCaja?: () => void;
  /** «Cerrar turno» abre su confirmación; solo se ofrece si el operador tiene una jornada abierta. */
  onCerrarTurno: () => void;
  /**
   * Si hay una venta sin resolver, por qué no se puede salir, cerrar el turno ni entregar la caja: con texto, esos
   * botones quedan deshabilitados y el texto se ve.
   */
  accionesBloqueadasPor?: string;
  /** Si «Salir» no llegó a la API (sin conexión o 5xx): el operador sigue dentro y se le pide reintentar. */
  errorDeSalida?: string;
  /** Mientras «Salir» espera a la API. */
  saliendo?: boolean;
};

type Conexion = { tono: 'vivo' | 'reconectando' | 'sin'; texto: string };

/** Sin red del navegador, «Sin conexión»; con red, «En vivo» si el aviso en vivo está abierto y «Reconectando» si no. */
function conexionDe(enLinea: boolean, estado: ReturnType<typeof useEstadoDeConexion>): Conexion {
  if (!enLinea) return { tono: 'sin', texto: 'Sin conexión' };
  if (estado === 'en-vivo') return { tono: 'vivo', texto: 'En vivo' };
  return { tono: 'reconectando', texto: 'Reconectando' };
}

/**
 * Cabecera de la venta (prototipo Main): terminal, isla y estación, estado de la conexión, la jornada con su contador,
 * el operador, «Entregar caja», «Cerrar turno» y «Salir».
 */
export function CabeceraDeTerminal({ terminal, operador, onSalir, onEntregarCaja, onCerrarTurno, accionesBloqueadasPor, errorDeSalida, saliendo = false }: CabeceraDeTerminalProps) {
  const jornada = useJornada().data;
  const bloqueado = accionesBloqueadasPor !== undefined;
  const conexion = conexionDe(useEnLinea(), useEstadoDeConexion());
  const ubicacion = [`Terminal ${terminal.codigo ?? ''}`, terminal.islaCodigo ? `Isla ${islaCorta(terminal.islaCodigo)}` : undefined]
    .filter(Boolean)
    .join(' · ');

  return (
    <header className="t-cabecera">
      <div className="t-cabecera__identidad">
        <div className="t-cabecera__marca">
          <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M4 21V5a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v16" />
            <path d="M3 21h13" />
            <path d="M6 8h7" />
            <path d="M15 9l3 2v6a1.5 1.5 0 0 0 3 0V8l-3-3" />
          </svg>
          <strong>GRIFO</strong>
        </div>
        <span className="t-cabecera__separador" aria-hidden="true" />
        <div className="t-cabecera__dato">
          <span className="t-cabecera__terminal">{ubicacion}</span>
          <span className="t-cabecera__suave">Estación {terminal.estacionCodigo ?? ''}</span>
        </div>
      </div>
      <div className="t-cabecera__acciones">
        {/* Mientras todo va bien no se ve: solo avisa cuando reconecta o no hay red. El texto sigue para lectores de pantalla. */}
        {conexion.tono === 'vivo' ? (
          <span className="g-solo-lector">{conexion.texto}</span>
        ) : (
          <span className={`t-conexion t-conexion--${conexion.tono}`}>
            <span className="t-conexion__punto" aria-hidden="true" />
            {conexion.texto}
          </span>
        )}
        {jornada != null && <BarraDeJornada jornada={jornada} />}
        <div className="t-cabecera__operador">
          <span className="t-cabecera__avatar" aria-hidden="true">{iniciales(operador)}</span>
          <div className="t-cabecera__dato">
            <span className="t-cabecera__nombre">{operador}</span>
          </div>
        </div>
        <div className="t-cabecera__salida">
          <div className="t-cabecera__botones">
            {onEntregarCaja !== undefined && (
              <Boton className="t-cabecera__boton" onClick={onEntregarCaja} disabled={bloqueado || saliendo}>Entregar caja</Boton>
            )}
            {jornada != null && (
              <Boton className="t-cabecera__boton" onClick={onCerrarTurno} disabled={bloqueado || saliendo}>Cerrar turno</Boton>
            )}
            <Boton className="t-cabecera__boton" onClick={onSalir} disabled={bloqueado || saliendo}>
              {errorDeSalida === undefined ? 'Salir' : 'Reintentar salir'}
            </Boton>
          </div>
          {bloqueado && <span className="t-cabecera__motivo">{accionesBloqueadasPor}</span>}
          {errorDeSalida !== undefined && <span role="alert" className="t-cabecera__motivo t-cabecera__motivo--error">{errorDeSalida}</span>}
        </div>
      </div>
    </header>
  );
}
