package cl.utem.nubetransfer.transferencias.outbox;

import cl.utem.nubetransfer.transferencias.dominio.OutboxEvento;
import cl.utem.nubetransfer.transferencias.dominio.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.util.List;
import java.util.Map;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Transactional Outbox simplificado: cada 2 s lee los eventos PENDIENTE, los envia a SQS
 * (atributo eventId) y los marca PUBLICADO.
 * Entrega "al menos una vez": si el servicio cae despues de enviar y antes de marcar, el evento
 * se envia de nuevo; auditoria-service descarta el duplicado por eventId.
 */
@Component
public class OutboxPublicador {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublicador.class);

    private final OutboxRepository outbox;
    private final ObjectProvider<SqsClient> sqs;
    private final TransactionTemplate tx;
    private final String queueUrl;
    private boolean avisado;

    public OutboxPublicador(OutboxRepository outbox, ObjectProvider<SqsClient> sqs, TransactionTemplate tx,
                            @Value("${sqs.queue-url:}") String queueUrl) {
        this.outbox = outbox;
        this.sqs = sqs;
        this.tx = tx;
        this.queueUrl = queueUrl;
    }

    @Scheduled(fixedDelayString = "${outbox.intervalo-ms:2000}", initialDelay = 5000)
    public void publicar() {
        SqsClient cliente = sqs.getIfAvailable();
        if (cliente == null) {
            if (!avisado) {
                log.warn("SQS_QUEUE_URL vacio: el publicador del outbox esta desactivado (los eventos quedan PENDIENTE)");
                avisado = true;
            }
            return;
        }
        List<OutboxEvento> pendientes = outbox.findTop20ByEstadoOrderByCreadoEnAsc("PENDIENTE");
        for (OutboxEvento e : pendientes) {
            MDC.put("transferId", e.getAgregadoId().toString());
            try {
                cliente.sendMessage(SendMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .messageBody(e.getPayload())
                        .messageAttributes(Map.of(
                                "eventId", texto(e.getId().toString()),
                                "tipo", texto(e.getTipo())))
                        .build());
                tx.executeWithoutResult(s -> outbox.findById(e.getId()).ifPresent(OutboxEvento::marcarPublicado));
                log.info("evento publicado en SQS", kv("eventId", e.getId()), kv("tipo", e.getTipo()), kv("transferId", e.getAgregadoId()));
            } catch (RuntimeException ex) {
                log.warn("no se pudo publicar el evento, se reintentara", kv("eventId", e.getId()), kv("error", ex.toString()));
                break;
            } finally {
                MDC.remove("transferId");
            }
        }
    }

    /** Solo para la demo: vuelve a dejar un evento PENDIENTE para que se publique dos veces. */
    @Transactional
    public boolean reenviar(java.util.UUID eventId) {
        return outbox.findById(eventId).map(e -> { e.marcarPendiente(); return true; }).orElse(false);
    }

    private static MessageAttributeValue texto(String v) {
        return MessageAttributeValue.builder().dataType("String").stringValue(v).build();
    }
}
