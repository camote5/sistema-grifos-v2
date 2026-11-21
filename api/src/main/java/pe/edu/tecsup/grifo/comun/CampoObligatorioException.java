package pe.edu.tecsup.grifo.comun;

/**
 * Falta un dato que puede llegar por el cuerpo o por una cookie, así que no lo valida @NotBlank. Se
 * responde 400 con la misma forma que la validación de @Valid.
 */
public class CampoObligatorioException extends RuntimeException {

    private final String campo;

    public CampoObligatorioException(String campo, String mensaje) {
        super(mensaje);
        this.campo = campo;
    }

    public String getCampo() {
        return campo;
    }

    /** El valor si trae texto; si no, lanza la excepción con el mensaje de siempre. */
    public static String exigir(String valor, String campo, String mensaje) {
        if (valor == null || valor.isBlank()) {
            throw new CampoObligatorioException(campo, mensaje);
        }
        return valor;
    }
}
