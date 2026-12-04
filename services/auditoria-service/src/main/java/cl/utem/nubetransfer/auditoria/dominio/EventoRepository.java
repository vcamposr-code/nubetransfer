package cl.utem.nubetransfer.auditoria.dominio;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface EventoRepository extends JpaRepository<EventoProcesado, UUID> {

    /** Inserta el evento si es nuevo. Devuelve 0 si el eventId ya existia (duplicado). */
    @Modifying
    @Query(value = "INSERT INTO evento_procesado (event_id, tipo, transferencia_id, payload) " +
            "VALUES (:eventId, :tipo, :transferenciaId, CAST(:payload AS jsonb)) ON CONFLICT (event_id) DO NOTHING", nativeQuery = true)
    int insertarSiNuevo(@Param("eventId") UUID eventId, @Param("tipo") String tipo,
                        @Param("transferenciaId") UUID transferenciaId, @Param("payload") String payload);

    @Modifying
    @Query(value = "UPDATE evento_procesado SET veces_recibido = veces_recibido + 1, ultima_vez_en = now() WHERE event_id = :eventId", nativeQuery = true)
    int marcarDuplicado(@Param("eventId") UUID eventId);

    List<EventoProcesado> findTop100ByOrderByRecibidoEnDesc();

    List<EventoProcesado> findByTransferenciaIdOrderByRecibidoEnAsc(UUID transferenciaId);
}
