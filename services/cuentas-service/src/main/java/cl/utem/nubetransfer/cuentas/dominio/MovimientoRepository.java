package cl.utem.nubetransfer.cuentas.dominio;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MovimientoRepository extends JpaRepository<Movimiento, Long> {
    Optional<Movimiento> findByOperacionId(String operacionId);
    List<Movimiento> findByCuentaIdOrderByIdDesc(Long cuentaId);
}
