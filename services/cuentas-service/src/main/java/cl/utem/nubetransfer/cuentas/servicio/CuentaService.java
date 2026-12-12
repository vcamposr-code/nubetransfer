package cl.utem.nubetransfer.cuentas.servicio;

import cl.utem.nubetransfer.cuentas.dominio.Cuenta;
import cl.utem.nubetransfer.cuentas.dominio.CuentaRepository;
import cl.utem.nubetransfer.cuentas.dominio.Movimiento;
import cl.utem.nubetransfer.cuentas.dominio.MovimientoRepository;
import cl.utem.nubetransfer.cuentas.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Consultas y creacion de cuentas (endpoints publicos). */
@Service
public class CuentaService {
    private final CuentaRepository cuentas;
    private final MovimientoRepository movimientos;

    public CuentaService(CuentaRepository cuentas, MovimientoRepository movimientos) {
        this.cuentas = cuentas;
        this.movimientos = movimientos;
    }

    @Transactional
    public Cuenta crear(String titular, BigDecimal saldoInicial) {
        // numero temporal unico; se reemplaza por NT-<id> dentro de la misma transaccion
        Cuenta c = cuentas.saveAndFlush(new Cuenta("TMP-" + UUID.randomUUID().toString().substring(0, 12), titular, saldoInicial));
        c.setNumero(String.format("NT-%06d", c.getId()));
        return c;
    }

    @Transactional(readOnly = true)
    public Cuenta obtener(Long id) {
        return cuentas.findById(id).orElseThrow(() -> noExiste(id));
    }

    @Transactional(readOnly = true)
    public List<Movimiento> movimientos(Long id) {
        obtener(id);
        return movimientos.findByCuentaIdOrderByIdDesc(id);
    }

    @Transactional(readOnly = true)
    public List<Cuenta> listar() {
        return cuentas.findByEstadoNotOrderByIdAsc("CERRADA");
    }

    /**
     * Bloquear (ACTIVA -> BLOQUEADA), desbloquear (BLOQUEADA -> ACTIVA) o cerrar (ACTIVA/BLOQUEADA -> CERRADA).
     * Una cuenta cerrada no se puede reabrir. Una cuenta bloqueada o cerrada no envia ni recibe dinero.
     */
    @Transactional
    public Cuenta cambiarEstado(Long id, String accion) {
        Cuenta c = obtener(id);
        String actual = c.getEstado();
        String nuevo;
        switch (accion) {
            case "bloquear": nuevo = "BLOQUEADA"; break;
            case "desbloquear": nuevo = "ACTIVA"; break;
            case "cerrar": nuevo = "CERRADA"; break;
            default: throw new ApiException(HttpStatus.NOT_FOUND, "RUTA_NO_EXISTE", "Accion no valida: " + accion);
        }
        boolean permitido = ("bloquear".equals(accion) && "ACTIVA".equals(actual))
                || ("desbloquear".equals(accion) && "BLOQUEADA".equals(actual))
                || ("cerrar".equals(accion) && !"CERRADA".equals(actual));
        if (!permitido || cuentas.cambiarEstado(id, actual, nuevo) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ESTADO_NO_PERMITIDO",
                    "No se puede " + accion + " la cuenta " + id + " porque esta " + actual);
        }
        return obtener(id);
    }

    public static ApiException noExiste(Long id) {
        return new ApiException(HttpStatus.NOT_FOUND, "CUENTA_NO_EXISTE", "La cuenta " + id + " no existe");
    }
}
