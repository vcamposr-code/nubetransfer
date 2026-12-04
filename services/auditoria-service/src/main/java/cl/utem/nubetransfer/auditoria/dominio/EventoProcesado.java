package cl.utem.nubetransfer.auditoria.dominio;

import javax.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "evento_procesado")
public class EventoProcesado {
    @Id
    @Column(name = "event_id")
    private UUID eventId;
    private String tipo;
    @Column(name = "transferencia_id")
    private UUID transferenciaId;
    @Column(columnDefinition = "jsonb", insertable = false, updatable = false)
    private String payload;
    @Column(name = "recibido_en")
    private OffsetDateTime recibidoEn;
    @Column(name = "ultima_vez_en")
    private OffsetDateTime ultimaVezEn;
    @Column(name = "veces_recibido")
    private int vecesRecibido;

    protected EventoProcesado() { }

    public UUID getEventId() { return eventId; }
    public String getTipo() { return tipo; }
    public UUID getTransferenciaId() { return transferenciaId; }
    public String getPayload() { return payload; }
    public OffsetDateTime getRecibidoEn() { return recibidoEn; }
    public OffsetDateTime getUltimaVezEn() { return ultimaVezEn; }
    public int getVecesRecibido() { return vecesRecibido; }
}
