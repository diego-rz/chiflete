package ar.chiflete.weather.application.port.out;

/** Por qué una petición válida no se atiende por saturación (005, FR-009, FR-054). */
public enum BusyReason {

    /** El consumo propio llegó al tope configurado. */
    LIMIT_REACHED,

    /** El proveedor informó que su cupo está agotado y el servicio hace una pausa. */
    QUOTA_EXHAUSTED
}
