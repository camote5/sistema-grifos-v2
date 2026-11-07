package pe.edu.tecsup.grifo.credito;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.AdjuntoResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.DevolucionRegistro;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.DevolucionResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.EstadoDeCuenta;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.MotivoRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PagoCreditoResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PagoRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PeriodoCredito;

/** Estado de cuenta, cobranzas y documentos de una línea de crédito. Consultar: ADMIN y DUENO. Registrar: ADMIN. */
@RestController
@RequestMapping("/api/v1/clientes/{clienteId}")
public class CuentaCreditoController {

    private final CuentaCreditoService servicio;

    public CuentaCreditoController(CuentaCreditoService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/periodos")
    public List<PeriodoCredito> periodos(@PathVariable Integer clienteId) {
        return servicio.periodos(clienteId);
    }

    @GetMapping("/cuenta")
    public EstadoDeCuenta cuenta(@PathVariable Integer clienteId, @RequestParam(required = false) YearMonth mes) {
        return servicio.cuenta(clienteId, mes == null ? null : mes.atDay(1));
    }

    /** 201 con el pago nuevo; 200 con el ya registrado si llega otra vez el mismo uuid. */
    @PostMapping("/pagos")
    public ResponseEntity<PagoCreditoResponse> pagar(@PathVariable Integer clienteId,
            @Valid @RequestBody PagoRequest datos, @AuthenticationPrincipal Jwt token) {
        CuentaCreditoService.RegistroDePago registro = servicio.registrarPago(clienteId, datos, Sesion.de(token));
        return ResponseEntity.status(registro.nuevo() ? HttpStatus.CREATED : HttpStatus.OK).body(registro.pago());
    }

    @PostMapping("/pagos/{pagoId}/anular")
    public PagoCreditoResponse anular(@PathVariable Integer clienteId, @PathVariable Integer pagoId,
            @Valid @RequestBody MotivoRequest datos, @AuthenticationPrincipal Jwt token) {
        return servicio.anularPago(clienteId, pagoId, datos.motivo(), Sesion.de(token));
    }

    @PostMapping(value = "/pagos/{pagoId}/documentos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AdjuntoResponse adjuntar(@PathVariable Integer clienteId, @PathVariable Integer pagoId,
            @RequestPart("archivo") MultipartFile archivo, @AuthenticationPrincipal Jwt token) {
        return servicio.adjuntarAPago(clienteId, pagoId, archivo, Sesion.de(token));
    }

    @PostMapping("/devoluciones/{devolucionId}/registrar")
    public DevolucionResponse registrarDevolucion(@PathVariable Integer clienteId, @PathVariable Integer devolucionId,
            @Valid @RequestBody DevolucionRegistro datos, @AuthenticationPrincipal Jwt token) {
        return servicio.registrarDevolucion(clienteId, devolucionId, datos.medio(), datos.referencia(), Sesion.de(token));
    }

    @PostMapping(value = "/devoluciones/{devolucionId}/documentos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AdjuntoResponse adjuntarADevolucion(@PathVariable Integer clienteId, @PathVariable Integer devolucionId,
            @RequestPart("archivo") MultipartFile archivo, @AuthenticationPrincipal Jwt token) {
        return servicio.adjuntarADevolucion(clienteId, devolucionId, archivo, Sesion.de(token));
    }

    /** Los comprobantes de un día, semana o mes (el panel arma desde y hasta), en un zip. */
    @GetMapping("/comprobantes/descarga")
    public ResponseEntity<byte[]> descarga(@PathVariable Integer clienteId, @RequestParam LocalDate desde,
            @RequestParam LocalDate hasta) {
        byte[] zip = servicio.descarga(clienteId, desde, hasta);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        adjunto(servicio.ruc(clienteId) + "-" + desde + "-" + hasta + ".zip"))
                .body(zip);
    }

    @GetMapping("/documentos/{documentoId}")
    public ResponseEntity<byte[]> documento(@PathVariable Integer clienteId, @PathVariable Integer documentoId) {
        DocumentoAdjunto d = servicio.documento(clienteId, documentoId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.getTipoContenido()))
                .header(HttpHeaders.CONTENT_DISPOSITION, adjunto(d.getNombre()))
                .body(d.getContenido());
    }

    /** Un nombre ASCII va tal cual; otro (raya larga, tildes, emojis) va codificado en UTF-8 (RFC 6266). */
    static String adjunto(String nombre) {
        ContentDisposition.Builder cabecera = ContentDisposition.attachment();
        boolean ascii = nombre.chars().allMatch(c -> c >= 0x20 && c < 0x7f);
        return (ascii ? cabecera.filename(nombre) : cabecera.filename(nombre, StandardCharsets.UTF_8)).build().toString();
    }
}
