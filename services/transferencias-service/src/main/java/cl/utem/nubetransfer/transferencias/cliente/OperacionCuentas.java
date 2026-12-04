package cl.utem.nubetransfer.transferencias.cliente;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

/** Respuesta de los endpoints internos de cuentas-service. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class OperacionCuentas {
    public boolean aplicada;
    public String operacionId;
    public String tipo;
    public Long cuentaId;
    public BigDecimal monto;
    public BigDecimal saldoResultante;
    public boolean repetida;
}
