package cl.utem.nubetransfer.transferencias.web;

import org.springframework.http.HttpStatus;

/** Error de negocio con codigo HTTP y codigo legible (ej. FONDOS_INSUFICIENTES). */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String codigo;

    public ApiException(HttpStatus status, String codigo, String mensaje) {
        super(mensaje);
        this.status = status;
        this.codigo = codigo;
    }

    public HttpStatus getStatus() { return status; }
    public String getCodigo() { return codigo; }
}
