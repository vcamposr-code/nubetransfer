package cl.utem.nubetransfer.transferencias.dominio;

import org.hibernate.annotations.ColumnTransformer;

import javax.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "outbox_evento")
public class OutboxEvento {
    @Id
    private UUID id;
    @Column(name = "agregado_id")
    private UUID agregadoId;
    private String tipo;
    @Column(columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String payload;
    private String estado;
    @Column(name = "creado_en", updatable = false)
    private OffsetDateTime creadoEn = OffsetDateTime.now();
    @Column(name = "publicado_en")
    private OffsetDateTime publicadoEn;

    protected OutboxEvento() { }

    public OutboxEvento(UUID id, UUID agregadoId, String tipo, String payload) {
        this.id = id;
        this.agregadoId = agregadoId;
        this.tipo = tipo;
        this.payload = payload;
        this.estado = "PENDIENTE";
    }

    public void marcarPublicado() {
        this.estado = "PUBLICADO";
        this.publicadoEn = OffsetDateTime.now();
    }

    public void marcarPendiente() {
        this.estado = "PENDIENTE";
        this.publicadoEn = null;
    }

    public UUID getId() { return id; }
    public UUID getAgregadoId() { return agregadoId; }
    public String getTipo() { return tipo; }
    public String getPayload() { return payload; }
    public String getEstado() { return estado; }
    public OffsetDateTime getCreadoEn() { return creadoEn; }
    public OffsetDateTime getPublicadoEn() { return publicadoEn; }
}
