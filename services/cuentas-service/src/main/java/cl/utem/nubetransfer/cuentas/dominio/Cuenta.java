package cl.utem.nubetransfer.cuentas.dominio;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "cuenta")
public class Cuenta {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String numero;
    private String titular;
    @Column(name = "saldo_inicial")
    private BigDecimal saldoInicial;
    private BigDecimal saldo;
    private String estado;
    private Long version;
    @Column(name = "creada_en", updatable = false)
    private OffsetDateTime creadaEn = OffsetDateTime.now();

    protected Cuenta() { }

    public Cuenta(String numero, String titular, BigDecimal saldoInicial) {
        this.numero = numero;
        this.titular = titular;
        this.saldoInicial = saldoInicial;
        this.saldo = saldoInicial;
        this.estado = "ACTIVA";
        this.version = 0L;
    }

    public Long getId() { return id; }
    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }
    public String getTitular() { return titular; }
    public BigDecimal getSaldoInicial() { return saldoInicial; }
    public BigDecimal getSaldo() { return saldo; }
    public String getEstado() { return estado; }
    public Long getVersion() { return version; }
    public OffsetDateTime getCreadaEn() { return creadaEn; }
}
