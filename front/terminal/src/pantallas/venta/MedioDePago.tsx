export type MedioDePago = 'EFECTIVO' | 'TARJETA' | 'BILLETERA' | 'CREDITO';

const MEDIOS: ReadonlyArray<{ id: MedioDePago; nombre: string }> = [
  { id: 'EFECTIVO', nombre: 'Efectivo' },
  { id: 'TARJETA', nombre: 'Tarjeta' },
  { id: 'BILLETERA', nombre: 'Billetera digital' },
  { id: 'CREDITO', nombre: 'Crédito' },
];

type MedioDePagoProps = {
  medio: MedioDePago;
  onMedio: (medio: MedioDePago) => void;
  /** Crédito solo con factura a un RUC con línea activa. */
  puedeCredito: boolean;
};

/** 03 · Medio de pago: un medio por venta (los pagos mixtos son de la parte 3c). */
export function SeccionDeMedioDePago({ medio, onMedio, puedeCredito }: MedioDePagoProps) {
  return (
    <section aria-labelledby="paso-pago">
      <h2 id="paso-pago" className="t-paso">03 · Medio de pago</h2>
      <div className="t-opciones t-opciones--dos">
        {MEDIOS.map(({ id, nombre }) => {
          const bloqueado = id === 'CREDITO' && !puedeCredito;
          return (
            <button
              key={id}
              type="button"
              className="t-opcion"
              aria-pressed={medio === id}
              disabled={bloqueado}
              onClick={() => onMedio(id)}
            >
              <span>{nombre}</span>
              {bloqueado && <span className="t-opcion__nota">Solo factura con línea</span>}
            </button>
          );
        })}
      </div>
    </section>
  );
}
