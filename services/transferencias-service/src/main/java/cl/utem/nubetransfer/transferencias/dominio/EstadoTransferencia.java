package cl.utem.nubetransfer.transferencias.dominio;

/**
 * Estados de la Saga.
 * Camino feliz: CREADA -> DEBITADA -> COMPLETADA.
 * Ramas: RECHAZADA (nada que compensar), EN_VERIFICACION (timeout ambiguo del credito),
 * COMPENSANDO -> COMPENSADA (credito fallo de forma definitiva), REQUIERE_REVISION (no se pudo terminar).
 */
public enum EstadoTransferencia {
    CREADA, DEBITADA, COMPLETADA, RECHAZADA, EN_VERIFICACION, COMPENSANDO, COMPENSADA, REQUIERE_REVISION;

    public boolean esFinal() {
        return this == COMPLETADA || this == RECHAZADA || this == COMPENSADA || this == REQUIERE_REVISION;
    }
}
