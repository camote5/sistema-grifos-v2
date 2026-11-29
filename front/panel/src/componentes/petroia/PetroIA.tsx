import type { Gesto } from '../../secciones/asistente/useChat';

type PetroIAProps = {
  gesto: Gesto;
  /** Alto en píxeles; el ancho sale de la caja de 220 × 250. */
  tamano: number;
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

/** La cara de cada gesto: ojos, mejillas, boca y lo que lo acompaña (la señal de alerta, los puntos al pensar). */
function Cara({ gesto }: { gesto: Gesto }) {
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
          <g className="petroia__senal">
            <circle cx="164" cy="74" r="20" fill={ALERTA} />
            <path d="M164 62 L164 78" fill="none" stroke={CUERPO} strokeWidth="5" strokeLinecap="round" />
            <circle cx="164" cy="86" r="3" fill={CUERPO} />
          </g>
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
          <circle className="petroia__punto petroia__punto--1" cx="150" cy="60" r="6" fill={ACENTO} />
          <circle className="petroia__punto petroia__punto--2" cx="168" cy="48" r="6" fill={ACENTO} />
          <circle className="petroia__punto petroia__punto--3" cx="186" cy="36" r="6" fill={ACENTO} />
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
export function PetroIA({ gesto, tamano }: PetroIAProps) {
  return (
    <svg className={`petroia petroia--${gesto}`} width={(tamano * 220) / 250} height={tamano} viewBox="0 0 220 250" aria-hidden="true" focusable="false">
      {/* El brazo izquierdo saluda cuando está tranquilo; el derecho descansa. */}
      <g className={gesto === 'tranquilo' ? 'petroia__brazo petroia__brazo--saludo' : 'petroia__brazo'}>
        <path d="M40 168 C16 158 8 134 18 116" fill="none" stroke={CUERPO} strokeWidth="11" strokeLinecap="round" />
        <circle cx="18" cy="112" r="9" fill={CUERPO} />
      </g>
      <path d="M180 176 C198 180 204 194 200 206" fill="none" stroke={CUERPO} strokeWidth="11" strokeLinecap="round" />
      <circle cx="200" cy="209" r="9" fill={CUERPO} />
      <ellipse cx="90" cy="232" rx="17" ry="8" fill="#141d2b" />
      <ellipse cx="130" cy="232" rx="17" ry="8" fill="#141d2b" />
      <path className="petroia__cuerpo" d={GOTA} fill={CUERPO} />
      <path d="M82 92 C68 112 58 134 56 154" fill="none" stroke={BRILLO} strokeWidth="8" strokeLinecap="round" opacity="0.75" />
      <Cara gesto={gesto} />
    </svg>
  );
}
