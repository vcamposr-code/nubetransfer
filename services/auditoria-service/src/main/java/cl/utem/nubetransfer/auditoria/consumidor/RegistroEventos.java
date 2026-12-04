package cl.utem.nubetransfer.auditoria.consumidor;

import cl.utem.nubetransfer.auditoria.dominio.EventoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class RegistroEventos {
    private final EventoRepository eventos;

    public RegistroEventos(EventoRepository eventos) {
        this.eventos = eventos;
    }

    /** @return true si el evento era nuevo; false si era un duplicado (solo se cuenta). */
    @Transactional
    public boolean registrar(UUID eventId, String tipo, UUID transferenciaId, String payload) {
        if (eventos.insertarSiNuevo(eventId, tipo, transferenciaId, payload) == 1) {
            return true;
        }
        eventos.marcarDuplicado(eventId);
        return false;
    }
}
