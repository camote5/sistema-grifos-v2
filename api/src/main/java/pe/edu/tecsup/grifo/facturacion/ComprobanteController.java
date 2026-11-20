package pe.edu.tecsup.grifo.facturacion;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.ComprobanteResponse;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.NotaCreditoRequest;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.EnviosSunatResponse;

/**
 * Comprobantes electrónicos. Consultar: las personas del grifo (el operador, los de sus ventas).
 * Anular con nota de crédito y reintentar el envío: ADMIN.
 */
@RestController
@RequestMapping("/api/v1/comprobantes")
public class ComprobanteController {

    private final ComprobanteService servicio;
    private final EmisorComprobantes emisor;
    private final ConfiguracionFacturacion config;

    public ComprobanteController(ComprobanteService servicio, EmisorComprobantes emisor,
            ConfiguracionFacturacion config) {
        this.servicio = servicio;
        this.emisor = emisor;
        this.config = config;
    }

    /**
     * Sin limite responde todos los del día, como siempre. Con limite (1 a 200) responde esa parte, y si
     * quedan más pone en X-Siguiente el cursor que se envía como antesDe para pedir la siguiente. Con
     * numero busca por número y no pagina.
     */
    @GetMapping
    public ResponseEntity<List<ComprobanteResponse>> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) String estado, @RequestParam(required = false) String tipo,
            @RequestParam(required = false) Short estacionId, @RequestParam(required = false) String numero,
            @RequestParam(required = false) @Min(1) @Max(200) Integer limite,
            @RequestParam(required = false) String antesDe, @AuthenticationPrincipal Jwt token) {
        if (numero != null && !numero.isBlank()) {
            return ResponseEntity.ok(servicio.porNumero(numero, Sesion.de(token)));
        }
        Cursor cursor = antesDe == null ? null : Cursor.decodificar(antesDe);
        ComprobanteService.Parte parte = servicio.listar(fecha, estado, tipo, estacionId, limite, cursor,
                Sesion.de(token));
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok();
        if (parte.siguiente() != null) {
            respuesta.header("X-Siguiente", parte.siguiente().codificar());
        }
        return respuesta.body(parte.comprobantes());
    }

    /** Cola, dudas, plazos por vencer y rechazos de los envíos a SUNAT: ADMIN y DUENO. */
    @GetMapping("/envios")
    public EnviosSunatResponse envios(@RequestParam(required = false) Short estacionId) {
        return servicio.envios(estacionId);
    }

    /** El XML firmado tal como se envió a SUNAT: ADMIN y DUENO. */
    @GetMapping("/{id}/xml")
    public ResponseEntity<byte[]> xml(@PathVariable Long id) {
        ArchivoComprobante archivo = servicio.archivo(id);
        return descarga(archivo.getXml(), archivo.getNombre() + ".xml", MediaType.APPLICATION_XML);
    }

    /** La constancia de recepción (CDR) de SUNAT: ADMIN y DUENO. */
    @GetMapping("/{id}/cdr")
    public ResponseEntity<byte[]> cdr(@PathVariable Long id) {
        ArchivoComprobante archivo = servicio.archivo(id);
        if (archivo.getCdr() == null) {
            throw new RecursoNoEncontradoException("El comprobante " + id + " todavía no tiene CDR de SUNAT");
        }
        return descarga(archivo.getCdr(), "R-" + archivo.getNombre() + ".zip", MediaType.parseMediaType("application/zip"));
    }

    private static ResponseEntity<byte[]> descarga(byte[] contenido, String nombre, MediaType tipo) {
        return ResponseEntity.ok().contentType(tipo)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nombre + "\"")
                .body(contenido);
    }

    @GetMapping("/{id}")
    public ComprobanteResponse buscar(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        return servicio.buscar(id, Sesion.de(token));
    }

    /** Guarda la nota de crédito y luego intenta enviarla, igual que una venta. */
    @PostMapping("/{id}/nota-credito")
    @ResponseStatus(HttpStatus.CREATED)
    public ComprobanteResponse anular(@PathVariable Long id, @Valid @RequestBody NotaCreditoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        Sesion sesion = Sesion.de(token);
        Long nota = servicio.anularConNotaDeCredito(id, solicitud.motivo(), solicitud.descripcion(), sesion);
        if (config.envioInmediato()) {
            emisor.programar(nota);
        }
        return servicio.buscar(nota, sesion);
    }

    @PostMapping("/{id}/reintentar")
    public ComprobanteResponse reintentar(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        servicio.reintentar(id);
        emisor.programar(id);
        return servicio.buscar(id, Sesion.de(token));
    }
}
