package cl.utem.nubetransfer.transferencias.dominio;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferenciaRepository extends JpaRepository<Transferencia, UUID> {
    Optional<Transferencia> findByIdempotencyKey(String idempotencyKey);

    @Query("select t from Transferencia t where t.origenId = :cuentaId or t.destinoId = :cuentaId order by t.creadaEn desc")
    List<Transferencia> deCuenta(@Param("cuentaId") Long cuentaId);

    List<Transferencia> findTop50ByOrderByCreadaEnDesc();

    /** Transferencias "atascadas" que el job de recuperacion debe retomar. */
    @Query("select t from Transferencia t where t.estado in :estados and t.actualizadaEn < :antesDe order by t.actualizadaEn")
    List<Transferencia> pendientes(@Param("estados") Collection<EstadoTransferencia> estados,
                                   @Param("antesDe") OffsetDateTime antesDe, Pageable pagina);
}
