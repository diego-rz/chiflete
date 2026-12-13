package ar.chiflete.weather.application.port.out;

/**
 * Métricas del uso de los proveedores (005, FR-055). La capa de aplicación las reporta sin conocer
 * el sistema de métricas. Ninguna lleva datos del usuario.
 */
public interface UsageMetrics {

    /** Una petición válida se rechazó por saturación de {@code provider}. */
    void busy(Provider provider, BusyReason reason);
}
