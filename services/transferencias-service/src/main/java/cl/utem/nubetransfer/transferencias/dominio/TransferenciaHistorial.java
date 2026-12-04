package cl.utem.nubetransfer.transferencias.dominio;

import javax.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "transferencia_historial")
public class TransferenciaHistorial {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "transferencia_id")
    private UUID transferenciaId;
    @Column(name = "estado_anterior")
    @Enumerated(EnumType.STRING)
    private EstadoTransferencia estadoAnterior;
    @Column(name = "estado_nuevo")
    @Enumerated(EnumType.STRING)
    private EstadoTransferencia estadoNuevo;
    private String motivo;
    @Column(name = "ocurrido_en")
    private OffsetDateTime ocurridoEn = OffsetDateTime.now();

    protected TransferenciaHistorial() { }

    public TransferenciaHistorial(UUID transferenciaId, EstadoTransferencia anterior, EstadoTransferencia nuevo, String motivo) {
        this.transferenciaId = transferenciaId;
        this.estadoAnterior = anterior;
        this.estadoNuevo = nuevo;
        this.motivo = motivo == null || motivo.length() <= 300 ? motivo : motivo.substring(0, 300);
    }

    public Long getId() { return id; }
    public UUID getTransferenciaId() { return transferenciaId; }
    public EstadoTransferencia getEstadoAnterior() { return estadoAnterior; }
    public EstadoTransferencia getEstadoNuevo() { return estadoNuevo; }
    public String getMotivo() { return motivo; }
    public OffsetDateTime getOcurridoEn() { return ocurridoEn; }
}
