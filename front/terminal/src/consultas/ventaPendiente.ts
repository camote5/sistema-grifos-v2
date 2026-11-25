/*
 * Una sola marca («1») en sessionStorage mientras una venta puede estar registrada sin que la terminal lo sepa: si
 * se recarga la página, el uuid (solo en memoria) se pierde y la marca avisa al operador que revise las últimas ventas
 * antes de cobrar de nuevo. Nunca se guarda el uuid, ni montos, ni documentos, ni placas. Si el navegador no deja
 * usar sessionStorage, todo sigue funcionando sin la marca.
 */
const CLAVE = 'grifo-venta-pendiente';
// Otra marca, del aviso que ya se le mostró al operador: sobrevive a las demás ventas hasta que lo cierre.
const CLAVE_AVISO = 'grifo-aviso-de-recarga';

export function marcarVentaPendiente(): void {
  try {
    sessionStorage.setItem(CLAVE, '1');
  } catch {
    /* sin almacenamiento: solo se pierde el aviso tras recargar */
  }
}

export function olvidarVentaPendiente(): void {
  try {
    sessionStorage.removeItem(CLAVE);
  } catch {
    /* ídem */
  }
}

/**
 * Al abrir la venta: si quedó una venta sin resolver antes de recargar, su marca pasa a la del aviso (aparte de la de
 * la venta en curso, que otra venta puede limpiar) y se avisa. Devuelve si hay aviso que mostrar. Idempotente.
 */
export function tomarAvisoDeRecarga(): boolean {
  try {
    if (sessionStorage.getItem(CLAVE) === '1') {
      sessionStorage.setItem(CLAVE_AVISO, '1');
      sessionStorage.removeItem(CLAVE);
    }
    return sessionStorage.getItem(CLAVE_AVISO) === '1';
  } catch {
    return false;
  }
}

/** El operador cerró el aviso de la recarga: ya no vuelve a aparecer. */
export function olvidarAvisoDeRecarga(): void {
  try {
    sessionStorage.removeItem(CLAVE_AVISO);
  } catch {
    /* ídem */
  }
}
