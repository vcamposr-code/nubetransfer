package cl.utem.nubetransfer.transferencias.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import javax.servlet.http.HttpServletRequest;

/** Convierte cualquier error en el formato JSON comun. Nunca devuelve stack traces al cliente. */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public static ResponseEntity<ErrorResponse> respuesta(HttpStatus status, String codigo, String mensaje, HttpServletRequest req) {
        return ResponseEntity.status(status)
                .body(new ErrorResponse(codigo, mensaje, req.getRequestURI(), MDC.get("correlationId")));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> api(ApiException e, HttpServletRequest req) {
        log.info("respuesta de error {} {}", e.getCodigo(), e.getMessage());
        return respuesta(e.getStatus(), e.getCodigo(), e.getMessage(), req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> validacion(MethodArgumentNotValidException e, HttpServletRequest req) {
        FieldError fe = e.getBindingResult().getFieldError();
        String campo = fe != null ? fe.getField() : "";
        String codigo = "monto".equals(campo) || "saldoInicial".equals(campo) ? "MONTO_INVALIDO" : "DATOS_INVALIDOS";
        String mensaje = fe != null ? "Campo '" + campo + "': " + fe.getDefaultMessage() : "Datos invalidos";
        return respuesta(HttpStatus.BAD_REQUEST, codigo, mensaje, req);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> cuerpo(Exception e, HttpServletRequest req) {
        return respuesta(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "El cuerpo o los parametros no tienen el formato esperado", req);
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ErrorResponse> faltante(Exception e, HttpServletRequest req) {
        return respuesta(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", e.getMessage(), req);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> metodo(Exception e, HttpServletRequest req) {
        return respuesta(HttpStatus.METHOD_NOT_ALLOWED, "METODO_NO_PERMITIDO", e.getMessage(), req);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> inesperado(Exception e, HttpServletRequest req) {
        log.error("error inesperado", e);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO", "Ocurrio un error inesperado", req);
    }
}
