package cl.utem.nubetransfer.transferencias.cliente;

/**
 * Respuesta 4xx de cuentas-service (ej. FONDOS_INSUFICIENTES, CUENTA_BLOQUEADA, CUENTA_NO_EXISTE).
 * Es una respuesta de negocio DEFINITIVA: no se reintenta y no cuenta como falla en el Circuit Breaker.
 */
public class CuentasNegocioException extends RuntimeException {
    private final int status;
    private final String codigo;

    public CuentasNegocioException(int status, String codigo, String mensaje) {
        super(mensaje);
        this.status = status;
        this.codigo = codigo;
    }

    public int getStatus() { return status; }
    public String getCodigo() { return codigo; }
}
