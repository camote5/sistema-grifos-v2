package pe.edu.tecsup.grifo.venta;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.facturacion.ConfiguracionFacturacion;
import pe.edu.tecsup.grifo.facturacion.EmisorComprobantes;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.Cotizacion;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.CotizacionRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.VentaRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.VentaResponse;

/**
 * Ventas. Registrar: el operador (o el administrador) desde una terminal, con su caja abierta.
 * Consultar: las personas del grifo; el operador, solo las suyas.
 */
@RestController
@RequestMapping("/api/v1/ventas")
public class VentaController {

    private final VentaService servicio;
    private final EmisorComprobantes emisor;
    private final ConfiguracionFacturacion config;

    public VentaController(VentaService servicio, EmisorComprobantes emisor, ConfiguracionFacturacion config) {
        this.servicio = servicio;
        this.emisor = emisor;
        this.config = config;
    }

    /**
     * 1. Guarda la venta completa (su transacción termina aquí). 2. Intenta enviar el comprobante;
     * si el PSE no responde queda en cola y la venta sigue registrada. 3. Responde con el estado
     * real del comprobante, con hash y QR si ya fue aceptado. 201 si es nueva; 200 si el uuid ya
     * existía.
     */
    @PostMapping
    public ResponseEntity<VentaResponse> registrar(@Valid @RequestBody VentaRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        Sesion sesion = Sesion.de(token);
        VentaService.Registro registro = servicio.registrar(solicitud, sesion);
        if (registro.nueva() && config.envioInmediato() && registro.comprobanteId() != null) {
            emisor.programar(registro.comprobanteId());
        }
        return ResponseEntity.status(registro.nueva() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(servicio.buscar(registro.ventaId(), sesion));
    }

    /** Cuánto costaría vender esto ahora, con las mismas reglas de la venta. No guarda nada. */
    @PostMapping("/cotizacion")
    public Cotizacion cotizar(@Valid @RequestBody CotizacionRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.cotizar(solicitud, Sesion.de(token));
    }

    /**
     * Sin limite responde todas las del día, como siempre. Con limite (1 a 200) responde esa parte, y si
     * quedan más pone en X-Siguiente el cursor que se envía como antesDe para pedir la siguiente.
     */
    @GetMapping
    public ResponseEntity<List<VentaResponse>> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Integer cajaId, @RequestParam(required = false) Short estacionId,
            @RequestParam(required = false) @Min(1) @Max(200) Integer limite,
            @RequestParam(required = false) String antesDe, @AuthenticationPrincipal Jwt token) {
        Cursor cursor = antesDe == null ? null : Cursor.decodificar(antesDe);
        VentaService.Parte parte = servicio.listar(fecha, cajaId, estacionId, limite, cursor, Sesion.de(token));
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok();
        if (parte.siguiente() != null) {
            respuesta.header("X-Siguiente", parte.siguiente().codificar());
        }
        return respuesta.body(parte.ventas());
    }

    @GetMapping("/{id}")
    public VentaResponse buscar(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        return servicio.buscar(id, Sesion.de(token));
    }
}
