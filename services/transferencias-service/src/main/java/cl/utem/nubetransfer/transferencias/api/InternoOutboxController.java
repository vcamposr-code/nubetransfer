package cl.utem.nubetransfer.transferencias.api;

import cl.utem.nubetransfer.transferencias.dominio.OutboxEvento;
import cl.utem.nubetransfer.transferencias.dominio.OutboxRepository;
import cl.utem.nubetransfer.transferencias.outbox.OutboxPublicador;
import cl.utem.nubetransfer.transferencias.web.ApiException;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Herramientas de demo, SOLO desde la EC2 (Nginx bloquea /internal/** desde Internet):
 *   curl localhost:8082/internal/outbox                         -> ultimos eventos y su estado
 *   curl -X POST localhost:8082/internal/outbox/{id}/reenviar   -> lo publica otra vez (duplicado en SQS)
 */
@RestController
@RequestMapping("/internal/outbox")
public class InternoOutboxController {
    private final OutboxRepository outbox;
    private final OutboxPublicador publicador;

    public InternoOutboxController(OutboxRepository outbox, OutboxPublicador publicador) {
        this.outbox = outbox;
        this.publicador = publicador;
    }

    @GetMapping
    public List<Map<String, Object>> listar() {
        return outbox.findAll(Sort.by(Sort.Direction.DESC, "creadoEn")).stream().limit(50).map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("eventId", e.getId());
            m.put("tipo", e.getTipo());
            m.put("transferId", e.getAgregadoId());
            m.put("estado", e.getEstado());
            m.put("creadoEn", e.getCreadoEn());
            m.put("publicadoEn", e.getPublicadoEn());
            return m;
        }).collect(Collectors.toList());
    }

    @PostMapping("/{eventId}/reenviar")
    public Map<String, Object> reenviar(@PathVariable UUID eventId) {
        if (!publicador.reenviar(eventId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EVENTO_NO_EXISTE", "No existe el evento " + eventId);
        }
        return Map.of("eventId", eventId, "estado", "PENDIENTE", "mensaje", "Se publicara de nuevo en unos segundos");
    }
}
