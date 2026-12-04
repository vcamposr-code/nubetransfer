package cl.utem.nubetransfer.cuentas.api;

import cl.utem.nubetransfer.cuentas.api.Dtos.OperacionRequest;
import cl.utem.nubetransfer.cuentas.api.Dtos.OperacionResponse;
import cl.utem.nubetransfer.cuentas.servicio.OperacionService;
import cl.utem.nubetransfer.cuentas.servicio.OperacionService.Resultado;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;

/**
 * Endpoints internos: solo los llama transferencias-service (orquestador de la Saga).
 * Nginx bloquea /internal/** desde Internet (403) y, si INTERNAL_TOKEN esta definido,
 * InternalTokenFilter exige la cabecera X-Internal-Token.
 * Respuesta: 201 si la operacion se aplico ahora, 200 si ya existia (reintento idempotente).
 */
@RestController
@RequestMapping("/internal")
public class InternoController {
    private final OperacionService service;

    public InternoController(OperacionService service) {
        this.service = service;
    }

    @PostMapping("/cuentas/{id}/debitos")
    public ResponseEntity<OperacionResponse> debitar(@PathVariable Long id, @Valid @RequestBody OperacionRequest req) {
        return responder(service.debitar(id, req.operacionId, req.transferenciaId, req.monto));
    }

    @PostMapping("/cuentas/{id}/creditos")
    public ResponseEntity<OperacionResponse> acreditar(@PathVariable Long id, @Valid @RequestBody OperacionRequest req) {
        return responder(service.acreditar(id, req.operacionId, req.transferenciaId, req.monto));
    }

    @PostMapping("/operaciones/{operacionId}/reversa")
    public ResponseEntity<OperacionResponse> revertir(@PathVariable String operacionId) {
        return responder(service.revertir(operacionId));
    }

    /** Clave para el timeout ambiguo: responde si la operacion se aplico o no (siempre 200). */
    @GetMapping("/operaciones/{operacionId}")
    public OperacionResponse consultar(@PathVariable String operacionId) {
        return service.consultar(operacionId)
                .map(m -> OperacionResponse.de(m, true))
                .orElse(OperacionResponse.noAplicada(operacionId));
    }

    private static ResponseEntity<OperacionResponse> responder(Resultado r) {
        return ResponseEntity.status(r.repetida ? HttpStatus.OK : HttpStatus.CREATED)
                .body(OperacionResponse.de(r.movimiento, r.repetida));
    }
}
