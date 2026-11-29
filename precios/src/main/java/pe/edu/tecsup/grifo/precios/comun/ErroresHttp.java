package pe.edu.tecsup.grifo.precios.comun;

import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Errores HTTP en Problem Details (RFC 9457), con mensajes en español. */
@RestControllerAdvice
public class ErroresHttp {

    private static final Logger log = LoggerFactory.getLogger(ErroresHttp.class);

    @ExceptionHandler(RecursoNoEncontradoException.class)
    ProblemDetail noEncontrado(RecursoNoEncontradoException e) {
        return problema(HttpStatus.NOT_FOUND, "No encontrado", e.getMessage());
    }

    @ExceptionHandler(ReglaDeNegocioException.class)
    ProblemDetail regla(ReglaDeNegocioException e) {
        return problema(HttpStatus.UNPROCESSABLE_CONTENT, "Regla del negocio", e.getMessage());
    }

    /** 409: no es un rechazo, falta confirmar el salto o repetir el precio (docs/v2/backend.md 4.17). */
    @ExceptionHandler(pe.edu.tecsup.grifo.precios.precio.ConfirmacionRequeridaException.class)
    ProblemDetail confirmacion(pe.edu.tecsup.grifo.precios.precio.ConfirmacionRequeridaException e) {
        ProblemDetail p = problema(HttpStatus.CONFLICT, "Confirma el precio", e.getMessage());
        p.setProperty("confirmacion", e.getConfirmacion());
        p.setProperty("precioAnterior", e.getPrecioAnterior());
        p.setProperty("precioNuevo", e.getPrecioNuevo());
        p.setProperty("variacionPct", e.getVariacionPct());
        return p;
    }

    @ExceptionHandler(DatoInvalidoException.class)
    ProblemDetail datoInvalido(DatoInvalidoException e) {
        return problema(HttpStatus.BAD_REQUEST, "Datos inválidos", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalido(MethodArgumentNotValidException e) {
        String detalle = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage()).sorted().collect(Collectors.joining("; "));
        return problema(HttpStatus.BAD_REQUEST, "Datos inválidos", detalle);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail ilegible(HttpMessageNotReadableException e) {
        return problema(HttpStatus.BAD_REQUEST, "Cuerpo ilegible", "El cuerpo no es un JSON válido para esta operación");
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ProblemDetail parametro(Exception e) {
        return problema(HttpStatus.BAD_REQUEST, "Parámetro inválido", "Un parámetro de la petición falta o no es válido");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception e) throws Exception {
        if (e instanceof org.springframework.web.ErrorResponse || e instanceof org.springframework.security.access.AccessDeniedException
                || e instanceof org.springframework.security.core.AuthenticationException) {
            throw e;   // los maneja Spring o Spring Security
        }
        log.error("Error no previsto", e);
        return problema(HttpStatus.INTERNAL_SERVER_ERROR, "Error interno", "No se pudo completar la operación");
    }

    private static ProblemDetail problema(HttpStatus estado, String titulo, String detalle) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(estado, detalle);
        p.setTitle(titulo);
        return p;
    }
}
