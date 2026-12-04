package cl.utem.nubetransfer.transferencias.dominio;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HistorialRepository extends JpaRepository<TransferenciaHistorial, Long> {
    List<TransferenciaHistorial> findByTransferenciaIdOrderByIdAsc(UUID transferenciaId);
}
