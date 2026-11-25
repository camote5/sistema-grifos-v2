import { Boton } from '@grifo/compartido/ui';
import type { EstadoDeEnvio } from '../../consultas/useEnvioDeVenta';

type AvisoDeEnvioProps = {
  estado: EstadoDeEnvio;
  /** El navegador dice que no hay red. */
  sinConexion: boolean;
  onReintentar: () => void;
  /** «La revisé: no se registró»: abre la confirmación para liberar el formulario. */
  onRevisada: () => void;
};

const ICONO_REINTENTO = (
  <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M21 12a9 9 0 1 1-3-6.7" />
    <path d="M21 4v5h-5" />
  </svg>
);

const ICONO_ALERTA = (
  <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M12 9v4" />
    <path d="M12 17h.01" />
    <path d="M10.3 3.9 2.4 18a2 2 0 0 0 1.7 3h15.8a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z" />
  </svg>
);

/**
 * Avisos del envío de la venta (textos del prototipo Main): venta por confirmar (ámbar, con la cuenta atrás),
 * sin confirmar con «Reintentar» y «La revisé: no se registró», rechazo de la API y sin conexión (rojo). El resultado
 * bueno lo anuncia la región en vivo del formulario.
 */
export function AvisoDeEnvio({ estado, sinConexion, onReintentar, onRevisada }: AvisoDeEnvioProps) {
  // Un reintento en curso (del 2.º al 5.º intento) sigue siendo una venta por confirmar.
  const reintentando = estado.tipo === 'enviando' && estado.intento > 1;
  const porConfirmar = estado.tipo === 'por-confirmar' || reintentando;
  return (
    <>
      {porConfirmar && (
        <div role="status" className="t-banner t-banner--ambar">
          {ICONO_REINTENTO}
          <p>
            <strong>Venta por confirmar.</strong> Se cortó la red al registrar {estado.tipo === 'por-confirmar' || estado.tipo === 'enviando' ? estado.resumen : ''}. Se reintenta con la misma clave (intento{' '}
            {estado.tipo === 'por-confirmar' || estado.tipo === 'enviando' ? estado.intento : ''} de 5), así que no se cobra dos veces. No entregues el comprobante todavía.{' '}
            {estado.tipo === 'por-confirmar' ? `Reintentando en ${estado.proximoEnSegundos} s.` : 'Reintentando ahora.'}
          </p>
        </div>
      )}
      {estado.tipo === 'sin-confirmar' && (
        <div role="alert" className="t-banner t-banner--ambar">
          {ICONO_REINTENTO}
          <div className="t-banner__cuerpo">
            <p>
              <strong>Venta sin confirmar.</strong> No hubo respuesta al registrar {estado.resumen}
              {estado.mensaje === undefined ? ' tras 5 intentos' : ''}. Reintenta con la misma clave: no se cobra dos veces. No entregues el comprobante todavía.
              {estado.mensaje !== undefined && ` La API respondió: ${estado.mensaje}`}
            </p>
            <div className="t-banner__acciones">
              <Boton variante="primario" onClick={onReintentar}>Reintentar</Boton>
              <Boton onClick={onRevisada}>La revisé: no se registró</Boton>
            </div>
          </div>
        </div>
      )}
      {estado.tipo === 'rechazada' && (
        <div role="alert" className="t-banner t-banner--rojo">
          {ICONO_ALERTA}
          <p>{estado.mensaje}</p>
        </div>
      )}
      {sinConexion && (
        <div role="alert" className="t-banner t-banner--rojo">
          {ICONO_ALERTA}
          <p>
            <strong>Sin conexión con el servidor.</strong> No se pueden registrar ventas hasta que vuelva la conexión.
          </p>
        </div>
      )}
    </>
  );
}
