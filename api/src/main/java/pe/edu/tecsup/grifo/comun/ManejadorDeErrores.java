package pe.edu.tecsup.grifo.comun;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import pe.edu.tecsup.grifo.auth.CredencialesInvalidasException;
import pe.edu.tecsup.grifo.auth.DemasiadosIntentosException;
import pe.edu.tecsup.grifo.auth.UsuarioDuplicadoException;
import pe.edu.tecsup.grifo.venta.VentaParecidaException;

/**
 * Traduce las excepciones a respuestas con formato Problem Details (RFC 9457), el mismo
 * para todos los endpoints. Ver docs/estandar-codigo.md, sección 5.
 */
@RestControllerAdvice
public class ManejadorDeErrores extends ResponseEntityExceptionHandler {

    @ExceptionHandler(CredencialesInvalidasException.class)
    ProblemDetail credencialesInvalidas(CredencialesInvalidasException e) {
        return problema(HttpStatus.UNAUTHORIZED, "Credenciales inválidas", e.getMessage());
    }

    @ExceptionHandler(DemasiadosIntentosException.class)
    ProblemDetail demasiadosIntentos(DemasiadosIntentosException e) {
        return problema(HttpStatus.TOO_MANY_REQUESTS, "Demasiados intentos", e.getMessage());
    }

    @ExceptionHandler(UsuarioDuplicadoException.class)
    ProblemDetail usuarioDuplicado(UsuarioDuplicadoException e) {
        return problema(HttpStatus.CONFLICT, "Usuario duplicado", e.getMessage());
    }

    @ExceptionHandler(AccesoDenegadoException.class)
    ProblemDetail accesoDenegado(AccesoDenegadoException e) {
        return problema(HttpStatus.FORBIDDEN, "Acceso denegado", e.getMessage());
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    ProblemDetail noEncontrado(RecursoNoEncontradoException e) {
        return problema(HttpStatus.NOT_FOUND, "No encontrado", e.getMessage());
    }

    @ExceptionHandler(OperacionBloqueadaException.class)
    ProblemDetail bloqueada(OperacionBloqueadaException e) {
        return problema(HttpStatus.CONFLICT, "Operación bloqueada", e.getMessage());
    }

    /** La venta se parece a una reciente: la terminal pregunta si es otra y la reenvía confirmada. */
    @ExceptionHandler(VentaParecidaException.class)
    ProblemDetail ventaParecida(VentaParecidaException e) {
        ProblemDetail problema = problema(HttpStatus.CONFLICT, "Venta parecida", e.getMessage());
        problema.setProperty("codigo", VentaParecidaException.CODIGO);
        var p = e.getParecida();
        Map<String, Object> parecida = new LinkedHashMap<>();
        parecida.put("ventaId", p.ventaId());
        parecida.put("comprobante", p.comprobante());
        parecida.put("fechaHora", Fechas.enPeru(p.fechaHora()));
        parecida.put("total", p.total());
        parecida.put("haceSegundos", p.haceSegundos());
        problema.setProperty("parecida", parecida);
        return problema;
    }

    @ExceptionHandler(DatoDuplicadoException.class)
    ProblemDetail duplicado(DatoDuplicadoException e) {
        return problema(HttpStatus.CONFLICT, "Dato duplicado", e.getMessage());
    }

    /**
     * La base rechazó el cambio por una restricción (por ejemplo, dos peticiones simultáneas que
     * registran lo mismo). Se responde 409 sin exponer el detalle SQL.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integridad(DataIntegrityViolationException e) {
        return problema(HttpStatus.CONFLICT, "Conflicto de datos",
                "La operación entra en conflicto con datos ya registrados. Actualiza y vuelve a intentarlo");
    }

    @ExceptionHandler(ReglaDeNegocioException.class)
    ProblemDetail reglaDeNegocio(ReglaDeNegocioException e) {
        ProblemDetail problema = problema(HttpStatus.UNPROCESSABLE_CONTENT, "Operación no permitida", e.getMessage());
        if (e.getCodigo() != null) {
            problema.setProperty("codigo", e.getCodigo());
        }
        return problema;
    }

    /** Falta un dato que llega por cuerpo o cookie: la misma respuesta que da @Valid. */
    @ExceptionHandler(CampoObligatorioException.class)
    ResponseEntity<ProblemDetail> campoObligatorio(CampoObligatorioException e) {
        ProblemDetail problema = problema(HttpStatus.BAD_REQUEST, "Datos inválidos", "Revisa los campos marcados");
        problema.setProperty("errores", Map.of(e.getCampo(), e.getMessage()));
        return ResponseEntity.badRequest().body(problema);
    }

    /** Validación de @Valid: devuelve qué campo falló y por qué. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errores = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> errores.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail problema = problema(HttpStatus.BAD_REQUEST, "Datos inválidos",
                "Revisa los campos marcados");
        problema.setProperty("errores", errores);
        return ResponseEntity.badRequest().body(problema);
    }

    /** Tomcat corta un archivo de más de 5 MB (spring.servlet.multipart.max-file-size) antes del controlador. */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException e,
            HttpHeaders cabeceras, HttpStatusCode estado, WebRequest peticion) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
                .body(problema(HttpStatus.CONTENT_TOO_LARGE, "Archivo muy grande", "El archivo pesa más de 5 MB"));
    }

    private static ProblemDetail problema(HttpStatus estado, String titulo, String detalle) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(estado, detalle);
        problema.setTitle(titulo);
        return problema;
    }
}
