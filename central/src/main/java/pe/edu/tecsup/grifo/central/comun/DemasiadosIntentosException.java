package pe.edu.tecsup.grifo.central.comun;

/** Demasiados ingresos fallidos seguidos: la cuenta espera unos minutos (429). */
public class DemasiadosIntentosException extends RuntimeException {

    public DemasiadosIntentosException(String mensaje) {
        super(mensaje);
    }
}
