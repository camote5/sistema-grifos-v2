import { formatoSoles } from './formato';

type MontoProps = {
  /** Monto como texto decimal, tal como lo manda la API. */
  valor: string;
};

export function Monto({ valor }: MontoProps) {
  return <span className="g-monto">{formatoSoles(valor)}</span>;
}
