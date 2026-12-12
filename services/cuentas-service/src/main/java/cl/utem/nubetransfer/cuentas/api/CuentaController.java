package cl.utem.nubetransfer.cuentas.api;

import cl.utem.nubetransfer.cuentas.api.Dtos.*;
import cl.utem.nubetransfer.cuentas.dominio.Cuenta;
import cl.utem.nubetransfer.cuentas.servicio.CuentaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;

/** Endpoints publicos (pasan por el gateway Nginx en /cuentas/**). */
@RestController
@RequestMapping("/cuentas")
public class CuentaController {
    private final CuentaService service;

    public CuentaController(CuentaService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CuentaResponse> crear(@Valid @RequestBody CrearCuentaRequest req) {
        Cuenta c = service.crear(req.titular.trim(), req.saldoInicial);
        return ResponseEntity.created(URI.create("/cuentas/" + c.getId())).body(CuentaResponse.de(c));
    }

    /** Listado de cuentas (sin las cerradas), para elegir origen y destino en la pagina. */
    @GetMapping
    public List<CuentaResponse> listar() {
        return service.listar().stream().map(CuentaResponse::de).collect(Collectors.toList());
    }

    /** Bloquear, desbloquear o cerrar ("eliminar") una cuenta. Se usa POST: el gateway no permite DELETE. */
    @PostMapping("/{id}/{accion:bloquear|desbloquear|cerrar}")
    public CuentaResponse cambiarEstado(@PathVariable Long id, @PathVariable String accion) {
        return CuentaResponse.de(service.cambiarEstado(id, accion));
    }

    @GetMapping("/{id}")
    public CuentaResponse obtener(@PathVariable Long id) {
        return CuentaResponse.de(service.obtener(id));
    }

    @GetMapping("/{id}/saldo")
    public SaldoResponse saldo(@PathVariable Long id) {
        Cuenta c = service.obtener(id);
        return new SaldoResponse(c.getId(), c.getSaldo(), c.getEstado());
    }

    @GetMapping("/{id}/movimientos")
    public List<MovimientoResponse> movimientos(@PathVariable Long id) {
        return service.movimientos(id).stream().map(MovimientoResponse::de).collect(Collectors.toList());
    }
}
