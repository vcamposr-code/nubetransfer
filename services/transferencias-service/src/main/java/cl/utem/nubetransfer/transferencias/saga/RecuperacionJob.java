package cl.utem.nubetransfer.transferencias.saga;

import cl.utem.nubetransfer.transferencias.dominio.EstadoTransferencia;
import cl.utem.nubetransfer.transferencias.dominio.Transferencia;
import cl.utem.nubetransfer.transferencias.dominio.TransferenciaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Cada 15 s retoma las transferencias que quedaron a medio camino (servicio caido, reinicio, timeout).
 * Asi se demuestra la recuperacion: se detiene cuentas-service, se levanta, y el job termina la Saga.
 */
@Component
public class RecuperacionJob {
    private static final Logger log = LoggerFactory.getLogger(RecuperacionJob.class);
    private static final EnumSet<EstadoTransferencia> PENDIENTES = EnumSet.of(
            EstadoTransferencia.CREADA, EstadoTransferencia.DEBITADA,
            EstadoTransferencia.EN_VERIFICACION, EstadoTransferencia.COMPENSANDO);

    private final TransferenciaRepository transferencias;
    private final SagaOrquestador saga;

    public RecuperacionJob(TransferenciaRepository transferencias, SagaOrquestador saga) {
        this.transferencias = transferencias;
        this.saga = saga;
    }

    @Scheduled(fixedDelayString = "${saga.recuperacion-ms:15000}", initialDelay = 10000)
    public void recuperar() {
        // Solo las que llevan al menos 5 s sin cambios (para no chocar con una peticion en curso)
        List<Transferencia> lista = transferencias.pendientes(PENDIENTES, OffsetDateTime.now().minusSeconds(5), PageRequest.of(0, 20));
        for (Transferencia t : lista) {
            MDC.put("correlationId", "recuperacion-" + t.getId());
            try {
                log.info("job de recuperacion retoma transferencia", kv("transferId", t.getId()), kv("estado", t.getEstado()));
                Transferencia fin = saga.avanzar(t.getId());
                log.info("job de recuperacion termino paso", kv("transferId", t.getId()), kv("estado", fin.getEstado()));
            } catch (RuntimeException e) {
                log.warn("job de recuperacion no pudo avanzar", kv("transferId", t.getId()), kv("error", e.toString()));
            } finally {
                MDC.clear();
            }
        }
    }
}
