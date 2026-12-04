package cl.utem.nubetransfer.transferencias.api;

import cl.utem.nubetransfer.transferencias.api.Dtos.*;
import cl.utem.nubetransfer.transferencias.dominio.HistorialRepository;
import cl.utem.nubetransfer.transferencias.dominio.Transferencia;
import cl.utem.nubetransfer.transferencias.dominio.TransferenciaRepository;
import cl.utem.nubetransfer.transferencias.saga.TransferenciaService;
import cl.utem.nubetransfer.transferencias.web.ApiException;
import cl.utem.nubetransfer.transferencias.web.ErrorResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Endpoints publicos (pasan por el gateway Nginx en /transferencias/**). */
@RestController
@RequestMapping("/transferencias")
public class TransferenciaController {
    private final TransferenciaService service;
    private final TransferenciaRepository transferencias;
    private final HistorialRepository historial;

    public TransferenciaController(TransferenciaService service, TransferenciaRepository transferencias, HistorialRepository historial) {
        this.service = service;
        this.transferencias = transferencias;
        this.historial = historial;
    }

    /**
     * 201 COMPLETADA o COMPENSADA · 200 duplicado (misma respuesta) · 202 en curso (EN_VERIFICACION / COMPENSANDO)
     * 404/422 RECHAZADA · 503 cuentas-service no disponible (la transferencia queda CREADA y el job la retoma).
     */
    @PostMapping
    public ResponseEntity<?> crear(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                   @Valid @RequestBody TransferenciaRequest req, HttpServletRequest http) {
        TransferenciaService.Resultado r = service.iniciar(idempotencyKey, req.origenId, req.destinoId, req.monto);
        Transferencia t = r.transferencia;
        ResponseEntity.BodyBuilder b;
        switch (t.getEstado()) {
            case RECHAZADA:
                return error(t, "CUENTA_NO_EXISTE".equals(t.getCodigoError()) ? HttpStatus.NOT_FOUND : HttpStatus.UNPROCESSABLE_ENTITY,
                        t.getCodigoError() == null ? "RECHAZADA" : t.getCodigoError(), t.getMotivo(), http, r.duplicada);
            case CREADA:
                if (!r.duplicada) {
                    return error(t, HttpStatus.SERVICE_UNAVAILABLE, "SERVICIO_NO_DISPONIBLE",
                            "cuentas-service no esta disponible (" + t.getMotivo() + "). La transferencia " + t.getId()
                                    + " quedo CREADA y se reintentara automaticamente", http, false);
                }
                b = ResponseEntity.status(HttpStatus.OK);
                break;
            case COMPLETADA:
            case COMPENSADA:
                b = ResponseEntity.status(r.duplicada ? HttpStatus.OK : HttpStatus.CREATED);
                break;
            default:
                b = ResponseEntity.status(r.duplicada ? HttpStatus.OK : HttpStatus.ACCEPTED);
        }
        return b.location(URI.create("/transferencias/" + t.getId()))
                .header("Idempotent-Replayed", String.valueOf(r.duplicada))
                .body(TransferenciaResponse.de(t));
    }

    @GetMapping("/{id}")
    public TransferenciaResponse obtener(@PathVariable UUID id) {
        return TransferenciaResponse.de(buscar(id));
    }

    @GetMapping("/{id}/historial")
    public List<HistorialResponse> historial(@PathVariable UUID id) {
        buscar(id);
        return historial.findByTransferenciaIdOrderByIdAsc(id).stream().map(HistorialResponse::de).collect(Collectors.toList());
    }

    /** Historial de transferencias de una cuenta (o las ultimas 50 si no se indica cuentaId). */
    @GetMapping
    public List<TransferenciaResponse> listar(@RequestParam(required = false) Long cuentaId) {
        List<Transferencia> lista = cuentaId == null ? transferencias.findTop50ByOrderByCreadaEnDesc() : transferencias.deCuenta(cuentaId);
        return lista.stream().map(TransferenciaResponse::de).collect(Collectors.toList());
    }

    private Transferencia buscar(UUID id) {
        return transferencias.findById(id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "TRANSFERENCIA_NO_EXISTE", "La transferencia " + id + " no existe"));
    }

    private static ResponseEntity<ErrorResponse> error(Transferencia t, HttpStatus status, String codigo, String mensaje,
                                                       HttpServletRequest http, boolean duplicada) {
        ErrorResponse e = new ErrorResponse(codigo, mensaje, http.getRequestURI(), MDC.get("correlationId"));
        e.transferId = t.getId().toString();
        return ResponseEntity.status(status).header("Idempotent-Replayed", String.valueOf(duplicada)).body(e);
    }
}
