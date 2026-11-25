import { Campo, formatoSoles } from '@grifo/compartido/ui';
import type { DocumentoConsultado } from '../../consultas/useDocumento';

export type TipoDeComprobante = 'BOLETA' | 'FACTURA';

type ComprobanteProps = {
  tipo: TipoDeComprobante;
  onTipo: (tipo: TipoDeComprobante) => void;
  documento: string;
  onDocumento: (numero: string) => void;
  /** Lo que respondió la consulta del documento completo; `cargando` mientras llega. */
  consulta: { estado: 'sin-numero' | 'cargando' | 'error' | 'lista'; datos?: DocumentoConsultado | undefined };
  /** Con crédito: placa y kilometraje de la unidad. */
  credito: boolean;
  unidadId: string;
  onUnidad: (id: string) => void;
  kilometraje: string;
  onKilometraje: (texto: string) => void;
};

const soloCifras = (texto: string) => texto.replace(/\D/g, '');

/**
 * 04 · Comprobante: boleta (DNI opcional) o factura (RUC obligatorio). Al completar el número se muestra el nombre
 * que dice la API; con crédito, además, lo disponible, la línea, la placa y el kilometraje.
 */
export function SeccionDeComprobante({ tipo, onTipo, documento, onDocumento, consulta, credito, unidadId, onUnidad, kilometraje, onKilometraje }: ComprobanteProps) {
  const factura = tipo === 'FACTURA';
  const datos = consulta.datos;
  const unidades = datos?.unidades ?? [];
  const lineaActiva = datos?.lineaEstado === 'ACTIVA';
  const lineaDeCredito = datos?.clienteCreditoId != null;

  return (
    <section aria-labelledby="paso-comprobante">
      <h2 id="paso-comprobante" className="t-paso">04 · Comprobante</h2>
      <div className="t-opciones t-opciones--dos">
        {(['BOLETA', 'FACTURA'] as const).map((id) => (
          <button key={id} type="button" className="t-opcion" aria-pressed={tipo === id} onClick={() => onTipo(id)}>
            {id === 'BOLETA' ? 'Boleta' : 'Factura'}
          </button>
        ))}
      </div>
      <div className="t-documento">
        <Campo etiqueta={factura ? 'RUC del cliente' : 'DNI del cliente (opcional)'}>
          <input
            type="text"
            inputMode="numeric"
            autoComplete="off"
            maxLength={factura ? 11 : 8}
            placeholder={factura ? '11 dígitos' : '8 dígitos'}
            value={documento}
            onChange={(evento) => onDocumento(soloCifras(evento.target.value))}
          />
        </Campo>
        {consulta.estado === 'cargando' && <p role="status" className="t-documento__texto">Consultando…</p>}
        {consulta.estado === 'error' && <p role="status" className="t-documento__texto">No se pudo consultar el documento; la API lo verificará al vender</p>}
        {datos !== undefined && datos.valido === false && (
          <p role="alert" className="t-error">{datos.mensaje ?? 'El documento no es válido'}</p>
        )}
        {datos?.valido === true && datos.nombre != null && <p className="t-documento__nombre">{datos.nombre}</p>}
        {datos?.valido === true && datos.mensaje != null && <p role="status" className="t-documento__texto">{datos.mensaje}</p>}
        {factura && lineaDeCredito && !lineaActiva && (
          <p role="status" className="t-aviso t-aviso--ambar">
            Línea de crédito {(datos?.lineaEstado ?? '').toLowerCase()}
            {datos?.lineaMotivo != null && datos.lineaMotivo !== '' ? `: ${datos.lineaMotivo}` : ''}
          </p>
        )}
      </div>
      {credito && datos !== undefined && (
        <div className="t-credito">
          <p className="t-credito__disponible">Disponible {formatoSoles(String(datos.creditoDisponible ?? 0))}</p>
          {datos.creditoDisponible === 0 && <p role="alert" className="t-error">Este cliente no tiene crédito disponible</p>}
          {unidades.length === 0 ? (
            <p role="alert" className="t-error">Este cliente no tiene unidades activas; no se puede vender a crédito</p>
          ) : (
            <>
              <Campo etiqueta="Placa">
                <select value={unidadId} onChange={(evento) => onUnidad(evento.target.value)}>
                  <option value="">Elige la placa</option>
                  {unidades.map((unidad) => (
                    <option key={unidad.id} value={String(unidad.id)}>{unidad.placa}</option>
                  ))}
                </select>
              </Campo>
              <Campo etiqueta="Kilometraje">
                <input
                  type="text"
                  inputMode="numeric"
                  autoComplete="off"
                  maxLength={9}
                  value={kilometraje}
                  onChange={(evento) => onKilometraje(soloCifras(evento.target.value))}
                />
              </Campo>
            </>
          )}
        </div>
      )}
    </section>
  );
}
