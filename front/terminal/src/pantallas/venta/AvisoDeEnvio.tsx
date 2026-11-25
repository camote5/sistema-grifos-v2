import { Boton } from '@grifo/compartido/ui';
import type { EstadoDeEnvio } from '../../consultas/useEnvioDeVenta';

type AvisoDeEnvioProps = {
  estado: EstadoDeEnvio;
  /** El navegador dice que no hay red. */
  sinConexion: boolean;
  onReintentar: () => void;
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
 * Avisos del envío de la venta (textos del prototipo Main): venta por confirmar (ámbar), sin confirmar con
 * «Reintentar», rechazo de la API y sin conexión (rojo). El resultado bueno lo anuncia la región en vivo del formulario.
 */
export function AvisoDeEnvio({ estado, sinConexion, onReintentar }: AvisoDeEnvioProps) {
  return (
    <>
      {estado.tipo === 'por-confirmar' && (
        <div role="status" className="t-banner t-banner--ambar">
          {ICONO_REINTENTO}
          <p>
            <strong>Venta por confirmar.</strong> Se cortó la red al registrar {estado.resumen}. Se reintenta con la misma clave (intento{' '}
            {estado.intento} de {estado.de}), así que no se cobra dos veces. No entregues el comprobante todavía.
          </p>
        </div>
      )}
      {estado.tipo === 'sin-confirmar' && (
        <div role="alert" className="t-banner t-banner--ambar">
          {ICONO_REINTENTO}
          <div className="t-banner__cuerpo">
            <p>
              <strong>Venta sin confirmar.</strong> No hubo respuesta al registrar {estado.resumen} tras 5 intentos. Reintenta con la misma clave: no se
              cobra dos veces. No entregues el comprobante todavía.
            </p>
            <Boton variante="primario" onClick={onReintentar}>Reintentar</Boton>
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
