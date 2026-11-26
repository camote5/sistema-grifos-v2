package pe.edu.tecsup.grifo.precios.calculo;

/** Veredicto del revisor. {@code motivo} es null si el precio se aprueba. */
public record Revision(boolean aprobado, String motivo) {

    public static Revision aprobada() {
        return new Revision(true, null);
    }

    public static Revision retenida(String motivo) {
        return new Revision(false, motivo);
    }
}
