package pe.edu.tecsup.grifo.comun;

/**
 * Validación del RUC peruano: 11 dígitos, prefijo de contribuyente (10, 15, 17 o 20) y dígito
 * verificador. Lo usan los datos de la empresa y las facturas: SUNAT rechaza un RUC mal formado.
 */
public final class Ruc {

    private static final int[] PESOS = {5, 4, 3, 2, 7, 6, 5, 4, 3, 2};

    private Ruc() {
    }

    public static boolean esValido(String ruc) {
        if (ruc == null || !ruc.matches("^(10|15|17|20)\\d{9}$")) {
            return false;
        }
        int suma = 0;
        for (int i = 0; i < PESOS.length; i++) {
            suma += (ruc.charAt(i) - '0') * PESOS[i];
        }
        int digito = 11 - suma % 11;
        if (digito == 10) {
            digito = 0;
        } else if (digito == 11) {
            digito = 1;
        }
        return ruc.charAt(10) - '0' == digito;
    }
}
