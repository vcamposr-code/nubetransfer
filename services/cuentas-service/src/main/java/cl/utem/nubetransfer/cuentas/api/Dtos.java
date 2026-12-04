package cl.utem.nubetransfer.cuentas.api;

import cl.utem.nubetransfer.cuentas.dominio.Cuenta;
import cl.utem.nubetransfer.cuentas.dominio.Movimiento;

import javax.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Objetos de entrada y salida de la API de cuentas. */
public final class Dtos {
    private Dtos() { }

    public static class CrearCuentaRequest {
        @NotBlank @Size(max = 100)
        public String titular;
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2)
        public BigDecimal saldoInicial;
    }

    public static class CuentaResponse {
        public Long id;
        public String numero;
        public String titular;
        public BigDecimal saldo;
        public String estado;
        public OffsetDateTime creadaEn;

        public static CuentaResponse de(Cuenta c) {
            CuentaResponse r = new CuentaResponse();
            r.id = c.getId();
            r.numero = c.getNumero();
            r.titular = c.getTitular();
            r.saldo = c.getSaldo();
            r.estado = c.getEstado();
            r.creadaEn = c.getCreadaEn();
            return r;
        }
    }

    public static class SaldoResponse {
        public Long cuentaId;
        public BigDecimal saldo;
        public String estado;

        public SaldoResponse(Long cuentaId, BigDecimal saldo, String estado) {
            this.cuentaId = cuentaId;
            this.saldo = saldo;
            this.estado = estado;
        }
    }

    public static class MovimientoResponse {
        public Long id;
        public String tipo;
        public BigDecimal monto;
        public String operacionId;
        public UUID transferenciaId;
        public BigDecimal saldoResultante;
        public OffsetDateTime creadoEn;

        public static MovimientoResponse de(Movimiento m) {
            MovimientoResponse r = new MovimientoResponse();
            r.id = m.getId();
            r.tipo = m.getTipo();
            r.monto = m.getMonto();
            r.operacionId = m.getOperacionId();
            r.transferenciaId = m.getTransferenciaId();
            r.saldoResultante = m.getSaldoResultante();
            r.creadoEn = m.getCreadoEn();
            return r;
        }
    }

    /** Peticion interna de debito o credito. operacionId hace la operacion idempotente. */
    public static class OperacionRequest {
        @NotBlank @Size(max = 64)
        public String operacionId;
        public UUID transferenciaId;
        @NotNull @Positive @Digits(integer = 13, fraction = 2)
        public BigDecimal monto;
    }

    public static class OperacionResponse {
        public boolean aplicada;
        public String operacionId;
        public String tipo;
        public Long cuentaId;
        public BigDecimal monto;
        public BigDecimal saldoResultante;
        public UUID transferenciaId;
        /** true si la operacion ya existia y NO se volvio a aplicar (reintento idempotente). */
        public boolean repetida;

        public static OperacionResponse de(Movimiento m, boolean repetida) {
            OperacionResponse r = new OperacionResponse();
            r.aplicada = true;
            r.operacionId = m.getOperacionId();
            r.tipo = m.getTipo();
            r.cuentaId = m.getCuentaId();
            r.monto = m.getMonto();
            r.saldoResultante = m.getSaldoResultante();
            r.transferenciaId = m.getTransferenciaId();
            r.repetida = repetida;
            return r;
        }

        public static OperacionResponse noAplicada(String operacionId) {
            OperacionResponse r = new OperacionResponse();
            r.aplicada = false;
            r.operacionId = operacionId;
            return r;
        }
    }
}
