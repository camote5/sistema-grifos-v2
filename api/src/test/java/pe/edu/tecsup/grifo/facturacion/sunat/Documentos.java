package pe.edu.tecsup.grifo.facturacion.sunat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import pe.edu.tecsup.grifo.facturacion.DatosCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Emisor;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Linea;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Referencia;

/** Comprobantes de prueba con montos ya desglosados como los arma EmisorComprobantes. */
final class Documentos {

    static final BigDecimal TASA = new BigDecimal("0.18");
    static final OffsetDateTime FECHA = OffsetDateTime.parse("2026-11-03T09:35:00-05:00");
    static final Emisor EMISOR = new Emisor("20600000005", "Grifos Demo S.A.C.", "Grifo Demo",
            "Av. Los Grifos 123, Lima", "0000", "Av. Los Grifos 123, Lima", "150101");

    private Documentos() {
    }

    static BigDecimal d(String valor) {
        return new BigDecimal(valor);
    }

    /** 50 soles de Regular a 20.90 el galón. */
    static Linea regular() {
        return new Linea("002", "Regular", "GLL", d("2.392"), d("17.711864"), d("20.90"), d("42.37"), d("7.63"),
                d("50.00"));
    }

    static DocumentoElectronico boleta() {
        return new DocumentoElectronico(EMISOR, "03", "B001", 4, FECHA, DatosCliente.SIN_DOCUMENTO, "PEN",
                d("42.37"), d("7.63"), d("50.00"), List.of(regular()), null, TASA, null);
    }

    static DocumentoElectronico boletaA(String nombreCliente) {
        return new DocumentoElectronico(EMISOR, "03", "B001", 5, FECHA,
                new DatosCliente(DocumentoCliente.DNI, "71990001", nombreCliente, null), "PEN", d("42.37"),
                d("7.63"), d("50.00"), List.of(regular()), null, TASA, null);
    }

    static DocumentoElectronico factura() {
        return new DocumentoElectronico(EMISOR, "01", "F001", 312, FECHA,
                new DatosCliente(DocumentoCliente.RUC, "20601234565", "Transportes Andinos de Prueba S.A.C.",
                        "Av. Industrial 450, Arequipa"),
                "PEN", d("42.37"), d("7.63"), d("50.00"), List.of(regular()), null, TASA, null);
    }

    static DocumentoElectronico notaDeBoleta() {
        return new DocumentoElectronico(EMISOR, "07", "BC01", 1, FECHA, DatosCliente.SIN_DOCUMENTO, "PEN",
                d("42.37"), d("7.63"), d("50.00"), List.of(regular()),
                new Referencia("03", "B001", 4, "01", "Anulación de la operación"), TASA, null);
    }

    /** GNV en m³ y Regular por importe: los céntimos de cada línea redondean por separado. */
    static DocumentoElectronico dosLineas() {
        Linea gnv = new Linea("004", "GNV", "MTQ", d("7.351"), d("1.398305"), d("1.65"), d("10.28"), d("1.85"),
                d("12.13"));
        Linea regular = new Linea("002", "Regular", "GLL", d("1.595"), d("17.711864"), d("20.90"), d("28.25"),
                d("5.08"), d("33.33"));
        return new DocumentoElectronico(EMISOR, "03", "B001", 6, FECHA, DatosCliente.SIN_DOCUMENTO, "PEN",
                d("38.53"), d("6.93"), d("45.46"), List.of(gnv, regular), null, TASA, null);
    }
}
