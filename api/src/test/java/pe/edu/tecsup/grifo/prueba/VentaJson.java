package pe.edu.tecsup.grifo.prueba;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Arma el cuerpo de POST /api/v1/ventas para las pruebas. */
public final class VentaJson {

    private UUID uuid = UUID.randomUUID();
    private final List<String> items = new ArrayList<>();
    private final List<String> pagos = new ArrayList<>();
    private String comprobante = "BOLETA";
    private Integer unidad;
    private Integer kilometraje;
    private String cliente;
    private Integer clienteCredito;
    private Boolean confirmaParecida;

    public static VentaJson boleta() {
        return new VentaJson();
    }

    public static VentaJson factura(String ruc, String razonSocial) {
        VentaJson venta = new VentaJson();
        venta.comprobante = "FACTURA";
        return venta.cliente("RUC", ruc, razonSocial);
    }

    public VentaJson conUuid(UUID uuid) {
        this.uuid = uuid;
        return this;
    }

    public VentaJson galones(int manguera, String galones) {
        items.add("{\"mangueraId\":" + manguera + ",\"galones\":" + galones + "}");
        return this;
    }

    public VentaJson importe(int manguera, String importe) {
        items.add("{\"mangueraId\":" + manguera + ",\"importe\":" + importe + "}");
        return this;
    }

    public VentaJson pago(String medio, String monto) {
        pagos.add("{\"medio\":\"" + medio + "\",\"monto\":" + monto + "}");
        return this;
    }

    public VentaJson cliente(String tipoDocumento, String numero, String nombre) {
        this.cliente = "{\"tipoDocumento\":\"" + tipoDocumento + "\""
                + (numero != null ? ",\"numero\":\"" + numero + "\"" : "")
                + (nombre != null ? ",\"nombre\":\"" + nombre + "\"" : "") + "}";
        return this;
    }

    /** La unidad del padrón y su kilometraje: obligatorios con el RUC de una empresa con línea de crédito. */
    public VentaJson unidad(int unidadId, int kilometraje) {
        this.unidad = unidadId;
        this.kilometraje = kilometraje;
        return this;
    }

    public VentaJson aCreditoDe(int clienteId) {
        this.clienteCredito = clienteId;
        return this;
    }

    /** El operador confirma que es otra venta, aunque se parezca a la anterior. */
    public VentaJson confirmaParecida() {
        this.confirmaParecida = true;
        return this;
    }

    /** Un cliente que sabe confirmar y aún no confirmó (confirmaParecida: false): la API puede preguntar. */
    public VentaJson sinConfirmar() {
        this.confirmaParecida = false;
        return this;
    }

    public UUID uuid() {
        return uuid;
    }

    public String json() {
        return "{\"uuid\":\"" + uuid + "\",\"comprobante\":\"" + comprobante + "\",\"items\":[" + String.join(",", items)
                + "],\"pagos\":[" + String.join(",", pagos) + "]"
                + (cliente != null ? ",\"cliente\":" + cliente : "")
                + (clienteCredito != null ? ",\"clienteCreditoId\":" + clienteCredito : "")
                + (confirmaParecida != null ? ",\"confirmaParecida\":" + confirmaParecida : "")
                + (unidad != null ? ",\"unidadId\":" + unidad + ",\"kilometraje\":" + kilometraje : "") + "}";
    }
}
