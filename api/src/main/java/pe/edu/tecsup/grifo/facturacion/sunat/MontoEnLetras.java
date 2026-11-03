package pe.edu.tecsup.grifo.facturacion.sunat;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** El importe total en letras para la leyenda 1000 del catálogo 52 de SUNAT: "CIEN CON 50/100 SOLES". */
final class MontoEnLetras {

    private static final String[] UNIDADES = {"CERO", "UNO", "DOS", "TRES", "CUATRO", "CINCO", "SEIS", "SIETE",
        "OCHO", "NUEVE", "DIEZ", "ONCE", "DOCE", "TRECE", "CATORCE", "QUINCE", "DIECISEIS", "DIECISIETE",
        "DIECIOCHO", "DIECINUEVE", "VEINTE", "VEINTIUNO", "VEINTIDOS", "VEINTITRES", "VEINTICUATRO",
        "VEINTICINCO", "VEINTISEIS", "VEINTISIETE", "VEINTIOCHO", "VEINTINUEVE"};
    private static final String[] DECENAS = {"", "", "", "TREINTA", "CUARENTA", "CINCUENTA", "SESENTA", "SETENTA",
        "OCHENTA", "NOVENTA"};
    private static final String[] CENTENAS = {"", "CIENTO", "DOSCIENTOS", "TRESCIENTOS", "CUATROCIENTOS",
        "QUINIENTOS", "SEISCIENTOS", "SETECIENTOS", "OCHOCIENTOS", "NOVECIENTOS"};

    private MontoEnLetras() {
    }

    static String deSoles(BigDecimal monto) {
        BigDecimal redondeado = monto.setScale(2, RoundingMode.HALF_UP);
        long enteros = redondeado.longValue();
        int centimos = redondeado.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        return entero(enteros) + " CON " + String.format("%02d", centimos) + "/100 SOLES";
    }

    private static String entero(long n) {
        if (n < 1000) {
            return menorQueMil((int) n);
        }
        if (n < 1_000_000) {
            long miles = n / 1000;
            String parteMiles = miles == 1 ? "MIL" : apocopar(menorQueMil((int) miles)) + " MIL";
            return n % 1000 == 0 ? parteMiles : parteMiles + " " + menorQueMil((int) (n % 1000));
        }
        long millones = n / 1_000_000;
        String parteMillones = millones == 1 ? "UN MILLON" : apocopar(entero(millones)) + " MILLONES";
        return n % 1_000_000 == 0 ? parteMillones : parteMillones + " " + entero(n % 1_000_000);
    }

    /** "UNO" delante de MIL o MILLONES se dice "UN": VEINTIUN MIL, TREINTA Y UN MIL. */
    private static String apocopar(String numero) {
        if (numero.endsWith("VEINTIUNO")) {
            return numero.substring(0, numero.length() - 1);
        }
        return numero.endsWith("UNO") ? numero.substring(0, numero.length() - 1) : numero;
    }

    private static String menorQueMil(int n) {
        if (n == 100) {
            return "CIEN";
        }
        if (n < 30) {
            return UNIDADES[n];
        }
        if (n < 100) {
            return DECENAS[n / 10] + (n % 10 == 0 ? "" : " Y " + UNIDADES[n % 10]);
        }
        return CENTENAS[n / 100] + (n % 100 == 0 ? "" : " " + menorQueMil(n % 100));
    }
}
