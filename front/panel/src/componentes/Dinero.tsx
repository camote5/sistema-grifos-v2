import { Monto } from '@grifo/compartido/ui';
import { SIN_DATO, decimal } from './texto';

/** Un monto de la API; si falta no se inventa S/ 0.00: se dice «Sin dato». */
export function Dinero({ valor }: { valor: number | string | null | undefined }) {
  const texto = decimal(valor);
  return texto === null ? <span>{SIN_DATO}</span> : <Monto valor={texto} />;
}
