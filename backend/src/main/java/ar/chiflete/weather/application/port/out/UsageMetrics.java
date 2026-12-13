package ar.chiflete.weather.application.port.out;

/**
 * Métricas del uso de los proveedores (005, FR-055, FR-073). La capa de aplicación las reporta sin
 * conocer el sistema de métricas. Ninguna lleva datos del usuario ni de la ciudad consultada.
 */
public interface UsageMetrics {

    /** Una petición válida se rechazó por saturación de {@code provider}. */
    void busy(Provider provider, BusyReason reason);

    /** Una petición de {@code data} se atendió con éxito con una respuesta de {@code source} (FR-073). */
    void response(ResponseData data, ResponseSource source);
}
