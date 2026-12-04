package cl.utem.nubetransfer.transferencias.web;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import javax.servlet.http.HttpServletRequest;

/** Si el circuito esta abierto en una consulta, se responde 503 en vez de 500. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CircuitoAbiertoHandler {
    @ExceptionHandler(CallNotPermittedException.class)
    public ResponseEntity<ErrorResponse> abierto(CallNotPermittedException e, HttpServletRequest req) {
        return GlobalExceptionHandler.respuesta(HttpStatus.SERVICE_UNAVAILABLE, "SERVICIO_NO_DISPONIBLE",
                "Circuito abierto hacia cuentas-service, intente en unos segundos", req);
    }
}
