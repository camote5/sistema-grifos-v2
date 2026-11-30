import type { Gesto } from '../../secciones/asistente/useChat';

type Encuadre = 'gota' | 'figura';

type PetroIAProps = {
  gesto: Gesto;
  /** Alto en píxeles; el ancho sale de la caja del encuadre (220 × 250 la figura, 160 × 236 la gota). */
  tamano: number;
  /**
   * `figura` (la de siempre): con brazos y pies, para dibujarlo grande sobre un fondo claro. `gota`: solo la gota, como
   * en la burbuja del prototipo (así la cara se lee a 64 px); va sobre el azul de la burbuja, con el contador arriba a
   * la derecha: los puntos de pensando van en blanco y la señal de alerta arriba a la izquierda. Sin brazos no hay saludo.
   */
  encuadre?: Encuadre;
};

const CAJA: Record<Encuadre, { viewBox: string; ancho: number; alto: number }> = {
  figura: { viewBox: '0 0 220 250', ancho: 220, alto: 250 },
  gota: { viewBox: '30 4 160 236', ancho: 160, alto: 236 },
};

// Colores del apéndice A del diseño de PetroIA (prototipo aprobado, petroia-prototipo.dc.html).
const CUERPO = '#1e2a3a';
const BRILLO = '#5f7fb0';
const OJO = '#ffffff';
const PUPILA = '#0b1220';
const MEJILLA = '#fb7185';
const ACENTO = '#1d4ed8';
const ALERTA = '#f59e0b';
const GOTA = 'M110 14 C110 14 40 104 40 158 a70 70 0 0 0 140 0 C180 104 110 14 110 14 Z';

/** La señal ámbar con su «!», centrada en (x, y). */
function Senal({ x, y }: { x: number; y: number }) {
  return (
    <g className="petroia__senal">
      <circle cx={x} cy={y} r="20" fill={ALERTA} />
      <path d={`M${x} ${y - 12} L${x} ${y + 4}`} fill="none" stroke={CUERPO} strokeWidth="5" strokeLinecap="round" />
      <circle cx={x} cy={y + 12} r="3" fill={CUERPO} />
    </g>
  );
}

/** La cara de cada gesto: ojos, mejillas, boca y lo que lo acompaña (la señal de alerta, los puntos al pensar). */
function Cara({ gesto, encuadre }: { gesto: Gesto; encuadre: Encuadre }) {
  const enBurbuja = encuadre === 'gota';
  const punto = enBurbuja ? OJO : ACENTO;
  switch (gesto) {
    case 'alerta':
      return (
        <>
          <path d="M68 132 L98 138" fill="none" stroke={OJO} strokeWidth="5" strokeLinecap="round" />
          <path d="M152 132 L122 138" fill="none" stroke={OJO} strokeWidth="5" strokeLinecap="round" />
          <g className="petroia__ojos">
            <circle cx="86" cy="162" r="19" fill={OJO} />
            <circle cx="134" cy="162" r="19" fill={OJO} />
            <circle cx="86" cy="163" r="8" fill={PUPILA} />
            <circle cx="134" cy="163" r="8" fill={PUPILA} />
            <circle cx="89" cy="159" r="2.8" fill={OJO} />
            <circle cx="137" cy="159" r="2.8" fill={OJO} />
          </g>
          <ellipse cx="110" cy="198" rx="9" ry="10" fill={OJO} />
          {/* En la burbuja, arriba a la izquierda: arriba a la derecha la tapaba el contador. */}
          {enBurbuja ? <Senal x={56} y={60} /> : <Senal x={164} y={74} />}
        </>
      );
    case 'contento':
      return (
        <>
          <g className="petroia__ojos petroia__ojos--cerrados">
            <path d="M70 162 Q86 144 102 162" fill="none" stroke={OJO} strokeWidth="6" strokeLinecap="round" />
            <path d="M118 162 Q134 144 150 162" fill="none" stroke={OJO} strokeWidth="6" strokeLinecap="round" />
          </g>
          <ellipse cx="64" cy="182" rx="11" ry="7" fill={MEJILLA} opacity="0.65" />
          <ellipse cx="156" cy="182" rx="11" ry="7" fill={MEJILLA} opacity="0.65" />
          <path d="M86 184 Q110 216 134 184 Z" fill={OJO} />
        </>
      );
    case 'pensando':
      return (
        <>
          <g className="petroia__ojos petroia__ojos--parpadean">
            <circle cx="86" cy="158" r="18" fill={OJO} />
            <circle cx="134" cy="158" r="18" fill={OJO} />
            <circle cx="92" cy="150" r="9" fill={PUPILA} />
            <circle cx="140" cy="150" r="9" fill={PUPILA} />
            <circle cx="95" cy="146" r="3" fill={OJO} />
            <circle cx="143" cy="146" r="3" fill={OJO} />
          </g>
          <ellipse cx="66" cy="184" rx="10" ry="6" fill={MEJILLA} opacity="0.55" />
          <ellipse cx="154" cy="184" rx="10" ry="6" fill={MEJILLA} opacity="0.55" />
          <path d="M96 196 L122 192" fill="none" stroke={OJO} strokeWidth="5" strokeLinecap="round" />
          {/* Azules sobre fondo claro; en la burbuja, que es de ese mismo azul, blancos. */}
          <circle className="petroia__punto petroia__punto--1" cx="150" cy="60" r="6" fill={punto} />
          <circle className="petroia__punto petroia__punto--2" cx="168" cy="48" r="6" fill={punto} />
          <circle className="petroia__punto petroia__punto--3" cx="186" cy="36" r="6" fill={punto} />
        </>
      );
    default:
      return (
        <>
          <g className="petroia__ojos petroia__ojos--parpadean">
            <circle cx="86" cy="158" r="18" fill={OJO} />
            <circle cx="134" cy="158" r="18" fill={OJO} />
            <circle cx="89" cy="160" r="9.5" fill={PUPILA} />
            <circle cx="131" cy="160" r="9.5" fill={PUPILA} />
            <circle cx="93" cy="155" r="3.2" fill={OJO} />
            <circle cx="135" cy="155" r="3.2" fill={OJO} />
          </g>
          <ellipse cx="66" cy="184" rx="10" ry="6" fill={MEJILLA} opacity="0.55" />
          <ellipse cx="154" cy="184" rx="10" ry="6" fill={MEJILLA} opacity="0.55" />
          <path d="M88 190 Q110 212 132 190" fill="none" stroke={OJO} strokeWidth="5" strokeLinecap="round" />
        </>
      );
  }
}

/**
 * PetroIA, la gota de petróleo que da la cara por el asistente: el dibujo del prototipo aprobado, en SVG en línea (sin
 * archivos ni estilos en línea, por la CSP). Cada gesto lleva su clase (`petroia--alerta`…) y sus movimientos están en
 * `petroia.css`, solo con `prefers-reduced-motion: no-preference`. Es decorativo: lo nombra quien lo usa.
 */
export function PetroIA({ gesto, tamano, encuadre = 'figura' }: PetroIAProps) {
  const caja = CAJA[encuadre];
  return (
    <svg
      className={`petroia petroia--${gesto}`}
      width={(tamano * caja.ancho) / caja.alto}
      height={tamano}
      viewBox={caja.viewBox}
      aria-hidden="true"
      focusable="false"
    >
      {encuadre === 'figura' && (
        <>
          {/* El brazo izquierdo saluda cuando está tranquilo; el derecho descansa. */}
          <g className={gesto === 'tranquilo' ? 'petroia__brazo petroia__brazo--saludo' : 'petroia__brazo'}>
            <path d="M40 168 C16 158 8 134 18 116" fill="none" stroke={CUERPO} strokeWidth="11" strokeLinecap="round" />
            <circle cx="18" cy="112" r="9" fill={CUERPO} />
          </g>
          <path d="M180 176 C198 180 204 194 200 206" fill="none" stroke={CUERPO} strokeWidth="11" strokeLinecap="round" />
          <circle cx="200" cy="209" r="9" fill={CUERPO} />
          <ellipse cx="90" cy="232" rx="17" ry="8" fill="#141d2b" />
          <ellipse cx="130" cy="232" rx="17" ry="8" fill="#141d2b" />
        </>
      )}
      <path className="petroia__cuerpo" d={GOTA} fill={CUERPO} />
      <path d="M82 92 C68 112 58 134 56 154" fill="none" stroke={BRILLO} strokeWidth="8" strokeLinecap="round" opacity="0.75" />
      <Cara gesto={gesto} encuadre={encuadre} />
    </svg>
  );
}
