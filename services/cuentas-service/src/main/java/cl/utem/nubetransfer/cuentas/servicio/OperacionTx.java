package cl.utem.nubetransfer.cuentas.servicio;

import cl.utem.nubetransfer.cuentas.dominio.Cuenta;
import cl.utem.nubetransfer.cuentas.dominio.CuentaRepository;
import cl.utem.nubetransfer.cuentas.dominio.Movimiento;
import cl.utem.nubetransfer.cuentas.dominio.MovimientoRepository;
import cl.utem.nubetransfer.cuentas.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Cada metodo es UNA transaccion local: actualiza el saldo y registra el movimiento juntos.
 * Si el INSERT del movimiento choca con el UNIQUE(operacion_id), toda la transaccion se deshace
 * (el saldo vuelve atras) y OperacionService devuelve la operacion original.
 */
@Component
class OperacionTx {
    private final CuentaRepository cuentas;
    private final MovimientoRepository movimientos;

    OperacionTx(CuentaRepository cuentas, MovimientoRepository movimientos) {
        this.cuentas = cuentas;
        this.movimientos = movimientos;
    }

    @Transactional
    public Movimiento debitar(Long cuentaId, String operacionId, UUID transferenciaId, BigDecimal monto) {
        Cuenta cuenta = cuentas.findById(cuentaId).orElseThrow(() -> CuentaService.noExiste(cuentaId));
        int filas = cuentas.debitar(cuentaId, monto);
        if (filas == 0) {
            if (!"ACTIVA".equals(cuenta.getEstado())) {
                throw bloqueada(cuentaId);
            }
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FONDOS_INSUFICIENTES",
                    "La cuenta " + cuentaId + " no tiene saldo suficiente para transferir " + monto.toPlainString());
        }
        return movimientos.saveAndFlush(new Movimiento(cuentaId, "DEBITO", monto, operacionId, transferenciaId, cuentas.saldoActual(cuentaId)));
    }

    @Transactional
    public Movimiento acreditar(Long cuentaId, String operacionId, UUID transferenciaId, BigDecimal monto) {
        cuentas.findById(cuentaId).orElseThrow(() -> CuentaService.noExiste(cuentaId));
        if (cuentas.acreditar(cuentaId, monto) == 0) {
            throw bloqueada(cuentaId);
        }
        return movimientos.saveAndFlush(new Movimiento(cuentaId, "CREDITO", monto, operacionId, transferenciaId, cuentas.saldoActual(cuentaId)));
    }

    @Transactional
    public Movimiento revertir(Movimiento debito, String operacionReversa) {
        cuentas.revertir(debito.getCuentaId(), debito.getMonto());
        return movimientos.saveAndFlush(new Movimiento(debito.getCuentaId(), "REVERSA", debito.getMonto(), operacionReversa,
                debito.getTransferenciaId(), cuentas.saldoActual(debito.getCuentaId())));
    }

    private static ApiException bloqueada(Long cuentaId) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CUENTA_BLOQUEADA", "La cuenta " + cuentaId + " esta bloqueada o cerrada");
    }
}
