package cl.utem.nubetransfer.cuentas.dominio;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "movimiento")
public class Movimiento {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "cuenta_id")
    private Long cuentaId;
    private String tipo;
    private BigDecimal monto;
    @Column(name = "operacion_id")
    private String operacionId;
    @Column(name = "transferencia_id")
    private UUID transferenciaId;
    @Column(name = "saldo_resultante")
    private BigDecimal saldoResultante;
    @Column(name = "creado_en", updatable = false)
    private OffsetDateTime creadoEn = OffsetDateTime.now();

    protected Movimiento() { }

    public Movimiento(Long cuentaId, String tipo, BigDecimal monto, String operacionId, UUID transferenciaId, BigDecimal saldoResultante) {
        this.cuentaId = cuentaId;
        this.tipo = tipo;
        this.monto = monto;
        this.operacionId = operacionId;
        this.transferenciaId = transferenciaId;
        this.saldoResultante = saldoResultante;
    }

    public Long getId() { return id; }
    public Long getCuentaId() { return cuentaId; }
    public String getTipo() { return tipo; }
    public BigDecimal getMonto() { return monto; }
    public String getOperacionId() { return operacionId; }
    public UUID getTransferenciaId() { return transferenciaId; }
    public BigDecimal getSaldoResultante() { return saldoResultante; }
    public OffsetDateTime getCreadoEn() { return creadoEn; }
}
