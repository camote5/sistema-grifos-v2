import { useAvisosDelAsistente } from '../consultas/useAvisosDelAsistente';

/** Insignia con los avisos del asistente sin leer; sin avisos (o sin asistente) no se dibuja. */
export function ContadorDeAvisos() {
  const total = useAvisosDelAsistente().data?.sinLeer;
  if (total === undefined || total <= 0) return null;
  return (
    <>
      <span className="g-solo-lector"> · </span>
      <span className="panel-menu__contador">
        {total}
        <span className="g-solo-lector">{total === 1 ? ' aviso sin leer' : ' avisos sin leer'}</span>
      </span>
    </>
  );
}
