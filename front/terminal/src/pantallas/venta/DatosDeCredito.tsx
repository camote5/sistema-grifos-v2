import { Campo, formatoSoles } from '@grifo/compartido/ui';
import type { DocumentoConsultado } from '../../consultas/useDocumento';

type DatosDeCreditoProps = {
  /** Lo que respondió la API del RUC elegido: disponible y unidades activas. */
  cliente: DocumentoConsultado;
  unidadId: string;
  onUnidad: (id: string) => void;
  kilometraje: string;
  onKilometraje: (texto: string) => void;
};

const soloCifras = (texto: string) => texto.replace(/\D/g, '');

/** Con Crédito: lo disponible del cliente y la placa y el kilometraje de la unidad (obligatorios). */
export function DatosDeCredito({ cliente, unidadId, onUnidad, kilometraje, onKilometraje }: DatosDeCreditoProps) {
  const unidades = cliente.unidades ?? [];
  const disponible = cliente.creditoDisponible ?? 0;
  return (
    <div className="t-credito">
      <p className="t-credito__disponible">Disponible {formatoSoles(String(disponible))}</p>
      {disponible <= 0 && <p role="alert" className="t-error">Este cliente no tiene crédito disponible</p>}
      {unidades.length === 0 ? (
        <p role="alert" className="t-error">Este cliente no tiene unidades activas; no se puede vender a crédito</p>
      ) : (
        <div className="t-credito__campos">
          <Campo etiqueta="Placa">
            <select value={unidadId} onChange={(evento) => onUnidad(evento.target.value)}>
              <option value="">Elige la placa</option>
              {unidades.map((unidad) => (
                <option key={unidad.id} value={String(unidad.id)}>{unidad.placa}</option>
              ))}
            </select>
          </Campo>
          <Campo etiqueta="Kilometraje">
            <input type="text" inputMode="numeric" autoComplete="off" maxLength={9} value={kilometraje} onChange={(evento) => onKilometraje(soloCifras(evento.target.value))} />
          </Campo>
        </div>
      )}
    </div>
  );
}
