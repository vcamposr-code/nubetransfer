package cl.utem.nubetransfer.transferencias.saga;

import cl.utem.nubetransfer.transferencias.cliente.CuentasClient;
import cl.utem.nubetransfer.transferencias.cliente.CuentasNegocioException;
import cl.utem.nubetransfer.transferencias.cliente.OperacionCuentas;
import cl.utem.nubetransfer.transferencias.dominio.Transferencia;
import cl.utem.nubetransfer.transferencias.dominio.TransferenciaRepository;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.UUID;

import static cl.utem.nubetransfer.transferencias.dominio.EstadoTransferencia.*;

/**
 * Orquestador de la Saga. Avanza una transferencia desde su estado actual hasta un estado final
 * o hasta que un paso queda pendiente porque cuentas-service no responde (lo retoma RecuperacionJob).
 *
 *  CREADA          -> debito (operacionId {id}-D)   ok: DEBITADA | 4xx: RECHAZADA        | caida: sigue CREADA
 *  DEBITADA        -> credito (operacionId {id}-C)  ok: COMPLETADA | 4xx: COMPENSANDO    | caida/timeout: EN_VERIFICACION
 *  EN_VERIFICACION -> GET operacion {id}-C          aplicada: COMPLETADA | no: reintenta credito o compensa
 *  COMPENSANDO     -> reversa del debito ({id}-R)   ok: COMPENSADA | caida: sigue COMPENSANDO
 *
 * Nunca se compensa sin verificar antes si el credito se aplico.
 */
@Service
public class SagaOrquestador {
    private final TransferenciaRepository transferencias;
    private final EstadosService estados;
    private final CuentasClient cuentas;
    private final int maxIntentosCredito;
    private final int maxIntentos;

    public SagaOrquestador(TransferenciaRepository transferencias, EstadosService estados, CuentasClient cuentas,
                           @Value("${saga.max-intentos-credito:3}") int maxIntentosCredito,
                           @Value("${saga.max-intentos:40}") int maxIntentos) {
        this.transferencias = transferencias;
        this.estados = estados;
        this.cuentas = cuentas;
        this.maxIntentosCredito = maxIntentosCredito;
        this.maxIntentos = maxIntentos;
    }

    public Transferencia avanzar(UUID id) {
        MDC.put("transferId", id.toString());
        for (int paso = 0; paso < 10; paso++) {
            Transferencia t = transferencias.findById(id).orElseThrow();
            MDC.put("estado", t.getEstado().name());
            if (t.getEstado().esFinal()) {
                return t;
            }
            boolean continuar;
            switch (t.getEstado()) {
                case CREADA: continuar = debitar(t); break;
                case DEBITADA: continuar = acreditar(t); break;
                case EN_VERIFICACION: continuar = verificarCredito(t); break;
                case COMPENSANDO: continuar = compensar(t); break;
                default: continuar = false;
            }
            if (!continuar) {
                return transferencias.findById(id).orElseThrow();
            }
        }
        return transferencias.findById(id).orElseThrow();
    }

    private boolean debitar(Transferencia t) {
        try {
            cuentas.debitar(t.getOrigenId(), t.operacionDebito(), t.getId(), t.getMonto());
            estados.cambiar(t.getId(), DEBITADA, "Debito aplicado en la cuenta " + t.getOrigenId());
            return true;
        } catch (CuentasNegocioException e) {
            // Fondos insuficientes, cuenta origen bloqueada o inexistente: no se movio dinero, nada que compensar.
            estados.cambiar(t.getId(), RECHAZADA, e.getMessage(), e.getCodigo());
            return false;
        } catch (RuntimeException e) {
            // El debito es idempotente: reintentarlo despues es seguro aunque se haya aplicado.
            return pendiente(t, "Debito pendiente: " + causa(e));
        }
    }

    private boolean acreditar(Transferencia t) {
        try {
            cuentas.acreditar(t.getDestinoId(), t.operacionCredito(), t.getId(), t.getMonto());
            estados.cambiar(t.getId(), COMPLETADA, "Credito aplicado en la cuenta " + t.getDestinoId());
            return true;
        } catch (CuentasNegocioException e) {
            // Falla definitiva (cuenta destino bloqueada o inexistente): el credito NO se aplico -> compensar.
            estados.cambiar(t.getId(), COMPENSANDO, "Credito rechazado (" + e.getCodigo() + "): " + e.getMessage(), e.getCodigo());
            return true;
        } catch (RuntimeException e) {
            // Timeout o caida: NO sabemos si el credito se aplico. Se verifica antes de decidir.
            estados.cambiar(t.getId(), EN_VERIFICACION, "Resultado del credito desconocido: " + causa(e));
            return false;
        }
    }

    private boolean verificarCredito(Transferencia t) {
        try {
            OperacionCuentas op = cuentas.consultarOperacion(t.operacionCredito());
            if (op != null && op.aplicada) {
                estados.cambiar(t.getId(), COMPLETADA, "Verificado: el credito si se habia aplicado");
            } else if (t.getIntentos() < maxIntentosCredito) {
                estados.registrarIntento(t.getId(), "Verificado: credito no aplicado, se reintenta");
                estados.cambiar(t.getId(), DEBITADA, "Verificado: credito no aplicado, se reintenta (intento "
                        + (t.getIntentos() + 1) + " de " + maxIntentosCredito + ")");
            } else {
                estados.cambiar(t.getId(), COMPENSANDO, "Verificado: credito no aplicado tras " + maxIntentosCredito + " intentos");
            }
            return true;
        } catch (RuntimeException e) {
            return pendiente(t, "Verificacion pendiente: " + causa(e));
        }
    }

    private boolean compensar(Transferencia t) {
        try {
            cuentas.revertir(t.operacionDebito());
            estados.cambiar(t.getId(), COMPENSADA, "Debito revertido en la cuenta " + t.getOrigenId());
            return false;
        } catch (CuentasNegocioException e) {
            if ("OPERACION_NO_EXISTE".equals(e.getCodigo())) {
                estados.cambiar(t.getId(), COMPENSADA, "No habia debito que revertir");
            } else {
                estados.cambiar(t.getId(), REQUIERE_REVISION, "Reversa rechazada: " + e.getMessage(), e.getCodigo());
            }
            return false;
        } catch (RuntimeException e) {
            return pendiente(t, "Reversa pendiente: " + causa(e));
        }
    }

    private boolean pendiente(Transferencia t, String motivo) {
        Transferencia actual = estados.registrarIntento(t.getId(), motivo);
        if (actual.getIntentos() >= maxIntentos) {
            estados.cambiar(t.getId(), REQUIERE_REVISION, "Se agotaron los intentos: " + motivo);
        }
        return false;
    }

    static String causa(Throwable e) {
        if (e instanceof CallNotPermittedException) {
            return "circuito abierto hacia cuentas-service";
        }
        String m = e.getMessage();
        return e.getClass().getSimpleName() + (m == null ? "" : ": " + (m.length() > 150 ? m.substring(0, 150) : m));
    }
}
