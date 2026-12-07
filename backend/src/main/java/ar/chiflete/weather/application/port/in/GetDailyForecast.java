package ar.chiflete.weather.application.port.in;

import ar.chiflete.weather.domain.DailyForecast;

/** Pronóstico diario de 7 días en las coordenadas de una ciudad (004, FR-001 a FR-008). */
public interface GetDailyForecast {

    /**
     * @throws IllegalArgumentException si las coordenadas están fuera de rango
     * @throws ar.chiflete.weather.application.port.out.ProviderUnavailableException si el
     *         proveedor falla o no devuelve ningún día (FR-020)
     */
    DailyForecast daily(double latitude, double longitude);
}
