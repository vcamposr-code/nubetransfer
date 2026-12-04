package cl.utem.nubetransfer.auditoria.api;

import cl.utem.nubetransfer.auditoria.dominio.EventoProcesado;
import cl.utem.nubetransfer.auditoria.dominio.EventoRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** GET /auditoria/eventos: eventos recibidos desde SQS (publico, solo lectura). */
@RestController
@RequestMapping("/auditoria")
public class AuditoriaController {
    private final EventoRepository eventos;
    private final ObjectMapper json;

    public AuditoriaController(EventoRepository eventos, ObjectMapper json) {
        this.eventos = eventos;
        this.json = json;
    }

    @GetMapping("/eventos")
    public List<Map<String, Object>> listar(@RequestParam(required = false) UUID transferId) {
        List<EventoProcesado> lista = transferId == null
                ? eventos.findTop100ByOrderByRecibidoEnDesc()
                : eventos.findByTransferenciaIdOrderByRecibidoEnAsc(transferId);
        return lista.stream().map(this::vista).collect(Collectors.toList());
    }

    private Map<String, Object> vista(EventoProcesado e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eventId", e.getEventId());
        m.put("tipo", e.getTipo());
        m.put("transferId", e.getTransferenciaId());
        m.put("vecesRecibido", e.getVecesRecibido());
        m.put("recibidoEn", e.getRecibidoEn());
        m.put("ultimaVezEn", e.getUltimaVezEn());
        try {
            m.put("payload", json.readTree(e.getPayload()));
        } catch (Exception ex) {
            m.put("payload", e.getPayload());
        }
        return m;
    }
}
