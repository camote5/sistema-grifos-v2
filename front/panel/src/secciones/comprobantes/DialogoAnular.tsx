import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo, Dialogo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { FormEvent } from 'react';
import { useAnular } from '../../consultas/useAccionesDeComprobante';
import type { Comprobante } from '../../consultas/useComprobantes';

type DialogoAnularProps = {
  /** El comprobante a anular; `null` = cerrado. */
  comprobante: Comprobante | null;
  onCerrar: () => void;
};

const CODIGO_FACTURA = '01';

export function DialogoAnular({ comprobante, onCerrar }: DialogoAnularProps) {
  const numero = comprobante?.numeroCompleto ?? '';
  return (
    <Dialogo abierto={comprobante !== null} titulo={`Anular ${numero}`} onCerrar={onCerrar}>
      {/* Con `key`, cada apertura parte de un formulario y una mutación limpios (sin el error anterior). */}
      {comprobante !== null && <FormularioDeAnulacion key={comprobante.id} comprobante={comprobante} onCerrar={onCerrar} />}
    </Dialogo>
  );
}

function FormularioDeAnulacion({ comprobante, onCerrar }: { comprobante: Comprobante; onCerrar: () => void }) {
  const anular = useAnular();
  const [motivo, setMotivo] = useState<'01' | '02'>('01');
  const [descripcion, setDescripcion] = useState('');
  const [faltaDescripcion, setFaltaDescripcion] = useState(false);
  // El motivo 02 (error en el RUC) solo aplica a facturas: la API lo rechaza en otro caso.
  const esFactura = comprobante.tipo === CODIGO_FACTURA;

  function enviar(evento: FormEvent) {
    evento.preventDefault();
    if (comprobante.id === undefined) return;
    if (descripcion.trim() === '') {
      setFaltaDescripcion(true);
      return;
    }
    anular.mutate(
      { id: comprobante.id, motivo, descripcion: descripcion.trim() },
      { onSuccess: onCerrar },
    );
  }

  return (
    <form className="comprobantes-anular" onSubmit={enviar} noValidate>
      <p>Se emite una nota de crédito que anula el comprobante y la venta. No se puede deshacer.</p>
      <Campo etiqueta="Motivo">
        <select value={motivo} onChange={(e) => setMotivo(e.target.value === '02' ? '02' : '01')}>
          <option value="01">01 Anulación</option>
          <option value="02" disabled={!esFactura}>
            02 Error en el RUC
          </option>
        </select>
      </Campo>
      <Campo
        etiqueta="Descripción"
        ayuda="Hasta 200 caracteres; queda en la nota de crédito"
        {...(faltaDescripcion && descripcion.trim() === '' && { error: 'La descripción es obligatoria' })}
      >
        <textarea
          value={descripcion}
          maxLength={200}
          rows={3}
          required
          onChange={(e) => setDescripcion(e.target.value)}
        />
      </Campo>
      {anular.isError && (
        <p role="alert" className="g-campo__error">
          {anular.error instanceof ErrorDeApi ? anular.error.detalle : 'No se pudo anular el comprobante'}
        </p>
      )}
      <Boton type="submit" variante="peligro" disabled={anular.isPending}>
        Anular comprobante
      </Boton>
    </form>
  );
}
