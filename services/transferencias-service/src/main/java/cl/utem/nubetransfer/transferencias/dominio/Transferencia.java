package cl.utem.nubetransfer.transferencias.dominio;

import javax.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "transferencia")
public class Transferencia {
    @Id
    private UUID id;
    @Column(name = "idempotency_key")
    private String idempotencyKey;
    @Column(name = "hash_solicitud")
    private String hashSolicitud;
    @Column(name = "origen_id")
    private Long origenId;
    @Column(name = "destino_id")
    private Long destinoId;
    private BigDecimal monto;
    @Enumerated(EnumType.STRING)
    private EstadoTransferencia estado;
    private String motivo;
    @Column(name = "codigo_error")
    private String codigoError;
    private int intentos;
    /** Bloqueo optimista: si el job y una peticion tocan la misma transferencia, una de las dos falla limpio. */
    @Version
    private long version;
    @Column(name = "creada_en", updatable = false)
    private OffsetDateTime creadaEn = OffsetDateTime.now();
    @Column(name = "actualizada_en")
    private OffsetDateTime actualizadaEn = OffsetDateTime.now();

    protected Transferencia() { }

    public Transferencia(String idempotencyKey, String hashSolicitud, Long origenId, Long destinoId, BigDecimal monto) {
        this.id = UUID.randomUUID();
        this.idempotencyKey = idempotencyKey;
        this.hashSolicitud = hashSolicitud;
        this.origenId = origenId;
        this.destinoId = destinoId;
        this.monto = monto;
        this.estado = EstadoTransferencia.CREADA;
        this.motivo = "Solicitud recibida";
    }

    public void cambiarEstado(EstadoTransferencia nuevo, String motivo) {
        this.estado = nuevo;
        this.motivo = recortar(motivo);
        this.actualizadaEn = OffsetDateTime.now();
    }

    public void registrarIntento(String motivo) {
        this.intentos++;
        this.motivo = recortar(motivo);
        this.actualizadaEn = OffsetDateTime.now();
    }

    public void reiniciarIntentos() { this.intentos = 0; }
    public void setCodigoError(String codigoError) { this.codigoError = codigoError; }

    private static String recortar(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 300);
    }

    public UUID getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getHashSolicitud() { return hashSolicitud; }
    public Long getOrigenId() { return origenId; }
    public Long getDestinoId() { return destinoId; }
    public BigDecimal getMonto() { return monto; }
    public EstadoTransferencia getEstado() { return estado; }
    public String getMotivo() { return motivo; }
    public String getCodigoError() { return codigoError; }
    public int getIntentos() { return intentos; }
    public OffsetDateTime getCreadaEn() { return creadaEn; }
    public OffsetDateTime getActualizadaEn() { return actualizadaEn; }

    /** Ids de operacion enviados a cuentas-service: hacen idempotentes debito, credito y reversa. */
    public String operacionDebito() { return id + "-D"; }
    public String operacionCredito() { return id + "-C"; }
}
