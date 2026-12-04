package cl.utem.nubetransfer.auditoria.consumidor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

import java.util.UUID;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Lee la cola transferencias-eventos con long polling (espera hasta 10 s por mensajes).
 * - Evento nuevo: se guarda en evento_procesado y se borra de la cola.
 * - Evento repetido (mismo eventId): se ignora, se cuenta y se borra de la cola.
 * - Error al procesar: NO se borra; SQS lo vuelve a entregar y tras 3 intentos va a la DLQ.
 */
@Component
public class ConsumidorSqs {
    private static final Logger log = LoggerFactory.getLogger(ConsumidorSqs.class);

    private final ObjectProvider<SqsClient> sqs;
    private final RegistroEventos registro;
    private final ObjectMapper json;
    private final String queueUrl;
    private boolean avisado;

    public ConsumidorSqs(ObjectProvider<SqsClient> sqs, RegistroEventos registro, ObjectMapper json,
                         @Value("${sqs.queue-url:}") String queueUrl) {
        this.sqs = sqs;
        this.registro = registro;
        this.json = json;
        this.queueUrl = queueUrl;
    }

    @Scheduled(fixedDelay = 500, initialDelay = 5000)
    public void consumir() {
        SqsClient cliente = sqs.getIfAvailable();
        if (cliente == null) {
            if (!avisado) {
                log.warn("SQS_QUEUE_URL vacio: el consumidor de auditoria esta desactivado");
                avisado = true;
            }
            return;
        }
        try {
            for (Message m : cliente.receiveMessage(ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl).maxNumberOfMessages(10).waitTimeSeconds(10)
                    .messageAttributeNames("All").build()).messages()) {
                procesar(cliente, m);
            }
        } catch (RuntimeException e) {
            log.warn("error leyendo SQS, se reintenta", kv("error", e.toString()));
            dormir();
        }
    }

    private void procesar(SqsClient cliente, Message m) {
        try {
            JsonNode cuerpo = json.readTree(m.body());
            MessageAttributeValue attr = m.messageAttributes().get("eventId");
            UUID eventId = UUID.fromString(attr != null ? attr.stringValue() : cuerpo.path("eventId").asText());
            String tipo = cuerpo.path("tipo").asText("Desconocido");
            UUID transferId = cuerpo.hasNonNull("transferId") ? UUID.fromString(cuerpo.get("transferId").asText()) : null;
            MDC.put("correlationId", cuerpo.path("correlationId").asText("sqs-" + eventId));
            if (transferId != null) MDC.put("transferId", transferId.toString());

            boolean nuevo = registro.registrar(eventId, tipo, transferId, m.body());
            if (nuevo) {
                log.info("evento registrado", kv("eventId", eventId), kv("tipo", tipo), kv("transferId", transferId));
            } else {
                log.info("evento duplicado ignorado", kv("eventId", eventId), kv("tipo", tipo), kv("transferId", transferId));
            }
            cliente.deleteMessage(DeleteMessageRequest.builder().queueUrl(queueUrl).receiptHandle(m.receiptHandle()).build());
        } catch (Exception e) {
            log.error("no se pudo procesar el mensaje; SQS lo reintentara (luego DLQ)", kv("messageId", m.messageId()), kv("error", e.toString()));
        } finally {
            MDC.clear();
        }
    }

    private static void dormir() {
        try { Thread.sleep(5000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
