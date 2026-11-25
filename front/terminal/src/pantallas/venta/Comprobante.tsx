import { Campo } from '@grifo/compartido/ui';
import type { DocumentoConsultado } from '../../consultas/useDocumento';

export type TipoDeComprobante = 'BOLETA' | 'FACTURA';

type ComprobanteProps = {
  tipo: TipoDeComprobante;
  onTipo: (tipo: TipoDeComprobante) => void;
  documento: string;
  onDocumento: (numero: string) => void;
  /** Lo que respondió la consulta del documento completo; `cargando` mientras llega. */
  consulta: { estado: 'sin-numero' | 'cargando' | 'error' | 'lista'; datos?: DocumentoConsultado | undefined };
  /** Nombre que escribe el operador cuando la API no pudo verificar el DNI de una boleta. */
  nombre: string;
  onNombre: (texto: string) => void;
};

const soloCifras = (texto: string) => texto.replace(/\D/g, '');

/**
 * 04 · Comprobante: boleta (DNI opcional) o factura (RUC obligatorio). Al completar el número se muestra el nombre
 * que dice la API; si no pudo verificar un DNI, se pide el nombre. Lo del crédito (disponible, placa, kilometraje)
 * está junto al medio de pago, en `DatosDeCredito`.
 */
export function SeccionDeComprobante({ tipo, onTipo, documento, onDocumento, consulta, nombre, onNombre }: ComprobanteProps) {
  const factura = tipo === 'FACTURA';
  const datos = consulta.datos;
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
        {!factura && datos?.valido === true && datos.nombre == null && (
          <Campo etiqueta="Nombre del cliente">
            <input type="text" autoComplete="off" maxLength={150} value={nombre} onChange={(evento) => onNombre(evento.target.value)} />
          </Campo>
        )}
        {datos?.valido === true && datos.mensaje != null && <p role="status" className="t-documento__texto">{datos.mensaje}</p>}
        {factura && lineaDeCredito && !lineaActiva && (
          <p role="status" className="t-aviso t-aviso--ambar">
            Línea de crédito {(datos?.lineaEstado ?? '').toLowerCase()}
            {datos?.lineaMotivo != null && datos.lineaMotivo !== '' ? `: ${datos.lineaMotivo}` : ''}
          </p>
        )}
      </div>
    </section>
  );
}
