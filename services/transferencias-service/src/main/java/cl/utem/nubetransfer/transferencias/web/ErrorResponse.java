package cl.utem.nubetransfer.transferencias.web;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/** Formato de error unico del proyecto (ver plan, seccion "Formato de error unico"). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ErrorResponse {
    public String codigo;
    public String mensaje;
    public String timestamp = OffsetDateTime.now().toString();
    public String path;
    public String correlationId;
    /** Solo en transferencias: id de la transferencia afectada, si existe. */
    public String transferId;

    public ErrorResponse() { }

    public ErrorResponse(String codigo, String mensaje, String path, String correlationId) {
        this.codigo = codigo;
        this.mensaje = mensaje;
        this.path = path;
        this.correlationId = correlationId;
    }
}
