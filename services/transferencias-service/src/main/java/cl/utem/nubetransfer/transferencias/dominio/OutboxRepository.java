package cl.utem.nubetransfer.transferencias.dominio;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvento, UUID> {
    List<OutboxEvento> findTop20ByEstadoOrderByCreadoEnAsc(String estado);
}
