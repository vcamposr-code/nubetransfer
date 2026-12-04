package cl.utem.nubetransfer.transferencias.saga;

import cl.utem.nubetransfer.transferencias.dominio.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Persistencia de la maquina de estados. Cada cambio de estado, su fila de historial y
 * (si es un estado final) su evento de outbox se guardan en UNA transaccion local.
 */
@Service
public class EstadosService {
    private static final Logger log = LoggerFactory.getLogger(EstadosService.class);

    private final TransferenciaRepository transferencias;
    private final HistorialRepository historial;
    private final OutboxRepository outbox;
    private final ObjectMapper json;

    public EstadosService(TransferenciaRepository transferencias, HistorialRepository historial,
                          OutboxRepository outbox, ObjectMapper json) {
        this.transferencias = transferencias;
        this.historial = historial;
        this.outbox = outbox;
        this.json = json;
    }

    @Transactional
    public Transferencia crear(Transferencia t) {
        transferencias.saveAndFlush(t);   // si la Idempotency-Key ya existe, el UNIQUE lanza la excepcion aqui
        historial.save(new TransferenciaHistorial(t.getId(), null, EstadoTransferencia.CREADA, t.getMotivo()));
        log.info("transferencia creada", kv("transferId", t.getId()), kv("estado", t.getEstado()),
                kv("origenId", t.getOrigenId()), kv("destinoId", t.getDestinoId()), kv("monto", t.getMonto()));
        return t;
    }

    @Transactional
    public Transferencia cambiar(UUID id, EstadoTransferencia nuevo, String motivo) {
        return cambiar(id, nuevo, motivo, null);
    }

    @Transactional
    public Transferencia cambiar(UUID id, EstadoTransferencia nuevo, String motivo, String codigoError) {
        Transferencia t = transferencias.findById(id).orElseThrow();
        EstadoTransferencia anterior = t.getEstado();
        t.cambiarEstado(nuevo, motivo);
        if (codigoError != null) {
            t.setCodigoError(codigoError);
        }
        if (anterior == EstadoTransferencia.CREADA && nuevo == EstadoTransferencia.DEBITADA) {
            t.reiniciarIntentos();   // los reintentos del credito se cuentan desde cero
        }
        historial.save(new TransferenciaHistorial(id, anterior, nuevo, motivo));
        String tipoEvento = tipoEvento(nuevo);
        if (tipoEvento != null) {
            outbox.save(new OutboxEvento(UUID.randomUUID(), id, tipoEvento, payload(t, tipoEvento)));
        }
        transferencias.saveAndFlush(t);
        MDC.put("estado", nuevo.name());
        log.info("cambio de estado", kv("transferId", id), kv("estadoAnterior", anterior), kv("estado", nuevo), kv("motivo", motivo));
        return t;
    }

    /** Un paso fallo por falta de disponibilidad: se anota el intento y el job lo retomara. */
    @Transactional
    public Transferencia registrarIntento(UUID id, String motivo) {
        Transferencia t = transferencias.findById(id).orElseThrow();
        t.registrarIntento(motivo);
        log.warn("paso pendiente, se reintentara", kv("transferId", id), kv("estado", t.getEstado()),
                kv("intentos", t.getIntentos()), kv("motivo", motivo));
        return transferencias.saveAndFlush(t);
    }

    private static String tipoEvento(EstadoTransferencia e) {
        switch (e) {
            case COMPLETADA: return "TransferenciaCompletada";
            case RECHAZADA: return "TransferenciaRechazada";
            case COMPENSADA: return "TransferenciaCompensada";
            default: return null;
        }
    }

    private String payload(Transferencia t, String tipo) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("tipo", tipo);
        p.put("transferId", t.getId());
        p.put("origenId", t.getOrigenId());
        p.put("destinoId", t.getDestinoId());
        p.put("monto", t.getMonto());
        p.put("estado", t.getEstado());
        p.put("motivo", t.getMotivo());
        p.put("correlationId", MDC.get("correlationId"));
        p.put("ocurridoEn", OffsetDateTime.now().toString());
        try {
            return json.writeValueAsString(p);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
