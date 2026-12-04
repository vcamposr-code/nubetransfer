package cl.utem.nubetransfer.transferencias.api;

import cl.utem.nubetransfer.transferencias.dominio.Transferencia;
import cl.utem.nubetransfer.transferencias.dominio.TransferenciaHistorial;

import javax.validation.constraints.Digits;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    public static class TransferenciaRequest {
        @NotNull
        public Long origenId;
        @NotNull
        public Long destinoId;
        @NotNull @Positive @Digits(integer = 13, fraction = 2)
        public BigDecimal monto;
    }

    public static class TransferenciaResponse {
        public UUID id;
        public Long origenId;
        public Long destinoId;
        public BigDecimal monto;
        public String estado;
        public String motivo;
        public String codigoError;
        public int intentos;
        public OffsetDateTime creadaEn;
        public OffsetDateTime actualizadaEn;

        public static TransferenciaResponse de(Transferencia t) {
            TransferenciaResponse r = new TransferenciaResponse();
            r.id = t.getId();
            r.origenId = t.getOrigenId();
            r.destinoId = t.getDestinoId();
            r.monto = t.getMonto();
            r.estado = t.getEstado().name();
            r.motivo = t.getMotivo();
            r.codigoError = t.getCodigoError();
            r.intentos = t.getIntentos();
            r.creadaEn = t.getCreadaEn();
            r.actualizadaEn = t.getActualizadaEn();
            return r;
        }
    }

    public static class HistorialResponse {
        public String estadoAnterior;
        public String estadoNuevo;
        public String motivo;
        public OffsetDateTime ocurridoEn;

        public static HistorialResponse de(TransferenciaHistorial h) {
            HistorialResponse r = new HistorialResponse();
            r.estadoAnterior = h.getEstadoAnterior() == null ? null : h.getEstadoAnterior().name();
            r.estadoNuevo = h.getEstadoNuevo().name();
            r.motivo = h.getMotivo();
            r.ocurridoEn = h.getOcurridoEn();
            return r;
        }
    }
}
