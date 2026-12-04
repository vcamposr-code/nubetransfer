package cl.utem.nubetransfer.cuentas.servicio;

import cl.utem.nubetransfer.cuentas.dominio.Movimiento;
import cl.utem.nubetransfer.cuentas.dominio.MovimientoRepository;
import cl.utem.nubetransfer.cuentas.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Debito, credito y reversa idempotentes (los usa solo el orquestador de transferencias).
 * Regla: si la operacionId ya existe, se devuelve el resultado original y NO se vuelve a mover dinero.
 */
@Service
public class OperacionService {
    private static final Logger log = LoggerFactory.getLogger(OperacionService.class);

    private final OperacionTx tx;
    private final MovimientoRepository movimientos;
    private final long latenciaCreditoMs;

    public OperacionService(OperacionTx tx, MovimientoRepository movimientos,
                            @Value("${demo.latencia-credito-ms:0}") long latenciaCreditoMs) {
        this.tx = tx;
        this.movimientos = movimientos;
        this.latenciaCreditoMs = latenciaCreditoMs;
    }

    public Resultado debitar(Long cuentaId, String operacionId, UUID transferenciaId, BigDecimal monto) {
        return aplicar("DEBITO", cuentaId, operacionId, monto, () -> tx.debitar(cuentaId, operacionId, transferenciaId, monto));
    }

    public Resultado acreditar(Long cuentaId, String operacionId, UUID transferenciaId, BigDecimal monto) {
        if (latenciaCreditoMs > 0) {
            // Falla simulada (demo): el credito tarda mas que el timeout del orquestador,
            // pero SI se aplica. Asi se demuestra el "timeout ambiguo" y la verificacion posterior.
            log.warn("demo: esperando {} ms antes de acreditar", latenciaCreditoMs, kv("operacionId", operacionId));
            try { Thread.sleep(latenciaCreditoMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        return aplicar("CREDITO", cuentaId, operacionId, monto, () -> tx.acreditar(cuentaId, operacionId, transferenciaId, monto));
    }

    /** Compensacion: revierte el debito operacionId. La reversa tiene su propio id ({transferId}-R). */
    public Resultado revertir(String operacionDebito) {
        Movimiento debito = movimientos.findByOperacionId(operacionDebito)
                .filter(m -> "DEBITO".equals(m.getTipo()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OPERACION_NO_EXISTE",
                        "No existe un debito con operacionId " + operacionDebito));
        String idReversa = operacionDebito.endsWith("-D")
                ? operacionDebito.substring(0, operacionDebito.length() - 2) + "-R"
                : operacionDebito + "-R";
        return aplicar("REVERSA", debito.getCuentaId(), idReversa, debito.getMonto(), () -> tx.revertir(debito, idReversa));
    }

    public Optional<Movimiento> consultar(String operacionId) {
        return movimientos.findByOperacionId(operacionId);
    }

    private Resultado aplicar(String tipo, Long cuentaId, String operacionId, BigDecimal monto, Supplier<Movimiento> operacion) {
        Optional<Movimiento> previa = movimientos.findByOperacionId(operacionId);
        if (previa.isPresent()) {
            return repetida(previa.get(), tipo, cuentaId, monto);
        }
        try {
            Movimiento m = operacion.get();
            log.info("operacion aplicada", kv("tipo", tipo), kv("cuentaId", cuentaId), kv("operacionId", operacionId),
                    kv("monto", monto), kv("transferId", m.getTransferenciaId()));
            return new Resultado(m, false);
        } catch (DataIntegrityViolationException e) {
            // Dos peticiones con la misma operacionId llegaron al mismo tiempo: gano la otra.
            Movimiento original = movimientos.findByOperacionId(operacionId).orElseThrow(() -> e);
            return repetida(original, tipo, cuentaId, monto);
        }
    }

    private Resultado repetida(Movimiento m, String tipo, Long cuentaId, BigDecimal monto) {
        if (!m.getTipo().equals(tipo) || !m.getCuentaId().equals(cuentaId) || m.getMonto().compareTo(monto) != 0) {
            throw new ApiException(HttpStatus.CONFLICT, "OPERACION_ID_REUTILIZADA",
                    "La operacionId " + m.getOperacionId() + " ya se uso con otros datos");
        }
        log.info("operacion repetida, no se vuelve a aplicar", kv("tipo", tipo), kv("operacionId", m.getOperacionId()));
        return new Resultado(m, true);
    }

    public static class Resultado {
        public final Movimiento movimiento;
        public final boolean repetida;

        Resultado(Movimiento movimiento, boolean repetida) {
            this.movimiento = movimiento;
            this.repetida = repetida;
        }
    }
}
